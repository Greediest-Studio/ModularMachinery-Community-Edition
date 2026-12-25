package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.List;
import net.minecraft.util.math.BlockPos;

public final class AutoFormQueue {
    public interface Target {
        void matched(AutoFormIndex.Candidate candidate, int[] repeats, int[] directions);
    }

    private final IdentityHashMap<Target, Probe> waiting = new IdentityHashMap<>();
    private final ArrayDeque<Probe> queue = new ArrayDeque<>();

    public void schedule(Target target, BlockPos origin, List<AutoFormIndex.Candidate> candidates) {
        cancel(target);
        if (candidates.isEmpty()) {
            return;
        }
        Probe probe = new Probe(target, origin.toImmutable(), candidates);
        waiting.put(target, probe);
        queue.addLast(probe);
    }

    public void cancel(Target target) {
        Probe old = waiting.remove(target);
        if (old != null) {
            queue.remove(old);
        }
    }

    void clear() {
        waiting.clear();
        queue.clear();
    }

    int size() {
        return waiting.size();
    }

    void changed(int x, int y, int z, boolean stateChanged) {
        if (waiting.isEmpty()) {
            return;
        }
        for (Probe probe : waiting.values()) {
            int dx = x - probe.origin.getX(), dy = y - probe.origin.getY(), dz = z - probe.origin.getZ();
            if (dx < probe.minX
                    || dx > probe.maxX
                    || dy < probe.minY
                    || dy > probe.maxY
                    || dz < probe.minZ
                    || dz > probe.maxZ
                    || !stateChanged && !probe.nbt) {
                continue;
            }
            probe.reset();
        }
    }

    void chunkChanged(int cx, int cz) {
        if (waiting.isEmpty()) {
            return;
        }
        for (Probe p : waiting.values()) {
            if (cx >= (p.origin.getX() + p.minX >> 4)
                    && cx <= (p.origin.getX() + p.maxX >> 4)
                    && cz >= (p.origin.getZ() + p.minZ >> 4)
                    && cz <= (p.origin.getZ() + p.maxZ >> 4)) {
                p.reset();
            }
        }
    }

    int tick(StructureAccess world, int budget) {
        int remaining = budget;
        for (int jobs = queue.size(); jobs > 0 && remaining > 0 && !queue.isEmpty(); jobs--) {
            Probe p = queue.removeFirst();
            if (--p.delay <= 0) {
                remaining -= p.advance(world, remaining);
            }
            if (waiting.get(p.target) != p) {
                continue;
            }
            if (p.scan != null && p.scan.complete() && !p.scan.failed()) {
                waiting.remove(p.target);
                p.target.matched(p.candidates.get(p.cursor), p.scan.repeats(), p.scan.directions());
            } else {
                queue.addLast(p);
            }
        }
        return budget - remaining;
    }

    private static final class Probe {
        final Target target;
        final BlockPos origin;
        final List<AutoFormIndex.Candidate> candidates;
        int minX, minY, minZ, maxX, maxY, maxZ;
        boolean nbt;
        int cursor, delay, backoff;
        SlicedScanSession scan;

        Probe(Target target, BlockPos origin, List<AutoFormIndex.Candidate> candidates) {
            this.target = target;
            this.origin = origin;
            this.candidates = candidates;
            for (AutoFormIndex.Candidate candidate : candidates) {
                CompiledStructure c = candidate.structure;
                minX = Math.min(minX, c.minX);
                minY = Math.min(minY, c.minY);
                minZ = Math.min(minZ, c.minZ);
                maxX = Math.max(maxX, c.maxX);
                maxY = Math.max(maxY, c.maxY);
                maxZ = Math.max(maxZ, c.maxZ);
                for (int i = 0; i < c.paletteSize() && !nbt; i++) {
                    nbt = c.matcher(i).requiresTileNbt();
                }
            }
            reset();
        }

        void reset() {
            scan = null;
            cursor = 0;
            delay = 1;
            backoff = 40;
        }

        int advance(StructureAccess world, int budget) {
            int used = 0;
            while (cursor < candidates.size() && used < budget) {
                AutoFormIndex.Candidate candidate = candidates.get(cursor);
                if (scan == null) {
                    used++;
                    if (!candidate.matches(world, origin)) {
                        cursor++;
                        continue;
                    }
                    scan = new SlicedScanSession(
                            candidate.structure, origin.getX(), origin.getY(), origin.getZ(), false, true);
                }
                SlicedScanSession current = scan;
                used += current.advance(world, budget - used);
                if (scan != current || !current.complete() || !current.failed()) {
                    return used;
                }
                scan = null;
                cursor++;
            }
            if (cursor == candidates.size()) {
                cursor = 0;
                delay = backoff;
                backoff = Math.min(160, backoff * 2);
            }
            return used;
        }
    }
}
