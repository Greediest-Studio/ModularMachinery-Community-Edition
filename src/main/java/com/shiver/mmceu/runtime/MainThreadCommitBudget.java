package com.shiver.mmceu.runtime;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.LongSupplier;

public final class MainThreadCommitBudget {
    public static final long DEFAULT_NANOS = 1_500_000L;

    @FunctionalInterface
    public interface CommitTask {
        void commit();
    }

    private final ArrayBlockingQueue<CommitTask> queue;
    private final LongSupplier clock;

    public MainThreadCommitBudget() {
        this(1024, System::nanoTime);
    }

    public MainThreadCommitBudget(int capacity, LongSupplier clock) {
        queue = new ArrayBlockingQueue<>(capacity);
        this.clock = clock;
    }

    public boolean submit(CommitTask task) {
        return queue.offer(task);
    }

    public int pendingCount() {
        return queue.size();
    }

    public int drainWithinBudget() {
        return drainWithinBudget(DEFAULT_NANOS);
    }

    public int drainWithinBudget(long maxNanos) {
        return drainWithinBudget(maxNanos, pendingCount());
    }

    int drainWithinBudget(long maxNanos, int limit) {
        if (limit == 0) {
            return 0;
        }
        long start = clock.getAsLong();
        int done = 0;
        do {
            CommitTask task = queue.poll();
            if (task == null) {
                break;
            }
            task.commit();
            done++;
        } while (done < limit && clock.getAsLong() - start < maxNanos);
        return done;
    }
}
