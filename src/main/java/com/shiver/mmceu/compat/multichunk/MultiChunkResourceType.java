package com.shiver.mmceu.compat.multichunk;

import static com.shiver.mmceu.compat.multichunk.ChunkAllocation.tol;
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
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public final class MultiChunkResourceType
        implements ResourceType<String, MultiChunkResourceType.Cost, MultiChunkResourceType.SnapshotBuffer> {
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
        public static final Snapshot EMPTY = new Snapshot(null, 0, 0, -1, new String[0], new boolean[0], new double[0]);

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

        double availableFor(String variant, int range, double floor, @Nullable Long2DoubleOpenHashMap deltas) {
            int vi = variantIndex(variant);
            if (vi < 0 || range > coveredRange) return 0.0D;
            int side = side();
            double total = 0.0D;
            for (int dx = -range; dx <= range; dx++) {
                int row = (coveredRange + dx) * side;
                for (int dz = -range; dz <= range; dz++) {
                    int index = row + coveredRange + dz;
                    if (!loaded[index]) continue;
                    double value = values[index * variants.length + vi];
                    if (deltas != null) value += deltas.get(ChunkRangeReader.pack(centerX + dx, centerZ + dz));
                    if (value > floor) total += value - floor;
                }
            }
            return total;
        }

        ChunkAllocation.Source source(String variant) {
            int vi = variantIndex(variant);
            return (x, z) -> {
                int index = chunkIndex(x, z);
                return vi < 0 || index < 0 || !loaded[index] ? Double.NaN : values[index * variants.length + vi];
            };
        }

        double outputRoomFor(Cost cost, double hardCap, double target) {
            if (cost.chunkRange > coveredRange) return 0.0D;
            return ChunkAllocation.outputRoom(centerX, centerZ, cost, hardCap, target, source(cost.variant));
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
        final AtomicInteger requestedRange = new AtomicInteger(0);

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
            return snap.availableFor(cost.variant, cost.chunkRange, cost.minPerChunk, null);
        }

        public double sampledOutputRoom(Cost cost) {
            Snapshot snap = snapshot;
            if (cost.chunkRange > snap.coveredRange) {
                ensureRange(cost.chunkRange);
                return 0.0D;
            }
            return snap.outputRoomFor(cost, type.hardChunkCap, Double.MAX_VALUE);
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
        return new MultiChunkLedger();
    }

    @Override
    public void accumulateIntoLedger(SnapshotBuffer handler, ResourceLedgerView<String, Cost> view) {
        if (handler.type != this) {
            throw new IllegalArgumentException("Mismatched multi-chunk resource");
        }
        ((MultiChunkLedger) view).add(handler);
    }

    @Override
    public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<String, Cost> view) {
        if (cap <= 0 || cost.amount == 0.0D) {
            return Math.max(cap, 0);
        }
        double avail = ((MultiChunkLedger) view).availableFor(cost);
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
        double target = Math.min(Double.MAX_VALUE, cost.amount * cap);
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
                if (live == null) continue;
                room = ChunkAllocation.outputRoom(
                        live.centerChunkX(),
                        live.centerChunkZ(),
                        cost,
                        hardChunkCap,
                        target,
                        WorldTransfer.source(live, cost.variant, null));
            } else {
                room = snap.outputRoomFor(cost, hardChunkCap, target);
            }
            if (room >= cost.amount * cap) return cap;
            bestRoom = Math.max(bestRoom, room);
        }
        if (!(bestRoom > 0.0D)) return 0;
        double possible = Math.floor((bestRoom + tol(cost.amount)) / cost.amount);
        return possible >= cap ? cap : (int) possible;
    }

    @Override
    public boolean reserveInput(Cost cost, int parallel, List<SnapshotBuffer> handlers, TransactionLog tx) {
        return WorldTransfer.reserve(this, cost, parallel, handlers, WorldTransfer.Mode.INPUT, tx);
    }

    @Override
    public boolean reserveOutput(Cost cost, int parallel, List<SnapshotBuffer> handlers, TransactionLog tx) {
        return WorldTransfer.reserve(this, cost, parallel, handlers, WorldTransfer.Mode.OUTPUT, tx);
    }

    @Override
    public boolean reserveAvailableOutput(Cost cost, int cap, List<SnapshotBuffer> handlers, TransactionLog tx) {
        return WorldTransfer.reserve(this, cost, cap, handlers, WorldTransfer.Mode.OPTIONAL_OUTPUT, tx);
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
                PacketBufUtil.readUtf8(buf), buf.readDouble(), buf.readInt(), buf.readDouble(), buf.readDouble());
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
                String label = key.isEmpty() ? resourceLabel : resourceLabel + " (" + variantLabeler.apply(key) + ")";
                String formatted = BigDecimal.valueOf(Math.round(totals[vi] * 100.0D) / 100.0D)
                        .stripTrailingZeros()
                        .toPlainString();
                out.accept(label + ": " + formatted);
            }
        };
    }
}
