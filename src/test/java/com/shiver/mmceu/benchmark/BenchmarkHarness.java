package com.shiver.mmceu.benchmark;

import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.management.ManagementFactory;
import java.util.Locale;

/** One operation per round, measured on the calling thread. */
public final class BenchmarkHarness {
    private BenchmarkHarness() {}

    public static Result run(String name, int warmupRounds, int sampleRounds, Runnable operation) {
        if (warmupRounds < 0 || sampleRounds <= 0) {
            throw new IllegalArgumentException("Expected nonnegative warmup and positive sample count");
        }
        RollingMicrosWindow window = new RollingMicrosWindow(sampleRounds);
        for (int i = 0; i < warmupRounds; i++) {
            operation.run();
        }
        MethodHandle allocationCounter = allocationCounter();
        long threadId = Thread.currentThread().getId();
        allocatedBytes(allocationCounter, threadId); // initialize the optional counter before sampling
        long before = allocatedBytes(allocationCounter, threadId);
        for (int i = 0; i < sampleRounds; i++) {
            long start = System.nanoTime();
            operation.run();
            window.recordNanos(System.nanoTime() - start);
        }
        long after = allocatedBytes(allocationCounter, threadId);
        double bytes = before >= 0 && after >= before ? (after - before) / (double) sampleRounds : Double.NaN;
        Result result = new Result(window.snapshot(), bytes);
        System.out.println(name + " " + result);
        return result;
    }

    // The extended MXBean is optional. Never change JVM-wide allocation tracking settings.
    private static MethodHandle allocationCounter() {
        try {
            Object bean = ManagementFactory.getThreadMXBean();
            Class<?> extension = Class.forName("com.sun.management.ThreadMXBean");
            if (extension.isInstance(bean)
                    && Boolean.TRUE.equals(extension.getMethod("isThreadAllocatedMemorySupported").invoke(bean))
                    && Boolean.TRUE.equals(extension.getMethod("isThreadAllocatedMemoryEnabled").invoke(bean))) {
                return MethodHandles.publicLookup().unreflect(extension.getMethod("getThreadAllocatedBytes", long.class))
                        .bindTo(bean);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Timing remains available on runtimes without this management extension.
        }
        return null;
    }

    private static long allocatedBytes(MethodHandle counter, long threadId) {
        if (counter == null) {
            return -1;
        }
        try {
            return (long) counter.invokeExact(threadId);
        } catch (Error e) {
            throw e;
        } catch (Throwable unavailable) {
            return -1;
        }
    }

    public static final class Result {
        public final RollingMicrosWindow.Snapshot timings;
        /** NaN when this JVM does not expose a usable allocation counter. */
        public final double bytesPerOperation;

        private Result(RollingMicrosWindow.Snapshot timings, double bytesPerOperation) {
            this.timings = timings;
            this.bytesPerOperation = bytesPerOperation;
        }

        @Override
        public String toString() {
            String allocation = Double.isNaN(bytesPerOperation) ? "n/a"
                    : String.format(Locale.ROOT, "%.2f B/op", bytesPerOperation);
            return String.format(Locale.ROOT, "n=%d P50=%.3f P95=%.3f P99=%.3f Avg=%.3f Max=%.3f µs, allocation=%s",
                    timings.count, timings.p50Micros, timings.p95Micros, timings.p99Micros,
                    timings.avgMicros, timings.maxMicros, allocation);
        }
    }
}
