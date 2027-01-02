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
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public final class MultiChunkResourceType
        implements ResourceType<String, MultiChunkResourceType.Cost, MultiChunkResourceType.SnapshotBuffer> {
    private static final double EPSILON = 1.0E-6D;

    private static double tol(double value) {
        return Math.min(EPSILON, Math.abs(value) * 1.0E-9D);
    }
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

        default boolean isChunkLoaded(int chunkX, int chunkZ) {
            return true;
        }

        double readChunk(int chunkX, int chunkZ, String variant);

        double drainChunk(int chunkX, int chunkZ, String variant, double amount);

        double addChunk(int chunkX, int chunkZ, String variant, double amount, double maxPerChunk);

        /**
         * Restores previously drained resource during transaction rollback without emitting visual effects.
         */
        default double restoreChunk(int chunkX, int chunkZ, String variant, double amount, double maxPerChunk) {
            return addChunk(chunkX, chunkZ, variant, amount, maxPerChunk);
        }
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
        double safeMin = Double.isNaN(minPerChunk) ? Double.NaN : Math.max(0.0D, minPerChunk);
        double safeMax = Double.isNaN(maxPerChunk) ? Double.NaN : Math.min(maxPerChunk, hardChunkCap);
        return new Cost(normalize(variant), amount, chunkRange, safeMin, safeMax);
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
            if (chunkRange < 0 || chunkRange > ChunkRangeReader.MAX_CHUNK_RANGE) {
                throw new IllegalArgumentException(
                        "Chunk range must be in 0.." + ChunkRangeReader.MAX_CHUNK_RANGE + ", got: " + chunkRange);
            }
            if (Double.isNaN(minPerChunk)
                    || Double.isNaN(maxPerChunk)
                    || minPerChunk < 0.0D
                    || maxPerChunk < 0.0D
                    || minPerChunk > maxPerChunk) {
                throw new IllegalArgumentException("minPerChunk and maxPerChunk must be >= 0, not NaN, and min <= max");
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

    /**
     * Immutable flat-array snapshot of a multi-chunk square, safe for lock-free reads from async recipe search threads.
     */
    public static final class Snapshot {
        public static final Snapshot EMPTY =
                new Snapshot(null, 0, 0, -1, new String[0], new boolean[0], new double[0]);

        @Nullable
        public final Object worldKey;

        public final int centerX;
        public final int centerZ;
        public final int coveredRange;
        final String[] variants;
        final boolean[] loaded;
        final double[] values;

        Snapshot(
                @Nullable Object worldKey,
                int centerX,
                int centerZ,
                int coveredRange,
                String[] variants,
                boolean[] loaded,
                double[] values) {
            this.worldKey = worldKey;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.coveredRange = coveredRange;
            this.variants = variants;
            this.loaded = loaded;
            this.values = values;
        }

        int variantIndex(String variant) {
            for (int i = 0; i < variants.length; i++) {
                if (variants[i].equals(variant)) {
                    return i;
                }
            }
            return -1;
        }

        int side() {
            return coveredRange < 0 ? 0 : coveredRange * 2 + 1;
        }

        int chunkIndex(int cx, int cz) {
            if (coveredRange < 0) {
                return -1;
            }
            int dx = cx - (centerX - coveredRange);
            int dz = cz - (centerZ - coveredRange);
            int side = side();
            if (dx < 0 || dx >= side || dz < 0 || dz >= side) {
                return -1;
            }
            return dx * side + dz;
        }

        public double valueAt(long chunkKey, String variant) {
            int cIdx = chunkIndex(ChunkRangeReader.unpackX(chunkKey), ChunkRangeReader.unpackZ(chunkKey));
            int vIdx = variantIndex(variant);
            if (cIdx < 0 || vIdx < 0 || !loaded[cIdx]) {
                return 0.0D;
            }
            return values[cIdx * variants.length + vIdx];
        }

        double availableFor(Cost cost, double[] sourceValues) {
            if (coveredRange < 0 || cost.chunkRange > coveredRange) {
                return 0.0D;
            }
            int vIdx = variantIndex(cost.variant);
            if (vIdx < 0) {
                return 0.0D;
            }
            int side = side();
            int vCount = variants.length;
            int minD = coveredRange - cost.chunkRange;
            int maxD = coveredRange + cost.chunkRange;
            double total = 0.0D;
            for (int dx = minD; dx <= maxD; dx++) {
                int row = dx * side;
                for (int dz = minD; dz <= maxD; dz++) {
                    int cIdx = row + dz;
                    if (!loaded[cIdx]) {
                        continue;
                    }
                    double val = sourceValues[cIdx * vCount + vIdx];
                    if (val > cost.minPerChunk) {
                        total += val - cost.minPerChunk;
                    }
                }
            }
            return total;
        }

        double outputRoomFor(Cost cost, double hardCap) {
            if (coveredRange < 0 || cost.chunkRange > coveredRange) {
                return 0.0D;
            }
            int vIdx = variantIndex(cost.variant);
            if (vIdx < 0) {
                return 0.0D;
            }
            double cap = Math.min(hardCap, cost.maxPerChunk);
            int side = side();
            int vCount = variants.length;
            int minD = coveredRange - cost.chunkRange;
            int maxD = coveredRange + cost.chunkRange;
            double total = 0.0D;
            for (int dx = minD; dx <= maxD; dx++) {
                int row = dx * side;
                for (int dz = minD; dz <= maxD; dz++) {
                    int cIdx = row + dz;
                    if (!loaded[cIdx]) {
                        continue;
                    }
                    double val = values[cIdx * vCount + vIdx];
                    if (cap > val) {
                        total += cap - val;
                    }
                }
            }
            return total;
        }

        double totalForVariant(String variant, double[] sourceValues) {
            if (coveredRange < 0) {
                return 0.0D;
            }
            int vIdx = variantIndex(variant);
            if (vIdx < 0) {
                return 0.0D;
            }
            int vCount = variants.length;
            double sum = 0.0D;
            for (int cIdx = 0; cIdx < loaded.length; cIdx++) {
                if (loaded[cIdx]) {
                    sum += Math.max(0.0D, sourceValues[cIdx * vCount + vIdx]);
                }
            }
            return sum;
        }

        boolean sameData(Snapshot other) {
            return coveredRange == other.coveredRange
                    && centerX == other.centerX
                    && centerZ == other.centerZ
                    && Objects.equals(worldKey, other.worldKey)
                    && Arrays.equals(variants, other.variants)
                    && Arrays.equals(loaded, other.loaded)
                    && Arrays.equals(values, other.values);
        }
    }

    public static final class SnapshotBuffer implements ResourceHandler, ChangeSource {
        public final MultiChunkResourceType type;
        private final AdaptiveRefreshScheduler scheduler;
        private final AtomicInteger requestedRange = new AtomicInteger(0);

        @Nullable
        private volatile Backend backend;

        private volatile Snapshot snapshot = Snapshot.EMPTY;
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
            return requestedRange.get();
        }

        public void ensureRange(int range) {
            int clamped = Math.min(ChunkRangeReader.MAX_CHUNK_RANGE, Math.max(0, range));
            requestedRange.accumulateAndGet(clamped, Math::max);
        }

        public boolean needsRangeExpansion() {
            return requestedRange.get() > snapshot.coveredRange;
        }

        public long secondsUntilNextRefresh() {
            return scheduler.secondsUntilNextRefresh();
        }

        public void refresh() {
            Backend live = backend;
            if (live == null) {
                return;
            }
            int range = Math.max(0, requestedRange.get());
            int cx = live.centerChunkX();
            int cz = live.centerChunkZ();
            Object worldKey = live.worldKey();
            List<String> keyList = new ArrayList<>(4);
            for (String v : live.variants()) {
                String norm = type.normalize(v);
                if (!keyList.contains(norm)) {
                    keyList.add(norm);
                }
            }
            String[] variants = keyList.toArray(new String[0]);
            int vCount = variants.length;
            int side = range * 2 + 1;
            int totalChunks = side * side;
            boolean[] loaded = new boolean[totalChunks];
            double[] values = new double[totalChunks * vCount];
            for (int dx = 0; dx < side; dx++) {
                int x = cx - range + dx;
                int row = dx * side;
                for (int dz = 0; dz < side; dz++) {
                    int z = cz - range + dz;
                    int cIdx = row + dz;
                    if (!live.isChunkLoaded(x, z)) {
                        loaded[cIdx] = false;
                        continue;
                    }
                    loaded[cIdx] = true;
                    int base = cIdx * vCount;
                    for (int vi = 0; vi < vCount; vi++) {
                        values[base + vi] = live.readChunk(x, z, variants[vi]);
                    }
                }
            }
            Snapshot previous = snapshot;
            Snapshot next = new Snapshot(worldKey, cx, cz, range, variants, loaded, values);
            scheduler.markRefreshed();
            if (previous.sameData(next)) {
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
            return snap.availableFor(cost, snap.values);
        }

        public double sampledOutputRoom(Cost cost) {
            Snapshot snap = snapshot;
            if (cost.chunkRange > snap.coveredRange) {
                ensureRange(cost.chunkRange);
                return 0.0D;
            }
            return snap.outputRoomFor(cost, type.hardChunkCap);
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

    private static final class FrozenEntry {
        final Snapshot snapshot;
        final AtomicInteger rangeRequester;
        double[] values; // points to snapshot.values when read-only; cloned on residual mutation

        FrozenEntry(Snapshot snapshot, AtomicInteger rangeRequester, double[] values) {
            this.snapshot = snapshot;
            this.rangeRequester = rangeRequester;
            this.values = values;
        }

        FrozenEntry copyReadOnly() {
            return new FrozenEntry(snapshot, rangeRequester, snapshot.values);
        }

        FrozenEntry copyMutable() {
            return new FrozenEntry(snapshot, rangeRequester, values.clone());
        }
    }

    private static final class Ledger extends BaseLedger<String, Cost> {
        private final List<FrozenEntry> entries = new ArrayList<>(1);
        private final Set<String> activeVariants = new HashSet<>();
        private String[] keys = new String[4];
        private int keyCount;
        private Ledger shared;

        @Override
        public boolean supportsSharedInputs() {
            return true;
        }

        @Override
        public Ledger sharedInputs() {
            return shared;
        }

        @Override
        public void shareInputs(BaseLedger<String, Cost> suffix) {
            Ledger inputs = (Ledger) suffix;
            if (inputs == this || inputs.shared != null) {
                throw new IllegalArgumentException("Nested shared ledger");
            }
            shared = inputs;
        }

        private void registerKey(String key) {
            if (activeVariants.add(key)) {
                if (keyCount == keys.length) {
                    keys = Arrays.copyOf(keys, keys.length * 2);
                }
                keys[keyCount++] = key;
            }
        }

        @Override
        public void copyLocalTo(BaseLedger<String, Cost> target) {
            Ledger copy = (Ledger) target;
            if (copy == this) return;
            copySourcesTo(copy);
            for (FrozenEntry entry : entries) {
                copy.entries.add(entry.copyReadOnly());
            }
            for (int i = 0; i < keyCount; i++) {
                copy.registerKey(keys[i]);
            }
        }

        void add(SnapshotBuffer buffer) {
            if (!include(buffer)) {
                return;
            }
            Snapshot snap = buffer.snapshot();
            entries.add(new FrozenEntry(snap, buffer.requestedRange, snap.values));
            // Expose every variant known to this buffer so cold-start recipes with chunkRange > 0
            // are not pruned by CompiledRecipeBook.filter() before computeMaxInputParallel expands range.
            if (snap.variants.length > 0) {
                for (String v : snap.variants) {
                    registerKey(v);
                }
            } else {
                Backend live = buffer.backend();
                if (live != null) {
                    for (String v : live.variants()) {
                        registerKey(buffer.type.normalize(v));
                    }
                }
            }
        }

        double availableFor(Cost cost) {
            double best = 0.0D;
            for (FrozenEntry entry : entries) {
                if (cost.chunkRange > entry.snapshot.coveredRange) {
                    entry.rangeRequester.accumulateAndGet(
                            Math.min(ChunkRangeReader.MAX_CHUNK_RANGE, cost.chunkRange), Math::max);
                } else {
                    best = Math.max(best, entry.snapshot.availableFor(cost, entry.values));
                }
            }
            if (shared != null) {
                best = Math.max(best, shared.availableFor(cost));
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
            entries.clear();
            activeVariants.clear();
            Arrays.fill(keys, 0, keyCount, null);
            keyCount = 0;
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return entries.isEmpty() && (shared == null || shared.isEmpty());
        }

        @Override
        public long available(String key) {
            double max = 0.0D;
            for (FrozenEntry entry : entries) {
                max = Math.max(max, entry.snapshot.totalForVariant(key, entry.values));
            }
            if (shared != null) {
                max = Math.max(max, (double) shared.available(key));
            }
            return max >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : (long) max;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            for (FrozenEntry entry : entries) {
                copy.entries.add(entry.copyMutable());
            }
            for (int i = 0; i < keyCount; i++) {
                copy.registerKey(keys[i]);
            }
            if (shared != null) {
                for (FrozenEntry entry : shared.entries) {
                    copy.entries.add(entry.copyMutable());
                }
                for (int i = 0; i < shared.keyCount; i++) {
                    copy.registerKey(shared.keys[i]);
                }
            }
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            if (shared != null) {
                for (FrozenEntry entry : shared.entries) {
                    entries.add(entry.copyMutable());
                }
                for (int i = 0; i < shared.keyCount; i++) {
                    registerKey(shared.keys[i]);
                }
                shared = null;
            }
            double need = cost.amount * parallel;
            if (!Double.isFinite(need)) {
                return false;
            }
            if (need <= 0.0D) {
                return true;
            }
            double eps = tol(need);
            for (FrozenEntry entry : entries) {
                Snapshot snap = entry.snapshot;
                if (cost.chunkRange > snap.coveredRange) {
                    entry.rangeRequester.accumulateAndGet(
                            Math.min(ChunkRangeReader.MAX_CHUNK_RANGE, cost.chunkRange), Math::max);
                    continue;
                }
                if (snap.availableFor(cost, entry.values) + eps < need) {
                    continue;
                }
                int vIdx = snap.variantIndex(cost.variant);
                if (vIdx < 0) {
                    continue;
                }
                if (entry.values == snap.values) {
                    entry.values = snap.values.clone();
                }
                int side = snap.side();
                int vCount = snap.variants.length;
                int minD = snap.coveredRange - cost.chunkRange;
                int maxD = snap.coveredRange + cost.chunkRange;
                double remaining = need;
                for (int dx = minD; dx <= maxD && remaining > eps; dx++) {
                    int row = dx * side;
                    for (int dz = minD; dz <= maxD && remaining > eps; dz++) {
                        int cIdx = row + dz;
                        if (!snap.loaded[cIdx]) {
                            continue;
                        }
                        int idx = cIdx * vCount + vIdx;
                        double avail = Math.max(0.0D, entry.values[idx] - cost.minPerChunk);
                        double take = Math.min(avail, remaining);
                        if (take > 0.0D) {
                            entry.values[idx] -= take;
                            remaining -= take;
                        }
                    }
                }
                return true;
            }
            return false;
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
        if (avail <= 0.0D) {
            return 0;
        }
        double possible = Math.floor((avail + tol(cost.amount)) / cost.amount);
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
            if (handler.type != this) {
                continue;
            }
            Snapshot snap = handler.snapshot();
            double room;
            if (cost.chunkRange > snap.coveredRange) {
                handler.ensureRange(cost.chunkRange);
                Backend live = handler.backend();
                room = live != null ? liveOutputRoom(live, cost, null) : 0.0D;
            } else {
                room = snap.outputRoomFor(cost, hardChunkCap);
            }
            bestRoom = Math.max(bestRoom, room);
        }
        if (bestRoom <= 0.0D) {
            return 0;
        }
        double possible = Math.floor((bestRoom + tol(cost.amount)) / cost.amount);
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
            Backend backend = buffer.backend();
            if (buffer.type != this || backend == null) {
                continue;
            }
            buffer.ensureRange(cost.chunkRange);
            Object sharedKey = new SharedWorldKey(this, backend.worldKey());
            PendingWorldTransfer pending = tx.findShared(sharedKey, PendingWorldTransfer.class);
            double capacity = output
                    ? liveOutputRoom(backend, cost, pending)
                    : liveInputAvailable(backend, cost, pending);
            if (capacity + tol(total) >= total) {
                if (pending == null) {
                    pending = new PendingWorldTransfer(sharedKey);
                    tx.record(pending);
                }
                if (pending.stageLeg(buffer, backend, cost, total, output)) {
                    return true;
                }
            }
        }
        tx.rollback();
        return false;
    }

    private double liveInputAvailable(Backend backend, Cost cost, @Nullable PendingWorldTransfer pending) {
        int cx0 = backend.centerChunkX();
        int cz0 = backend.centerChunkZ();
        int r = cost.chunkRange;
        double sum = 0.0D;
        for (int x = cx0 - r; x <= cx0 + r; x++) {
            for (int z = cz0 - r; z <= cz0 + r; z++) {
                if (!backend.isChunkLoaded(x, z)) {
                    continue;
                }
                double v = backend.readChunk(x, z, cost.variant)
                        + (pending == null ? 0.0D : pending.projectedDelta(x, z, cost.variant));
                if (v > cost.minPerChunk) {
                    sum += v - cost.minPerChunk;
                }
            }
        }
        return sum;
    }

    private double liveOutputRoom(Backend backend, Cost cost, @Nullable PendingWorldTransfer pending) {
        double cap = Math.min(hardChunkCap, cost.maxPerChunk);
        int cx0 = backend.centerChunkX();
        int cz0 = backend.centerChunkZ();
        int r = cost.chunkRange;
        double sum = 0.0D;
        for (int x = cx0 - r; x <= cx0 + r; x++) {
            for (int z = cz0 - r; z <= cz0 + r; z++) {
                if (!backend.isChunkLoaded(x, z)) {
                    continue;
                }
                double v = backend.readChunk(x, z, cost.variant)
                        + (pending == null ? 0.0D : pending.projectedDelta(x, z, cost.variant));
                if (cap > v) {
                    sum += cap - v;
                }
            }
        }
        return sum;
    }

    private static final class SharedWorldKey {
        final MultiChunkResourceType type;
        final Object worldKey;

        SharedWorldKey(MultiChunkResourceType type, Object worldKey) {
            this.type = type;
            this.worldKey = worldKey;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof SharedWorldKey other)) return false;
            return type == other.type && Objects.equals(worldKey, other.worldKey);
        }

        @Override
        public int hashCode() {
            return 31 * System.identityHashCode(type) + Objects.hashCode(worldKey);
        }
    }

    private static final class TransferLeg {
        final SnapshotBuffer buffer;
        final Cost cost;
        final double total;
        final boolean output;

        TransferLeg(SnapshotBuffer buffer, Cost cost, double total, boolean output) {
            this.buffer = buffer;
            this.cost = cost;
            this.total = total;
            this.output = output;
        }
    }

    private final class PendingWorldTransfer implements TransactionLog.Action {
        private final Object sharedOwner;
        private final List<TransferLeg> legs = new ArrayList<>(2);
        private final Map<String, Map<Long, Double>> projectedDeltas = new HashMap<>(2);
        private final List<AppliedDelta> applied = new ArrayList<>();

        PendingWorldTransfer(Object sharedOwner) {
            this.sharedOwner = sharedOwner;
        }

        double projectedDelta(int cx, int cz, String variant) {
            Map<Long, Double> perChunk = projectedDeltas.get(variant);
            if (perChunk == null) {
                return 0.0D;
            }
            Double d = perChunk.get(ChunkRangeReader.pack(cx, cz));
            return d == null ? 0.0D : d;
        }

        private void addProjected(int cx, int cz, String variant, double delta) {
            if (delta == 0.0D) {
                return;
            }
            projectedDeltas
                    .computeIfAbsent(variant, k -> new HashMap<>())
                    .merge(ChunkRangeReader.pack(cx, cz), delta, Double::sum);
        }

        boolean stageLeg(SnapshotBuffer buffer, Backend backend, Cost cost, double total, boolean output) {
            int cx0 = backend.centerChunkX();
            int cz0 = backend.centerChunkZ();
            int r = cost.chunkRange;
            double eps = tol(total);
            double remaining = total;
            List<ChunkDelta> staged = new ArrayList<>();
            if (!output) {
                for (int x = cx0 - r; x <= cx0 + r && remaining > eps; x++) {
                    for (int z = cz0 - r; z <= cz0 + r && remaining > eps; z++) {
                        if (!backend.isChunkLoaded(x, z)) {
                            continue;
                        }
                        double curr = backend.readChunk(x, z, cost.variant) + projectedDelta(x, z, cost.variant);
                        double avail = Math.max(0.0D, curr - cost.minPerChunk);
                        double take = Math.min(avail, remaining);
                        if (take > 0.0D) {
                            staged.add(new ChunkDelta(x, z, -take));
                            remaining -= take;
                        }
                    }
                }
            } else {
                double cap = Math.min(hardChunkCap, cost.maxPerChunk);
                List<ChunkEntry> chunks = new ArrayList<>(ChunkRangeReader.chunkCount(r));
                for (int x = cx0 - r; x <= cx0 + r; x++) {
                    for (int z = cz0 - r; z <= cz0 + r; z++) {
                        if (!backend.isChunkLoaded(x, z)) {
                            continue;
                        }
                        double curr = backend.readChunk(x, z, cost.variant) + projectedDelta(x, z, cost.variant);
                        chunks.add(new ChunkEntry(x, z, curr));
                    }
                }
                chunks.sort(Comparator.comparingDouble(c -> c.value));
                if (outputMode == DistributionMode.LOWEST_FIRST) {
                    for (ChunkEntry entry : chunks) {
                        if (remaining <= eps) {
                            break;
                        }
                        double room = Math.max(0.0D, cap - entry.value);
                        double add = Math.min(room, remaining);
                        if (add > 0.0D) {
                            entry.value += add;
                            staged.add(new ChunkDelta(entry.cx, entry.cz, add));
                            remaining -= add;
                        }
                    }
                } else {
                    List<ChunkEntry> active = new ArrayList<>(chunks.size());
                    for (ChunkEntry entry : chunks) {
                        if (cap - entry.value > 0.0D) {
                            active.add(entry);
                        }
                    }
                    while (remaining > eps && !active.isEmpty()) {
                        active.sort(Comparator.comparingDouble(c -> c.value));
                        double minVal = active.get(0).value;
                        double groupEps = tol(Math.max(1.0D, minVal));
                        int groupEnd = 1;
                        while (groupEnd < active.size() && active.get(groupEnd).value - minVal <= groupEps) {
                            groupEnd++;
                        }
                        double nextLevel = groupEnd < active.size() ? Math.min(active.get(groupEnd).value, cap) : cap;
                        double diff = nextLevel - minVal;
                        double targetPerChunk = diff > 0.0D
                                ? Math.min(diff, remaining / groupEnd)
                                : (remaining / groupEnd);
                        if (targetPerChunk <= 0.0D) {
                            break;
                        }
                        boolean progressed = false;
                        List<ChunkEntry> full = null;
                        for (int j = 0; j < groupEnd && remaining > 0.0D; j++) {
                            ChunkEntry entry = active.get(j);
                            double room = Math.max(0.0D, cap - entry.value);
                            double levelCap = Math.max(0.0D, (minVal + targetPerChunk) - entry.value);
                            double want = Math.min(remaining, Math.min(room, levelCap));
                            if (want > 0.0D) {
                                entry.value += want;
                                staged.add(new ChunkDelta(entry.cx, entry.cz, want));
                                remaining -= want;
                                progressed = true;
                            }
                            if (cap - entry.value <= 0.0D) {
                                if (full == null) {
                                    full = new ArrayList<>(2);
                                }
                                full.add(entry);
                            }
                        }
                        if (full != null) {
                            active.removeAll(full);
                        }
                        if (!progressed) {
                            break;
                        }
                    }
                    if (remaining > eps) {
                        chunks.sort(Comparator.comparingDouble(c -> c.value));
                        for (ChunkEntry entry : chunks) {
                            if (remaining <= eps) {
                                break;
                            }
                            double room = Math.max(0.0D, cap - entry.value);
                            double add = Math.min(room, remaining);
                            if (add > 0.0D) {
                                entry.value += add;
                                staged.add(new ChunkDelta(entry.cx, entry.cz, add));
                                remaining -= add;
                            }
                        }
                    }
                }
            }
            if (remaining > eps) {
                return false;
            }
            for (ChunkDelta d : staged) {
                addProjected(d.cx, d.cz, cost.variant, d.delta);
            }
            legs.add(new TransferLeg(buffer, cost, total, output));
            return true;
        }

        @Override
        public Object owner() {
            return sharedOwner;
        }

        @Override
        public void validate() {
            // Re-validate total projected availability across all legs using a temporary scratch map
            PendingWorldTransfer scratch = new PendingWorldTransfer(sharedOwner);
            for (TransferLeg leg : legs) {
                Backend backend = leg.buffer.backend();
                if (backend == null) {
                    throw new TransactionLog.TransferRejected("Multi-chunk backend detached");
                }
                if (!scratch.stageLeg(leg.buffer, backend, leg.cost, leg.total, leg.output)) {
                    throw new TransactionLog.TransferRejected("Multi-chunk supply changed during reservation");
                }
            }
        }

        @Override
        public void commit() {
            applied.clear();
            Set<SnapshotBuffer> touched = new HashSet<>(legs.size());
            for (TransferLeg leg : legs) {
                Backend backend = leg.buffer.backend();
                if (backend == null) {
                    rollback();
                    throw new TransactionLog.TransferRejected("Multi-chunk backend detached");
                }
                boolean ok = leg.output
                        ? commitOutput(backend, leg.cost, leg.total)
                        : commitInput(backend, leg.cost, leg.total);
                if (!ok) {
                    rollback();
                    throw new TransactionLog.TransferRejected("Incomplete multi-chunk transfer");
                }
                touched.add(leg.buffer);
            }
            for (SnapshotBuffer buffer : touched) {
                buffer.scheduler().recordSuccess();
                buffer.refresh();
            }
        }

        private boolean commitInput(Backend backend, Cost cost, double total) {
            double eps = tol(total);
            double remaining = total;
            int cx0 = backend.centerChunkX();
            int cz0 = backend.centerChunkZ();
            int r = cost.chunkRange;
            for (int x = cx0 - r; x <= cx0 + r && remaining > eps; x++) {
                for (int z = cz0 - r; z <= cz0 + r && remaining > eps; z++) {
                    if (!backend.isChunkLoaded(x, z)) {
                        continue;
                    }
                    double curr = backend.readChunk(x, z, cost.variant);
                    double available = Math.max(0.0D, curr - cost.minPerChunk);
                    double want = Math.min(available, remaining);
                    if (want > 0.0D) {
                        double drained = backend.drainChunk(x, z, cost.variant, want);
                        if (drained > 0.0D) {
                            applied.add(new AppliedDelta(backend, cost.variant, x, z, -drained));
                            remaining -= drained;
                        }
                    }
                }
            }
            return remaining <= eps;
        }

        private boolean commitOutput(Backend backend, Cost cost, double total) {
            double eps = tol(total);
            double cap = Math.min(hardChunkCap, cost.maxPerChunk);
            int cx0 = backend.centerChunkX();
            int cz0 = backend.centerChunkZ();
            int r = cost.chunkRange;
            List<ChunkEntry> chunks = new ArrayList<>(ChunkRangeReader.chunkCount(r));
            for (int x = cx0 - r; x <= cx0 + r; x++) {
                for (int z = cz0 - r; z <= cz0 + r; z++) {
                    if (!backend.isChunkLoaded(x, z)) {
                        continue;
                    }
                    chunks.add(new ChunkEntry(x, z, backend.readChunk(x, z, cost.variant)));
                }
            }
            chunks.sort(Comparator.comparingDouble(c -> c.value));

            if (outputMode == DistributionMode.LOWEST_FIRST) {
                return fillGreedy(backend, cost, chunks, total, cap, eps);
            }

            // EQUALIZE water-filling algorithm (Blood Magic Demon Will) with partial-accept & remainder robustness
            double remaining = total;
            List<ChunkEntry> active = new ArrayList<>(chunks.size());
            for (ChunkEntry entry : chunks) {
                if (cap - entry.value > 0.0D) {
                    active.add(entry);
                }
            }
            while (remaining > eps && !active.isEmpty()) {
                active.sort(Comparator.comparingDouble(c -> c.value));
                double minVal = active.get(0).value;
                double groupEps = tol(Math.max(1.0D, minVal));
                int groupEnd = 1;
                while (groupEnd < active.size() && active.get(groupEnd).value - minVal <= groupEps) {
                    groupEnd++;
                }
                double nextLevel = groupEnd < active.size() ? Math.min(active.get(groupEnd).value, cap) : cap;
                double diff = nextLevel - minVal;
                double targetPerChunk = diff > 0.0D
                        ? Math.min(diff, remaining / groupEnd)
                        : (remaining / groupEnd);
                if (targetPerChunk <= 0.0D) {
                    break;
                }
                boolean progressed = false;
                List<ChunkEntry> rejected = null;
                for (int j = 0; j < groupEnd && remaining > 0.0D; j++) {
                    ChunkEntry entry = active.get(j);
                    double room = Math.max(0.0D, cap - entry.value);
                    double levelCap = Math.max(0.0D, (minVal + targetPerChunk) - entry.value);
                    double want = Math.min(remaining, Math.min(room, levelCap));
                    if (want <= 0.0D) {
                        continue;
                    }
                    double added = backend.addChunk(entry.cx, entry.cz, cost.variant, want, cap);
                    if (added > 0.0D) {
                        entry.value += added;
                        applied.add(new AppliedDelta(backend, cost.variant, entry.cx, entry.cz, added));
                        remaining -= added;
                        progressed = true;
                    }
                    if (added <= 0.0D || added + tol(want) < want || cap - entry.value <= 0.0D) {
                        if (rejected == null) {
                            rejected = new ArrayList<>(2);
                        }
                        rejected.add(entry);
                    }
                }
                if (rejected != null) {
                    active.removeAll(rejected);
                }
                if (!progressed) {
                    break;
                }
            }
            if (remaining > eps) {
                chunks.sort(Comparator.comparingDouble(c -> c.value));
                return fillGreedy(backend, cost, chunks, remaining, cap, eps);
            }
            return true;
        }

        private boolean fillGreedy(
                Backend backend, Cost cost, List<ChunkEntry> chunks, double remaining, double cap, double eps) {
            for (ChunkEntry entry : chunks) {
                if (remaining <= eps) {
                    break;
                }
                double room = Math.max(0.0D, cap - entry.value);
                double want = Math.min(room, remaining);
                if (want > 0.0D) {
                    double added = backend.addChunk(entry.cx, entry.cz, cost.variant, want, cap);
                    if (added > 0.0D) {
                        entry.value += added;
                        applied.add(new AppliedDelta(backend, cost.variant, entry.cx, entry.cz, added));
                        remaining -= added;
                    }
                }
            }
            return remaining <= eps;
        }

        @Override
        public void rollback() {
            if (applied.isEmpty()) {
                return;
            }
            for (int i = applied.size() - 1; i >= 0; i--) {
                AppliedDelta delta = applied.get(i);
                if (delta.delta < 0.0D) {
                    delta.backend.restoreChunk(delta.cx, delta.cz, delta.variant, -delta.delta, hardChunkCap);
                } else if (delta.delta > 0.0D) {
                    delta.backend.drainChunk(delta.cx, delta.cz, delta.variant, delta.delta);
                }
            }
            applied.clear();
            Set<SnapshotBuffer> refreshed = new HashSet<>(legs.size());
            for (TransferLeg leg : legs) {
                if (refreshed.add(leg.buffer)) {
                    leg.buffer.refresh();
                }
            }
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

    private static final class AppliedDelta {
        final Backend backend;
        final String variant;
        final int cx;
        final int cz;
        final double delta;

        AppliedDelta(Backend backend, String variant, int cx, int cz, double delta) {
            this.backend = backend;
            this.variant = variant;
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
            if (snap.coveredRange < 0 || snap.variants.length == 0) {
                return;
            }
            int vCount = snap.variants.length;
            double[] totals = new double[vCount];
            for (int cIdx = 0; cIdx < snap.loaded.length; cIdx++) {
                if (!snap.loaded[cIdx]) {
                    continue;
                }
                int base = cIdx * vCount;
                for (int vi = 0; vi < vCount; vi++) {
                    totals[vi] += snap.values[base + vi];
                }
            }
            String resourceLabel = loc("jei.mmceu." + id().getPath());
            for (int vi = 0; vi < vCount; vi++) {
                if (totals[vi] <= 0.0D && vCount > 1) {
                    continue;
                }
                String key = snap.variants[vi];
                String label = key.isEmpty()
                        ? resourceLabel
                        : resourceLabel + " (" + variantLabeler.apply(key) + ")";
                String formatted = BigDecimal.valueOf(Math.round(totals[vi] * 100.0D) / 100.0D)
                        .stripTrailingZeros()
                        .toPlainString();
                out.accept(label + ": " + formatted);
            }
        };
    }
}
