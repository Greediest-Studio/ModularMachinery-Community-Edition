package com.shiver.mmceu.structure.validation;

import java.util.function.LongSupplier;

/** Shared by all structure scans in one world tick. */
final class ScanBudget {
    static final int CHECK_INTERVAL = 64;
    private static final long NANOS_PER_TICK = 3_000_000L;
    private static final long MIN_SLICE_NANOS = 100_000L;
    private final LongSupplier clock;
    private final long start;
    private final int limit;
    private long deadline = NANOS_PER_TICK;
    private int stop, used, nextCheck;

    ScanBudget(int limit, LongSupplier clock) {
        this.limit = stop = limit;
        this.clock = clock;
        start = clock.getAsLong();
    }

    // Divide the remaining budget, so unused time and cells pass to the next host.
    boolean beginJob(int jobs) {
        long elapsed = clock.getAsLong() - start;
        if (used >= limit || elapsed >= NANOS_PER_TICK) return false;
        stop = used + Math.max(1, (limit - used) / jobs);
        deadline = Math.min(NANOS_PER_TICK, elapsed + Math.max(MIN_SLICE_NANOS, (NANOS_PER_TICK - elapsed) / jobs));
        nextCheck = used;
        return true;
    }

    int used() {
        return used;
    }

    int remaining() {
        return stop - used;
    }

    boolean exhausted() {
        return used >= stop || clock.getAsLong() - start >= deadline;
    }

    // Always count cells exactly. Sample time in batches only for ordinary block states.
    boolean takeCell(boolean live) {
        if (used >= stop) return false;
        if (live || used >= nextCheck) {
            // Cold class loading or chunk checks can spend the first slice before its first cell.
            // Allow exactly one cell of progress in that case and check again immediately.
            boolean expired = exhausted();
            if (expired && used != 0) return false;
            nextCheck = used + (live || expired ? 1 : CHECK_INTERVAL);
        }
        used++;
        return true;
    }

    void consume(int cells) {
        used += cells;
        nextCheck = used;
    }
}
