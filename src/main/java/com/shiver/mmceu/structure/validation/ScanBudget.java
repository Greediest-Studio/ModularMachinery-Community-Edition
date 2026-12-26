package com.shiver.mmceu.structure.validation;

import java.util.function.LongSupplier;

/** Shared by all registered scans and generic controller probes in one world tick. */
final class ScanBudget {
    // Dense, state-only volumes need more throughput. Keep the shorter deadline for
    // ordinary jobs, NBT and user predicates, which can take an unbounded time per call.
    private static final long NANOS_PER_TICK = 3_000_000L;
    private static final long DENSE_NANOS_PER_TICK = 16_000_000L;
    private final LongSupplier clock;
    private final long start;
    private final int limit;
    private int used;

    ScanBudget(int limit, LongSupplier clock) {
        this.limit = limit;
        this.clock = clock;
        start = clock.getAsLong();
    }

    int used() {
        return used;
    }

    int remaining() {
        return limit - used;
    }

    boolean exhausted() {
        return used >= limit || clock.getAsLong() - start >= NANOS_PER_TICK;
    }

    boolean denseExhausted() {
        return used >= limit || clock.getAsLong() - start >= DENSE_NANOS_PER_TICK;
    }

    void consume(int cells) {
        used += cells;
    }
}
