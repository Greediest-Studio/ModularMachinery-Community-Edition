package com.shiver.mmceu.compat.multichunk;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import io.netty.buffer.ByteBuf;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public final class MultiChunkResourceType
        implements ResourceType<String, MultiChunkResourceType.Cost, MultiChunkResourceType.SnapshotBuffer> {
    private static final double EPSILON = 1.0E-6D;
    private final ResourceLocation resourceId;

    public enum DistributionMode {
        /** Greedily fills lowest-value chunks first up to cap (used by Radiation, Vis, Flux). */
        LOWEST_FIRST,
        /** Equalizes lowest-value chunks via water-filling up to cap (used by Blood Magic Demon Will). */
        EQUALIZE
    }

    public interface Backend {
        Object worldKey();

        int centerChunkX();

        int centerChunkZ();

        Iterable<String> variants();

        double readChunk(int chunkX, int chunkZ, String variant);

        double drainChunk(int chunkX, int chunkZ, String variant, double amount);

        double addChunk(int chunkX, int chunkZ, String variant, double amount, double maxPerChunk);
    }

    public final double hardChunkCap;
    public final DistributionMode outputMode;
    private final UnaryOperator<String> normalizer;
    private final UnaryOperator<String> variantLabeler;

    public MultiChunkResourceType(
            String id,
            double hardChunkCap,
            DistributionMode outputMode,
            UnaryOperator<String> normalizer,
            UnaryOperator<String> variantLabeler) {
        this.resourceId = new ResourceLocation(MMCEUConstants.MODID, Objects.requireNonNull(id));
        this.hardChunkCap = hardChunkCap;
        this.outputMode = Objects.requireNonNull(outputMode);
        this.normalizer = Objects.requireNonNull(normalizer);
        this.variantLabeler = Objects.requireNonNull(variantLabeler);
    }

    @Override
    public ResourceLocation id() {
        return resourceId;
    }

    @Override
    public Class<SnapshotBuffer> handlerClass() {
        return SnapshotBuffer.class;
    }

    public String normalize(String variant) {
        if (variant == null) {
            return "";
        }
        String key = variant.trim().toLowerCase(Locale.ROOT);
        return normalizer.apply(key);
    }

    public Cost cost(String variant, double amount, int chunkRange, double minPerChunk, double maxPerChunk) {
        return new Cost(normalize(variant), amount, chunkRange, minPerChunk, Math.min(maxPerChunk, hardChunkCap));
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final String variant;
        public final double amount;
        public final int chunkRange;
        public final double minPerChunk;
        public final double maxPerChunk;

        public Cost(String variant, double amount, int chunkRange, double minPerChunk, double maxPerChunk) {
            if (!Double.isFinite(amount) || amount < 0.0D) {
                throw new IllegalArgumentException("Multi-chunk amount must be finite and >= 0");
            }
            if (chunkRange < 0) {
                throw new IllegalArgumentException("Chunk range must be >= 0");
            }
            if (minPerChunk > maxPerChunk) {
                throw new IllegalArgumentException("minPerChunk must be <= maxPerChunk");
            }
            this.variant = Objects.requireNonNull(variant);
            this.amount = amount;
            this.chunkRange = chunkRange;
            this.minPerChunk = minPerChunk;
            this.maxPerChunk = maxPerChunk;
        }

        @Override
        public String diagnosticName() {
            return "error.mmceu.requirement.missing.multichunk.input";
        }

        @Override
        public String displayKey() {
            return variant.isEmpty() ? "range:" + chunkRange : variant + "@" + chunkRange;
        }

        @Override
        public String displayAmount() {
            return BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString();
        }

        @Override
        public long amount() {
            return amount >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : (long) Math.ceil(amount);
        }

        @Override
        public Cost withAmount(long next) {
            return new Cost(variant, (double) Math.max(0L, next), chunkRange, minPerChunk, maxPerChunk);
        }

        @Override
        public boolean sameKey(Cost other) {
            return variant.equals(other.variant)
                    && chunkRange == other.chunkRange
                    && Double.compare(minPerChunk, other.minPerChunk) == 0
                    && Double.compare(maxPerChunk, other.maxPerChunk) == 0;
        }
    }

    public static final class Snapshot {
        public static final Snapshot EMPTY = new Snapshot(null, 0, 0, -1, Collections.emptyMap());

        @Nullable
        public final Object worldKey;

        public final int centerX;
        public final int centerZ;
        public final int coveredRange;
        public final Map<Long, Map<String, Double>> chunkValues;

        Snapshot(
                @Nullable Object worldKey,
                int centerX,
                int centerZ,
                int coveredRange,
                Map<Long, Map<String, Double>> chunkValues) {
            this.worldKey = worldKey;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.coveredRange = coveredRange;
            this.chunkValues = chunkValues;
        }

        public double valueAt(long chunkKey, String variant) {
            Map<String, Double> map = chunkValues.get(chunkKey);
            if (map == null) {
                return 0.0D;
            }
            Double v = map.get(variant);
            return v == null ? 0.0D : v;
        }
    }

    public static final class SnapshotBuffer implements ResourceHandler, ChangeSource {
        public final MultiChunkResourceType type;
        private final AdaptiveRefreshScheduler scheduler;

        @Nullable
        private volatile Backend backend;

        private volatile Snapshot snapshot = Snapshot.EMPTY;
        private volatile int requestedRange = 0;
        private long revision;
        private Runnable listener;

        public SnapshotBuffer(MultiChunkResourceType type) {
            this(type, new AdaptiveRefreshScheduler());
        }

        public SnapshotBuffer(MultiChunkResourceType type, AdaptiveRefreshScheduler scheduler) {
            this.type = Objects.requireNonNull(type);
            this.scheduler = Objects.requireNonNull(scheduler);
        }

        public void attach(Backend backend) {
            this.backend = Objects.requireNonNull(backend);
        }

        @Nullable
        public Backend backend() {
            return backend;
        }

        public Snapshot snapshot() {
            return snapshot;
        }

        public AdaptiveRefreshScheduler scheduler() {
            return scheduler;
        }

        public int requestedRange() {
            return requestedRange;
        }

        public void ensureRange(int range) {
            if (range > requestedRange) {
                requestedRange = range;
            }
        }

        public boolean needsRangeExpansion() {
            return requestedRange > snapshot.coveredRange;
        }

        public long secondsUntilNextRefresh() {
            return scheduler.secondsUntilNextRefresh();
        }

        public void refresh() {
            Backend live = backend;
            if (live == null) {
                return;
            }
            int range = Math.max(0, requestedRange);
            int cx = live.centerChunkX();
            int cz = live.centerChunkZ();
            Object worldKey = live.worldKey();
            List<String> keys = new ArrayList<>();
            for (String v : live.variants()) {
                keys.add(type.normalize(v));
            }
            Map<Long, Map<String, Double>> data = new LinkedHashMap<>(ChunkRangeReader.chunkCount(range));
            ChunkRangeReader.forEachChunk(cx, cz, range, (x, z) -> {
                Map<String, Double> perVariant = new HashMap<>(Math.max(1, keys.size()));
                for (String key : keys) {
                    perVariant.put(key, live.readChunk(x, z, key));
                }
                data.put(ChunkRangeReader.pack(x, z), Collections.unmodifiableMap(perVariant));
            });
            Snapshot previous = snapshot;
            Snapshot next = new Snapshot(worldKey, cx, cz, range, Collections.unmodifiableMap(data));
            scheduler.markRefreshed();
            if (previous.coveredRange == next.coveredRange
                    && previous.centerX == next.centerX
                    && previous.centerZ == next.centerZ
                    && Objects.equals(previous.worldKey, next.worldKey)
                    && previous.chunkValues.equals(next.chunkValues)) {
                return;
            }
            snapshot = next;
            notifyChanged();
        }

        public double sampledInputAvailable(Cost cost) {
            Snapshot snap = snapshot;
            if (cost.chunkRange > snap.coveredRange) {
                ensureRange(cost.chunkRange);
                return 0.0D;
            }
            double total = 0.0D;
            for (Map.Entry<Long, Map<String, Double>> entry : snap.chunkValues.entrySet()) {
                if (!ChunkRangeReader.isWithinRange(entry.getKey(), snap.centerX, snap.centerZ, cost.chunkRange)) {
                    continue;
                }
                double val = entry.getValue().getOrDefault(cost.variant, 0.0D);
                if (val > cost.minPerChunk) {
                    total += val - cost.minPerChunk;
                }
            }
            return total;
        }

        public double sampledOutputRoom(Cost cost) {
            Snapshot snap = snapshot;
            if (cost.chunkRange > snap.coveredRange) {
                ensureRange(cost.chunkRange);
                return 0.0D;
            }
            double cap = Math.min(type.hardChunkCap, cost.maxPerChunk);
            double total = 0.0D;
            for (Map.Entry<Long, Map<String, Double>> entry : snap.chunkValues.entrySet()) {
                if (!ChunkRangeReader.isWithinRange(entry.getKey(), snap.centerX, snap.centerZ, cost.chunkRange)) {
                    continue;
                }
                double val = entry.getValue().getOrDefault(cost.variant, 0.0D);
                if (cap > val) {
                    total += cap - val;
                }
            }
            return total;
        }

        private void notifyChanged() {
            revision++;
            if (listener != null) {
                listener.run();
            }
        }

        @Override
        public long getRevision() {
            return revision;
        }

        @Override
        public void setChangeListener(Runnable callback) {
            this.listener = callback;
        }
    }

    private static final class Ledger extends BaseLedger<String, Cost> {
        private final List<SnapshotBuffer> buffers = new ArrayList<>(1);
        private final Set<String> activeVariants = new HashSet<>();
        private String[] keys = new String[4];
        private int keyCount;

        @Override
        public boolean supportsSharedInputs() {
            return false;
        }

        void add(SnapshotBuffer buffer) {
            if (!include(buffer)) {
                return;
            }
            buffers.add(buffer);
            Snapshot snap = buffer.snapshot();
            for (Map<String, Double> perVariant : snap.chunkValues.values()) {
                for (Map.Entry<String, Double> entry : perVariant.entrySet()) {
                    if (entry.getValue() > 0.0D && activeVariants.add(entry.getKey())) {
                        if (keyCount == keys.length) {
                            keys = java.util.Arrays.copyOf(keys, keys.length * 2);
                        }
                        keys[keyCount++] = entry.getKey();
                    }
                }
            }
        }

        double availableFor(Cost cost) {
            double best = 0.0D;
            for (SnapshotBuffer buffer : buffers) {
                best = Math.max(best, buffer.sampledInputAvailable(cost));
            }
            return best;
        }

        @Override
        public int localKeyCount() {
            return keyCount;
        }

        @Override
        public String localKey(int index) {
            return keys[index];
        }

        @Override
        public void clear() {
            super.clear();
            buffers.clear();
            activeVariants.clear();
            java.util.Arrays.fill(keys, 0, keyCount, null);
            keyCount = 0;
        }

        @Override
        public boolean isEmpty() {
            return buffers.isEmpty();
        }

        @Override
        public long available(String key) {
            double max = 0.0D;
            for (SnapshotBuffer buffer : buffers) {
                Snapshot snap = buffer.snapshot();
                double sum = 0.0D;
                for (Map<String, Double> perVariant : snap.chunkValues.values()) {
                    sum += Math.max(0.0D, perVariant.getOrDefault(key, 0.0D));
                }
                max = Math.max(max, sum);
            }
            return max >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : (long) max;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            copy.buffers.addAll(buffers);
            for (int i = 0; i < keyCount; i++) {
                if (copy.activeVariants.add(keys[i])) {
                    if (copy.keyCount == copy.keys.length) {
                        copy.keys = java.util.Arrays.copyOf(copy.keys, copy.keys.length * 2);
                    }
                    copy.keys[copy.keyCount++] = keys[i];
                }
            }
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            double need = cost.amount * parallel;
            return Double.isFinite(need) && availableFor(cost) + EPSILON >= need;
        }
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(SnapshotBuffer handler) {
        return true;
    }

    @Override
    public void collectIndexKeys(Cost cost, Consumer<String> sink) {
        sink.accept(cost.variant);
    }

    @Override
    public ResourceLedgerView<String, Cost> createLedgerView() {
        return new Ledger();
    }

    @Override
    public void accumulateIntoLedger(SnapshotBuffer handler, ResourceLedgerView<String, Cost> view) {
        if (handler.type != this) {
            throw new IllegalArgumentException("Mismatched multi-chunk resource");
        }
        ((Ledger) view).add(handler);
    }

    @Override
    public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<String, Cost> view) {
        if (cap <= 0 || cost.amount == 0.0D) {
            return Math.max(cap, 0);
        }
        double avail = ((Ledger) view).availableFor(cost);
        double possible = Math.floor((avail + EPSILON) / cost.amount);
        if (!Double.isFinite(possible) || possible <= 0.0D) {
            return 0;
        }
        return possible >= cap ? cap : (int) possible;
    }

    @Override
    public int computeMaxOutputParallel(Cost cost, int cap, List<SnapshotBuffer> handlers) {
        if (cap <= 0 || cost.amount == 0.0D) {
            return Math.max(cap, 0);
        }
        double bestRoom = 0.0D;
        for (SnapshotBuffer handler : handlers) {
            if (handler.type == this) {
                bestRoom = Math.max(bestRoom, handler.sampledOutputRoom(cost));
            }
        }
        double possible = Math.floor((bestRoom + EPSILON) / cost.amount);
        if (!Double.isFinite(possible) || possible <= 0.0D) {
            return 0;
        }
        return possible >= cap ? cap : (int) possible;
    }

    @Override
    public boolean reserveInput(Cost cost, int parallel, List<SnapshotBuffer> handlers, TransactionLog tx) {
        return reserveMultiChunk(cost, parallel, handlers, false, tx);
    }

    @Override
    public boolean reserveOutput(Cost cost, int parallel, List<SnapshotBuffer> handlers, TransactionLog tx) {
        return reserveMultiChunk(cost, parallel, handlers, true, tx);
    }

    private boolean reserveMultiChunk(
            Cost cost, int parallel, List<SnapshotBuffer> handlers, boolean output, TransactionLog tx) {
        tx.requireOpen();
        if (parallel <= 0 || cost.amount == 0.0D) {
            return true;
        }
        double total = cost.amount * parallel;
        if (!Double.isFinite(total)) {
            tx.rollback();
            return false;
        }
        for (SnapshotBuffer buffer : handlers) {
            if (buffer.type != this || buffer.backend() == null) {
                continue;
            }
            buffer.ensureRange(cost.chunkRange);
            double capacity = output ? liveOutputRoom(buffer.backend(), cost) : liveInputAvailable(buffer.backend(), cost);
            if (capacity + EPSILON >= total) {
                tx.record(new MultiChunkTransferAction(buffer, cost, total, output));
                return true;
            }
        }
        tx.rollback();
        return false;
    }

    private double liveInputAvailable(Backend backend, Cost cost) {
        double sum = 0.0D;
        List<Long> keys = ChunkRangeReader.collectChunkKeys(backend.centerChunkX(), backend.centerChunkZ(), cost.chunkRange);
        for (long key : keys) {
            double v = backend.readChunk(ChunkRangeReader.unpackX(key), ChunkRangeReader.unpackZ(key), cost.variant);
            if (v > cost.minPerChunk) {
                sum += v - cost.minPerChunk;
            }
        }
        return sum;
    }

    private double liveOutputRoom(Backend backend, Cost cost) {
        double cap = Math.min(hardChunkCap, cost.maxPerChunk);
        double sum = 0.0D;
        List<Long> keys = ChunkRangeReader.collectChunkKeys(backend.centerChunkX(), backend.centerChunkZ(), cost.chunkRange);
        for (long key : keys) {
            double v = backend.readChunk(ChunkRangeReader.unpackX(key), ChunkRangeReader.unpackZ(key), cost.variant);
            if (cap > v) {
                sum += cap - v;
            }
        }
        return sum;
    }

    private final class MultiChunkTransferAction implements TransactionLog.Action {
        private final SnapshotBuffer buffer;
        private final Cost cost;
        private final double total;
        private final boolean output;
        private final List<ChunkDelta> applied = new ArrayList<>();

        MultiChunkTransferAction(SnapshotBuffer buffer, Cost cost, double total, boolean output) {
            this.buffer = buffer;
            this.cost = cost;
            this.total = total;
            this.output = output;
        }

        @Override
        public Object owner() {
            return buffer;
        }

        @Override
        public void validate() {
            Backend backend = buffer.backend();
            if (backend == null) {
                throw new TransactionLog.TransferRejected("Multi-chunk backend detached");
            }
            double avail = output ? liveOutputRoom(backend, cost) : liveInputAvailable(backend, cost);
            if (avail + EPSILON < total) {
                throw new TransactionLog.TransferRejected("Multi-chunk supply changed during reservation");
            }
        }

        @Override
        public void commit() {
            validate();
            Backend backend = buffer.backend();
            if (backend == null) {
                throw new TransactionLog.TransferRejected("Multi-chunk backend detached");
            }
            applied.clear();
            boolean ok = output ? commitOutput(backend) : commitInput(backend);
            if (!ok) {
                rollback();
                throw new TransactionLog.TransferRejected("Incomplete multi-chunk transfer");
            }
            buffer.scheduler().recordSuccess();
            buffer.refresh();
        }

        private boolean commitInput(Backend backend) {
            double remaining = total;
            List<Long> keys = ChunkRangeReader.collectChunkKeys(
                    backend.centerChunkX(), backend.centerChunkZ(), cost.chunkRange);
            for (long key : keys) {
                if (remaining <= EPSILON) {
                    break;
                }
                int cx = ChunkRangeReader.unpackX(key);
                int cz = ChunkRangeReader.unpackZ(key);
                double curr = backend.readChunk(cx, cz, cost.variant);
                double available = Math.max(0.0D, curr - cost.minPerChunk);
                double want = Math.min(available, remaining);
                if (want > EPSILON) {
                    double drained = backend.drainChunk(cx, cz, cost.variant, want);
                    if (drained > 0.0D) {
                        applied.add(new ChunkDelta(cx, cz, -drained));
                        remaining -= drained;
                    }
                }
            }
            return remaining <= EPSILON;
        }

        private boolean commitOutput(Backend backend) {
            double cap = Math.min(hardChunkCap, cost.maxPerChunk);
            List<ChunkEntry> chunks = new ArrayList<>();
            ChunkRangeReader.forEachChunk(backend.centerChunkX(), backend.centerChunkZ(), cost.chunkRange, (cx, cz) -> {
                chunks.add(new ChunkEntry(cx, cz, backend.readChunk(cx, cz, cost.variant)));
            });
            chunks.sort(Comparator.comparingDouble(c -> c.value));

            if (outputMode == DistributionMode.LOWEST_FIRST) {
                double remaining = total;
                for (ChunkEntry entry : chunks) {
                    if (remaining <= EPSILON) {
                        break;
                    }
                    double room = Math.max(0.0D, cap - entry.value);
                    double want = Math.min(room, remaining);
                    if (want > EPSILON) {
                        double added = backend.addChunk(entry.cx, entry.cz, cost.variant, want, cap);
                        if (added > 0.0D) {
                            applied.add(new ChunkDelta(entry.cx, entry.cz, added));
                            remaining -= added;
                        }
                    }
                }
                return remaining <= EPSILON;
            }

            // EQUALIZE water-filling algorithm (Blood Magic Demon Will)
            double remaining = total;
            int n = chunks.size();
            for (int i = 0; i < n && remaining > EPSILON; i++) {
                double curr = chunks.get(i).value;
                double next = (i + 1 < n) ? chunks.get(i + 1).value : cap;
                double targetLevel = Math.min(next, cap);
                double diff = targetLevel - curr;
                if (diff <= EPSILON) {
                    continue;
                }
                int count = i + 1;
                double needed = diff * count;
                double perChunk = remaining >= needed ? diff : (remaining / count);
                for (int j = 0; j <= i && remaining > EPSILON; j++) {
                    ChunkEntry entry = chunks.get(j);
                    double want = Math.min(perChunk, Math.max(0.0D, cap - entry.value));
                    if (want > EPSILON) {
                        double added = backend.addChunk(entry.cx, entry.cz, cost.variant, want, cap);
                        if (added > 0.0D) {
                            entry.value += added;
                            applied.add(new ChunkDelta(entry.cx, entry.cz, added));
                            remaining -= added;
                        }
                    }
                }
            }
            return remaining <= EPSILON;
        }

        @Override
        public void rollback() {
            Backend backend = buffer.backend();
            if (backend == null || applied.isEmpty()) {
                return;
            }
            for (int i = applied.size() - 1; i >= 0; i--) {
                ChunkDelta delta = applied.get(i);
                if (delta.delta < 0.0D) {
                    backend.addChunk(delta.cx, delta.cz, cost.variant, -delta.delta, hardChunkCap);
                } else if (delta.delta > 0.0D) {
                    backend.drainChunk(delta.cx, delta.cz, cost.variant, delta.delta);
                }
            }
            applied.clear();
            buffer.refresh();
        }
    }

    private static final class ChunkEntry {
        final int cx;
        final int cz;
        double value;

        ChunkEntry(int cx, int cz, double value) {
            this.cx = cx;
            this.cz = cz;
            this.value = value;
        }
    }

    private static final class ChunkDelta {
        final int cx;
        final int cz;
        final double delta;

        ChunkDelta(int cx, int cz, double delta) {
            this.cx = cx;
            this.cz = cz;
            this.delta = delta;
        }
    }

    @Override
    public void writeStack(ByteBuf buf, Cost cost) {
        PacketBufUtil.writeUtf8(buf, cost.variant);
        buf.writeDouble(cost.amount);
        buf.writeInt(cost.chunkRange);
        buf.writeDouble(cost.minPerChunk);
        buf.writeDouble(cost.maxPerChunk);
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        return new Cost(
                PacketBufUtil.readUtf8(buf),
                buf.readDouble(),
                buf.readInt(),
                buf.readDouble(),
                buf.readDouble());
    }

    @Override
    public ResourceTopFormatter<SnapshotBuffer> topFormatter() {
        return (buffer, out) -> {
            out.accept(loc("top.mmceu.next_refresh") + " " + buffer.secondsUntilNextRefresh());
            Snapshot snap = buffer.snapshot();
            if (snap.coveredRange < 0 || snap.chunkValues.isEmpty()) {
                return;
            }
            Map<String, Double> totals = new LinkedHashMap<>();
            for (Map<String, Double> perVariant : snap.chunkValues.values()) {
                perVariant.forEach((k, v) -> totals.merge(k, v, Double::sum));
            }
            String resourceLabel = loc("jei.mmceu." + id().getPath());
            for (Map.Entry<String, Double> entry : totals.entrySet()) {
                if (entry.getValue() <= 0.0D && totals.size() > 1) {
                    continue;
                }
                String label = entry.getKey().isEmpty()
                        ? resourceLabel
                        : resourceLabel + " (" + variantLabeler.apply(entry.getKey()) + ")";
                String formatted = BigDecimal.valueOf(Math.round(entry.getValue() * 100.0D) / 100.0D)
                        .stripTrailingZeros()
                        .toPlainString();
                out.accept(label + ": " + formatted);
            }
        };
    }
}
