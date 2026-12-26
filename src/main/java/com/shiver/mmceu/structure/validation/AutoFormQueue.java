package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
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

    public void rememberFailure(Target target, CompiledStructure structure, StructureDiagnostic diagnostic) {
        Probe probe = waiting.get(target);
        if (probe != null) {
            probe.rememberFailure(structure, diagnostic);
        }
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

    void tick(StructureAccess world, ScanBudget budget) {
        for (int jobs = queue.size(); jobs > 0 && !budget.exhausted() && !queue.isEmpty(); jobs--) {
            Probe p = queue.removeFirst();
            if (--p.delay <= 0) {
                p.advance(world, budget);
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
    }

    private static final class Probe {
        final Target target;
        final BlockPos origin;
        final List<AutoFormIndex.Candidate> candidates;
        int minX, minY, minZ, maxX, maxY, maxZ;
        boolean nbt;
        int cursor, delay, backoff;
        SlicedScanSession scan;
        IdentityHashMap<CompiledStructure, FailedCell> failures;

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

        void rememberFailure(CompiledStructure structure, StructureDiagnostic diagnostic) {
            FailedCell cell = FailedCell.from(structure, origin.getX(), origin.getY(), origin.getZ(), diagnostic);
            if (cell != null) {
                if (failures == null) {
                    failures = new IdentityHashMap<>();
                }
                failures.put(structure, cell);
            }
        }

        // A failed mandatory cell can replace this candidate's usual anchor.
        // Even when it now matches, the entire candidate must still pass the scan.
        boolean matchesAnchor(StructureAccess world, AutoFormIndex.Candidate candidate) {
            FailedCell cell = failures == null ? null : failures.get(candidate.structure);
            if (cell == null) {
                return candidate.matches(world, origin);
            }
            if (!world.isChunkLoaded(cell.x >> 4, cell.z >> 4) || cell.checkLoaded(world) != null) {
                return false;
            }
            failures.remove(candidate.structure);
            return true;
        }

        void reset() {
            scan = null;
            cursor = 0;
            delay = 1;
            backoff = 40;
        }

        void advance(StructureAccess world, ScanBudget budget) {
            while (cursor < candidates.size() && !budget.exhausted()) {
                AutoFormIndex.Candidate candidate = candidates.get(cursor);
                if (scan == null) {
                    budget.consume(1);
                    if (!matchesAnchor(world, candidate)) {
                        cursor++;
                        continue;
                    }
                    scan = new SlicedScanSession(
                            candidate.structure, origin.getX(), origin.getY(), origin.getZ(), false, true);
                }
                SlicedScanSession current = scan;
                current.advance(world, budget);
                if (scan != current || !current.complete() || !current.failed()) {
                    return;
                }
                if (candidate.structure.staticStateOnly) {
                    rememberFailure(candidate.structure, current.diagnostic());
                }
                scan = null;
                cursor++;
            }
            if (cursor == candidates.size()) {
                cursor = 0;
                delay = backoff;
                backoff = Math.min(160, backoff * 2);
            }
        }
    }
}
