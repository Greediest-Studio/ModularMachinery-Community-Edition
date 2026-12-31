package com.shiver.mmceu.structure.compiled;

import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.structure.validation.WorldStructureAccess;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.util.math.BlockPos;

/** Server-thread work shared by all controllers in a world. A cursor never expands repeated slices. */
public final class StructureVisualUpdates {
    private static final int CELLS_PER_TICK = 256;
    private static final int SLICE = 32;
    private static final long NANOS_PER_TICK = 2_000_000L;
    private final Map<BlockPos, ArrayDeque<Update>> pending = new LinkedHashMap<>();
    private int immediate = SLICE;
    private boolean draining;
    private long spentNanos;
    private final boolean standalone;

    public StructureVisualUpdates() {
        this(false);
    }

    private StructureVisualUpdates(boolean standalone) {
        this.standalone = standalone;
    }

    /** Standalone previews have no world tick hook. Controllers always supply the world's queue. */
    public static StructureVisualUpdates forAccess(StructureAccess world) {
        return world instanceof WorldStructureAccess access && !access.world().isRemote
                ? access.visuals()
                : new StructureVisualUpdates(true);
    }

    public interface Action {
        void apply(StructureAccess world, int x, int y, int z);
    }

    public void submit(
            CompiledStructure structure,
            StructureAccess world,
            BlockPos origin,
            int[] repeats,
            int[] directions,
            boolean components,
            boolean reset,
            Action action) {
        if (components ? !structure.hasStatedComponents() : !structure.hasColorableCells()) return;
        BlockPos key = origin.toImmutable();
        ArrayDeque<Update> queue = pending.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        // Keep old-layout cleanup ahead of a replacement, but coalesce flips in the same footprint.
        queue.removeIf(job -> job.components == components
                && job.structure == structure
                && Arrays.equals(job.repeats, repeats)
                && Arrays.equals(job.directions, directions));
        queue.addLast(new Update(structure, world, key, repeats, directions, components, reset, action));
        if (standalone && !draining) {
            while (!pending.isEmpty()) tick();
        } else if (!draining && immediate > 0 && spentNanos < NANOS_PER_TICK) {
            immediate -= drain(immediate);
        }
    }

    // A removed controller must still finish clearing its old blocks. Drop only pending applications.
    public void cancelApplications(BlockPos origin) {
        ArrayDeque<Update> queue = pending.get(origin);
        if (queue != null) {
            queue.removeIf(job -> !job.reset);
            if (queue.isEmpty()) pending.remove(origin);
        }
    }

    public int pendingCount() {
        return pending.size();
    }

    public int tick() {
        int remaining = CELLS_PER_TICK - (SLICE - immediate);
        int used = pending.isEmpty() || spentNanos >= NANOS_PER_TICK ? 0 : drain(remaining);
        immediate = SLICE;
        spentNanos = 0;
        return used;
    }

    public void clear() {
        pending.clear();
        immediate = SLICE;
        spentNanos = 0;
    }

    private int drain(int limit) {
        long start = System.nanoTime();
        int used = 0;
        draining = true;
        try {
            while (!pending.isEmpty() && used < limit) {
                var entry = pending.entrySet().iterator().next();
                BlockPos origin = entry.getKey();
                ArrayDeque<Update> queue = entry.getValue();
                int stop = Math.min(limit, used + SLICE);
                while (used < stop && !queue.isEmpty()) {
                    Update job = queue.getFirst();
                    if (job.step()) {
                        used++;
                    } else {
                        queue.removeFirst();
                    }
                    if (spentNanos + (System.nanoTime() - start) >= NANOS_PER_TICK) {
                        limit = used;
                        break;
                    }
                }
                // Applying a block state can synchronously trigger controller callbacks.
                if (pending.remove(origin, queue) && !queue.isEmpty()) pending.put(origin, queue);
            }
        } finally {
            spentNanos += System.nanoTime() - start;
            draining = false;
        }
        return used;
    }

    private static final class Update {
        private final CompiledStructure structure;
        private final StructureAccess world;
        private final BlockPos origin;
        private final int[] repeats, directions;
        private final boolean components, reset;
        private final Action action;
        private int fixed, pattern, segment, cell;

        Update(
                CompiledStructure structure,
                StructureAccess world,
                BlockPos origin,
                int[] repeats,
                int[] directions,
                boolean components,
                boolean reset,
                Action action) {
            this.structure = structure;
            this.world = world;
            this.origin = origin;
            this.repeats = repeats.clone();
            this.directions = directions == null ? null : directions.clone();
            this.components = components;
            this.reset = reset;
            this.action = action;
        }

        boolean step() {
            BlockPos[] offsets = components ? structure.stated : structure.colorable;
            if (fixed < offsets.length) {
                BlockPos pos = offsets[fixed++];
                action.apply(world, origin.getX() + pos.getX(), origin.getY() + pos.getY(), origin.getZ() + pos.getZ());
                return true;
            }
            while (pattern < repeats.length && pattern < structure.dynamicPatternCount()) {
                CompiledDynamicPattern path =
                        structure.dynamicPattern(pattern).direction(directions == null ? 0 : directions[pattern]);
                int count = repeats[pattern];
                if (segment >= path.segmentCount(count)) {
                    pattern++;
                    segment = 0;
                    continue;
                }
                var slice = path.segment(segment, count);
                int length = components ? slice.stated.length : slice.colorableCount();
                if (cell >= length) {
                    segment = length == 0 && segment < count ? count : segment + 1;
                    cell = 0;
                    continue;
                }
                int j = components ? slice.stated[cell++] : slice.colorable(cell++);
                action.apply(
                        world,
                        origin.getX() + path.offsetX(segment) + slice.x(j),
                        origin.getY() + path.offsetY(segment) + slice.y(j),
                        origin.getZ() + path.offsetZ(segment) + slice.z(j));
                return true;
            }
            return false;
        }
    }
}
