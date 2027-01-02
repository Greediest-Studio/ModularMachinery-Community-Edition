package com.shiver.mmceu.compat.multichunk;

import static com.shiver.mmceu.compat.multichunk.ChunkAllocation.tol;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType.Backend;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType.Cost;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType.SnapshotBuffer;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.annotation.Nullable;

/** One transaction action per resource and world, shared across all hatches in that world. */
final class WorldTransfer implements TransactionLog.Action {
    enum Mode {
        INPUT,
        OUTPUT,
        OPTIONAL_OUTPUT
    }

    @Desugar
    private record Key(MultiChunkResourceType type, Object world) {}

    @Desugar
    private record Leg(SnapshotBuffer buffer, Cost cost, double amount, Mode mode) {
        double cap() {
            return Math.min(buffer.type.hardChunkCap, cost.maxPerChunk);
        }

        double allocate(
                Backend backend, @Nullable Long2DoubleOpenHashMap projected, ChunkAllocation.Transfer transfer) {
            int cx = backend.centerChunkX();
            int cz = backend.centerChunkZ();
            ChunkAllocation.Source source = source(backend, cost.variant, projected);
            return mode == Mode.INPUT
                    ? ChunkAllocation.drain(cx, cz, cost, amount, source, transfer)
                    : ChunkAllocation.fill(cx, cz, cost, amount, cap(), buffer.type.outputMode, source, transfer);
        }

        double simulate(Backend backend, @Nullable Long2DoubleOpenHashMap projected, Long2DoubleOpenHashMap changes) {
            return allocate(backend, projected, (x, z, requested) -> {
                changes.addTo(ChunkRangeReader.pack(x, z), mode == Mode.INPUT ? -requested : requested);
                return requested;
            });
        }
    }

    @Desugar
    private record Applied(Backend backend, String variant, int x, int z, double delta) {}

    private final Key key;
    private final Map<String, Long2DoubleOpenHashMap> projected = new HashMap<>(2);
    private final List<Leg> legs = new ArrayList<>(2);
    private final List<Applied> applied = new ArrayList<>();

    private WorldTransfer(Key key) {
        this.key = key;
    }

    static ChunkAllocation.Source source(Backend backend, String variant, @Nullable Long2DoubleOpenHashMap projected) {
        return (x, z) -> {
            if (!backend.isChunkLoaded(x, z)) return Double.NaN;
            double value = backend.readChunk(x, z, variant);
            return projected == null ? value : value + projected.get(ChunkRangeReader.pack(x, z));
        };
    }

    static boolean reserve(
            MultiChunkResourceType type,
            Cost cost,
            int parallel,
            List<SnapshotBuffer> handlers,
            Mode mode,
            TransactionLog tx) {
        tx.requireOpen();
        if (parallel <= 0 || cost.amount == 0.0D) return true;
        double total = cost.amount * parallel;
        boolean optional = mode == Mode.OPTIONAL_OUTPUT;
        if (!Double.isFinite(total)) {
            if (optional) return true;
            tx.rollback();
            return false;
        }

        // Only merge the winning candidate. A rejected hatch must leave earlier reservations intact.
        WorldTransfer best = null;
        Leg chosen = null;
        Long2DoubleOpenHashMap changes = null;
        for (SnapshotBuffer buffer : handlers) {
            Backend backend = buffer.backend();
            if (buffer.type != type || backend == null) continue;
            buffer.ensureRange(cost.chunkRange);
            Key key = new Key(type, backend.worldKey());
            WorldTransfer pending = tx.findShared(key, WorldTransfer.class);
            Long2DoubleOpenHashMap prior = pending == null ? null : pending.projected.get(cost.variant);
            Long2DoubleOpenHashMap trial = new Long2DoubleOpenHashMap();
            Leg leg = new Leg(buffer, cost, total, mode);
            double remaining = leg.simulate(backend, prior, trial);
            boolean fits = remaining <= tol(total);
            if (!fits && (!optional || total - remaining <= (chosen == null ? 0.0D : chosen.amount))) continue;
            best = pending == null ? new WorldTransfer(key) : pending;
            chosen = fits ? leg : new Leg(buffer, cost, total - remaining, mode);
            changes = trial;
            if (fits) break;
        }
        if (best == null) {
            if (optional) return true;
            tx.rollback();
            return false;
        }
        if (best.legs.isEmpty()) tx.record(best);
        best.legs.add(chosen);
        Long2DoubleOpenHashMap prior = best.projected.putIfAbsent(cost.variant, changes);
        if (prior != null) {
            for (var entry : changes.long2DoubleEntrySet()) {
                prior.addTo(entry.getLongKey(), entry.getDoubleValue());
            }
        }
        return true;
    }

    @Override
    public Object owner() {
        return key;
    }

    private Backend backend(Leg leg) {
        Backend backend = leg.buffer.backend();
        if (backend == null || !Objects.equals(backend.worldKey(), key.world)) {
            throw new TransactionLog.TransferRejected("Multi-chunk backend detached or changed world");
        }
        return backend;
    }

    @Override
    public void validate() {
        // Replay all legs against current balances before the first world write.
        projected.values().forEach(Long2DoubleOpenHashMap::clear);
        for (Leg leg : legs) {
            Long2DoubleOpenHashMap changes = projected.get(leg.cost.variant);
            double remaining = leg.simulate(backend(leg), changes, changes);
            if (remaining > tol(leg.amount) && leg.mode != Mode.OPTIONAL_OUTPUT) {
                throw new TransactionLog.TransferRejected("Multi-chunk supply changed during reservation");
            }
        }
    }

    @Override
    public void commit() {
        for (Leg leg : legs) {
            Backend backend = backend(leg);
            String variant = leg.cost.variant;
            boolean input = leg.mode == Mode.INPUT;
            double remaining = leg.allocate(backend, null, (x, z, requested) -> {
                double moved = input
                        ? backend.drainChunk(x, z, variant, requested)
                        : backend.addChunk(x, z, variant, requested, leg.cap());
                if (!(moved > 0.0D)) return 0.0D;
                applied.add(new Applied(backend, variant, x, z, input ? -moved : moved));
                return moved;
            });
            if (remaining > tol(leg.amount) && leg.mode != Mode.OPTIONAL_OUTPUT) {
                throw new TransactionLog.TransferRejected("Incomplete multi-chunk transfer");
            }
        }
        refresh(true);
    }

    @Override
    public void rollback() {
        if (applied.isEmpty()) return;
        for (int i = applied.size() - 1; i >= 0; i--) {
            Applied change = applied.get(i);
            if (change.delta < 0.0D) {
                change.backend.restoreChunk(change.x, change.z, change.variant, -change.delta, key.type.hardChunkCap);
            } else {
                change.backend.drainChunk(change.x, change.z, change.variant, change.delta);
            }
        }
        applied.clear();
        refresh(false);
    }

    private void refresh(boolean success) {
        Set<SnapshotBuffer> touched = new HashSet<>(legs.size());
        for (Leg leg : legs) {
            if (!touched.add(leg.buffer)) continue;
            if (success) leg.buffer.scheduler().recordSuccess();
            leg.buffer.refresh();
        }
    }
}
