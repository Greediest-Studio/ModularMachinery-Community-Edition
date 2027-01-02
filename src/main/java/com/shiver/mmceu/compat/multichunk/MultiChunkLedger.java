package com.shiver.mmceu.compat.multichunk;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType.Backend;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType.Cost;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType.Snapshot;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType.SnapshotBuffer;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** Immutable readings plus private, sparse deductions for a single resource type. */
final class MultiChunkLedger extends BaseLedger<String, Cost> {
    @Desugar
    private record Pool(Object world, String variant) {}

    @Desugar
    private record FrozenEntry(Snapshot snapshot, AtomicInteger rangeRequester) {
        boolean covers(int range) {
            if (range <= snapshot.coveredRange) return true;
            rangeRequester.accumulateAndGet(range, Math::max);
            return false;
        }
    }

    // Each overlapping hatch sees the same deductions at absolute chunk coordinates.
    private final Map<Pool, Long2DoubleOpenHashMap> deltas = new HashMap<>(2);
    private final List<FrozenEntry> entries = new ArrayList<>(1);
    private final Set<String> activeVariants = new HashSet<>();
    private String[] keys = new String[4];
    private int keyCount;
    private MultiChunkLedger shared;

    @Override
    public boolean supportsSharedInputs() {
        return true;
    }

    @Override
    public MultiChunkLedger sharedInputs() {
        return shared;
    }

    @Override
    public void shareInputs(BaseLedger<String, Cost> suffix) {
        MultiChunkLedger inputs = (MultiChunkLedger) suffix;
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

    private void append(MultiChunkLedger source) {
        entries.addAll(source.entries);
        for (int i = 0; i < source.keyCount; i++) registerKey(source.keys[i]);
        source.deltas.forEach((pool, changes) -> {
            Long2DoubleOpenHashMap target =
                    deltas.computeIfAbsent(pool, k -> new Long2DoubleOpenHashMap(changes.size()));
            for (var entry : changes.long2DoubleEntrySet()) {
                target.addTo(entry.getLongKey(), entry.getDoubleValue());
            }
        });
    }

    @Override
    public void copyLocalTo(BaseLedger<String, Cost> target) {
        if (target == this) return;
        copySourcesTo(target);
        ((MultiChunkLedger) target).append(this);
    }

    @Override
    public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
        if (target == this) return;
        MultiChunkLedger copy = (MultiChunkLedger) target;
        copyLocalTo(copy);
        if (shared != null) copy.append(shared);
    }

    void add(SnapshotBuffer buffer) {
        if (!include(buffer)) {
            return;
        }
        Snapshot snap = buffer.snapshot();
        entries.add(new FrozenEntry(snap, buffer.requestedRange));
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

    private double available(Snapshot snap, String variant, int range, double floor) {
        Long2DoubleOpenHashMap changes = deltas.isEmpty() ? null : deltas.get(new Pool(snap.worldKey, variant));
        return snap.availableFor(variant, range, floor, changes);
    }

    double availableFor(Cost cost) {
        double best = 0.0D;
        for (FrozenEntry entry : entries) {
            if (entry.covers(cost.chunkRange)) {
                best = Math.max(best, available(entry.snapshot, cost.variant, cost.chunkRange, cost.minPerChunk));
            }
        }
        return shared == null ? best : Math.max(best, shared.availableFor(cost));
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
        deltas.clear();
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
        double best = 0.0D;
        for (FrozenEntry entry : entries) {
            Snapshot snap = entry.snapshot;
            best = Math.max(best, available(snap, key, snap.coveredRange, 0.0D));
        }
        return shared == null ? (long) best : Math.max((long) best, shared.available(key));
    }

    @Override
    public boolean tryDeduct(Cost cost, int parallel) {
        double need = cost.amount * parallel;
        if (!Double.isFinite(need)) return false;
        if (need <= 0.0D) return true;
        if (shared != null) {
            append(shared);
            shared = null;
        }
        // A line must fit one hatch, in the same order used by the live transaction.
        for (FrozenEntry entry : entries) {
            Snapshot snap = entry.snapshot;
            if (!entry.covers(cost.chunkRange)
                    || available(snap, cost.variant, cost.chunkRange, cost.minPerChunk) + ChunkAllocation.tol(need)
                            < need) {
                continue;
            }
            Long2DoubleOpenHashMap changes =
                    deltas.computeIfAbsent(new Pool(snap.worldKey, cost.variant), k -> new Long2DoubleOpenHashMap());
            ChunkAllocation.Source source = snap.source(cost.variant);
            ChunkAllocation.drain(
                    snap.centerX,
                    snap.centerZ,
                    cost,
                    need,
                    (x, z) -> source.read(x, z) + changes.get(ChunkRangeReader.pack(x, z)),
                    (x, z, amount) -> {
                        changes.addTo(ChunkRangeReader.pack(x, z), -amount);
                        return amount;
                    });
            return true;
        }
        return false;
    }
}
