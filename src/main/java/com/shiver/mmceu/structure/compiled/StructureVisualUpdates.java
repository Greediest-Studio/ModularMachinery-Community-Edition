package com.shiver.mmceu.structure.compiled;

import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.structure.validation.WorldStructureAccess;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import net.minecraft.util.math.BlockPos;

/** Server-thread work shared by all controllers in a world. A cursor never expands repeated slices. */
public final class StructureVisualUpdates {
    // Time is the primary limit. Bound even cheap/no-op passes, and charge more for block updates.
    private static final int WORK_PER_TICK = 4096;
    private static final int COMPONENT_COST = 4;
    private static final int SLICE = 32;
    private static final long NANOS_PER_TICK = 2_000_000L;
    private final Map<BlockPos, ArrayDeque<Update>> pending = new LinkedHashMap<>();
    private final Map<BlockPos, Stop> stops = new LinkedHashMap<>();
    private int immediate = SLICE;
    private int spentWork;
    private boolean draining;
    private long spentNanos, tick;
    private final boolean standalone;
    private final LongSupplier clock;

    public StructureVisualUpdates() {
        this(false, System::nanoTime);
    }

    public StructureVisualUpdates(LongSupplier clock) {
        this(false, clock);
    }

    private StructureVisualUpdates(boolean standalone, LongSupplier clock) {
        this.standalone = standalone;
        this.clock = clock;
    }

    /** Standalone previews have no world tick hook. Controllers always supply the world's queue. */
    public static StructureVisualUpdates forAccess(StructureAccess world) {
        return world instanceof WorldStructureAccess access && !access.world().isRemote
                ? access.visuals()
                : new StructureVisualUpdates(true, System::nanoTime);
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
        submit(structure, world, origin, repeats, directions, components, reset, false, action);
    }

    void submit(
            CompiledStructure structure,
            StructureAccess world,
            BlockPos origin,
            int[] repeats,
            int[] directions,
            boolean components,
            boolean reset,
            boolean transition,
            Action action) {
        if (components ? !structure.hasStatedComponents() : !structure.hasColorableCells()) return;
        BlockPos key = origin.toImmutable();
        ArrayDeque<Update> queue = pending.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        Update next = new Update(structure, world, key, repeats, directions, components, reset, action);
        // A formation or layout change starts with unknown block states. Only an actual
        // transition from a synchronized layout can assume that the untouched tail is correct.
        if (transition) next.reverseLimit = 0;
        for (var it = queue.iterator(); it.hasNext(); ) {
            Update job = it.next();
            if (job.components != components
                    || job.structure != structure
                    || !Arrays.equals(job.repeats, repeats)
                    || !Arrays.equals(job.directions, directions)) continue;
            if (transition && job.reset != reset && job.world == world) {
                next.limit = Math.max(job.visited, job.reverseLimit);
                next.reverseLimit = job.limit;
            }
            it.remove();
        }
        queue.addLast(next);
        if (standalone && !draining) {
            while (!pending.isEmpty()) tick();
        } else if (!draining && immediate > 0 && spentNanos < NANOS_PER_TICK) {
            immediate -= drain(immediate);
        }
    }

    private static final class Stop {
        final long due;
        final Runnable action;

        Stop(long due, Runnable action) {
            this.due = due;
            this.action = action;
        }
    }

    public void deferComponentStop(BlockPos origin, Runnable stop, int delay) {
        if (standalone) {
            stop.run();
        } else if (!stops.containsKey(origin)) {
            stops.put(origin.toImmutable(), new Stop(tick + delay, stop));
        }
    }

    public boolean cancelComponentStop(BlockPos origin) {
        return stops.remove(origin) != null;
    }

    private void advanceStops() {
        // Enqueue expired stops before spending the world's shared write budget.
        draining = true;
        try {
            for (var it = stops.values().iterator(); it.hasNext(); ) {
                Stop stop = it.next();
                if (tick < stop.due) continue;
                it.remove();
                stop.action.run();
            }
        } finally {
            draining = false;
        }
    }

    // A removed controller must still finish clearing its old blocks. Drop only pending applications.
    public void cancelApplications(BlockPos origin) {
        cancelComponentStop(origin);
        ArrayDeque<Update> queue = pending.get(origin);
        if (queue != null) {
            queue.removeIf(job -> !job.reset);
            if (queue.isEmpty()) pending.remove(origin);
        }
    }

    public int pendingCount() {
        return pending.size() + stops.size();
    }

    public long currentTick() {
        return tick;
    }

    public int tick() {
        tick++;
        if (!stops.isEmpty()) advanceStops();
        int used = pending.isEmpty() || spentNanos >= NANOS_PER_TICK ? 0 : drain(WORK_PER_TICK);
        immediate = SLICE;
        spentWork = 0;
        spentNanos = 0;
        return used;
    }

    public void clear() {
        pending.clear();
        stops.clear();
        spentWork = 0;
        immediate = SLICE;
        spentNanos = 0;
    }

    private int drain(int limit) {
        long start = clock.getAsLong(), previous = start;
        int used = 0, nextCheck = 1;
        draining = true;
        try {
            while (!pending.isEmpty() && used < limit) {
                var entry = pending.entrySet().iterator().next();
                BlockPos origin = entry.getKey();
                ArrayDeque<Update> queue = entry.getValue();
                int stop = Math.min(limit, used + SLICE);
                while (used < stop && !queue.isEmpty()) {
                    Update job = queue.getFirst();
                    int cost = job.components ? COMPONENT_COST : 1;
                    if (spentWork + cost > WORK_PER_TICK) {
                        limit = used;
                        break;
                    }
                    if (!job.step()) {
                        queue.removeFirst();
                        continue;
                    }
                    spentWork += cost;
                    used++;
                    // Check the first cell immediately. Batch cheap reads, but shorten the
                    // next batch when a chunk lookup or a state change proves expensive.
                    if (used >= nextCheck) {
                        long now = clock.getAsLong();
                        if (spentNanos + (now - start) >= NANOS_PER_TICK) {
                            limit = used;
                            break;
                        }
                        nextCheck = used + (now - previous >= 250_000L ? 1 : job.components ? 8 : 16);
                        previous = now;
                    }
                }
                // Applying a block state can synchronously trigger controller callbacks.
                if (pending.remove(origin, queue) && !queue.isEmpty()) pending.put(origin, queue);
            }
        } finally {
            spentNanos += clock.getAsLong() - start;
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
        // Bounds for the prefixes that could need this state and the opposite state.
        // Keeping both bounds preserves outstanding work through ON -> OFF -> ON.
        private long limit = Long.MAX_VALUE, reverseLimit = Long.MAX_VALUE, visited;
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
            if (visited >= limit) return false;
            BlockPos[] offsets = components ? structure.stated : structure.colorable;
            if (fixed < offsets.length) {
                BlockPos pos = offsets[fixed++];
                visited++;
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
                visited++;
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
