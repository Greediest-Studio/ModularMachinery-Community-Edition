package com.shiver.mmceu.core.diagnostics;

import java.util.Arrays;

/** Fixed-size duration window. Values stay in nanoseconds until a snapshot is requested. */
public final class RollingMicrosWindow {
    private final long[] samples;
    private int next;
    private int count;

    public RollingMicrosWindow() {
        this(128);
    }

    public RollingMicrosWindow(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Window capacity must be positive");
        }
        samples = new long[capacity];
    }

    public synchronized void recordNanos(long nanos) {
        samples[next] = nanos;
        if (++next == samples.length) {
            next = 0;
        }
        if (count < samples.length) {
            count++;
        }
    }

    public Snapshot snapshot() {
        long[] copy;
        synchronized (this) {
            copy = Arrays.copyOf(samples, count);
        }
        Arrays.sort(copy);
        return new Snapshot(copy);
    }

    public static final class Snapshot {
        public final int count;
        public final double avgMicros;
        public final double maxMicros;
        public final double p50Micros;
        public final double p95Micros;
        public final double p99Micros;

        private Snapshot(long[] sorted) {
            count = sorted.length;
            double total = 0;
            for (long nanos : sorted) {
                total += nanos;
            }
            avgMicros = count == 0 ? 0 : total / count / 1000.0;
            maxMicros = percentile(sorted, 100);
            p50Micros = percentile(sorted, 50);
            p95Micros = percentile(sorted, 95);
            p99Micros = percentile(sorted, 99);
        }

        // Nearest rank, including partially filled windows.
        private static double percentile(long[] sorted, int p) {
            if (sorted.length == 0) {
                return 0;
            }
            int rank = (int) ((p * (long) sorted.length + 99) / 100);
            return sorted[rank - 1] / 1000.0;
        }
    }
}
