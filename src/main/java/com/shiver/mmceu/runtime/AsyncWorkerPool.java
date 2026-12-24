package com.shiver.mmceu.runtime;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Queue.take parks idle workers. Only members of a shared physical component use a serial queue. */
public final class AsyncWorkerPool implements AutoCloseable {
    /** One token per registration, advanced by its owner thread. Never recycle across controller instances. */
    public static final class Generation {
        private volatile long current;
        public long next() { return ++current; }
        public boolean valid(long generation) { return current == generation; }
    }

    static final class SerialQueue implements Runnable {
        private final ArrayDeque<Runnable> waiting = new ArrayDeque<>();
        private boolean running;

        synchronized void enqueue(ThreadPoolExecutor pool, Runnable job) {
            waiting.addLast(job);
            if (!running) {
                running = true;
                pool.execute(this);
            }
        }

        @Override public void run() {
            while (true) {
                Runnable job;
                synchronized (this) {
                    job = waiting.pollFirst();
                    if (job == null) {
                        running = false;
                        return;
                    }
                }
                job.run();
            }
        }
    }

    private final ThreadPoolExecutor executor;
    private final AtomicLong errors = new AtomicLong();
    private int pending;

    public AsyncWorkerPool(int workers) {
        AtomicInteger sequence = new AtomicInteger();
        executor = new ThreadPoolExecutor(workers, workers, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), task -> {
                    Thread thread = new Thread(task, "mmceu-search-" + sequence.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                });
    }

    public void submit(Generation token, long generation, Runnable search) {
        submit(token, generation, null, search, null);
    }

    /** Completion releases the scheduler's reserved queue capacity even for discarded or failed jobs. */
    synchronized void submit(Generation token, long generation, @Nullable SerialQueue group,
                             Runnable search, @Nullable Runnable completion) {
        if (executor.isShutdown()) throw new RejectedExecutionException("Search pool closed");
        pending++;
        Runnable job = () -> {
            try {
                if (token.valid(generation)) search.run();
            } catch (Throwable failure) {
                errors.incrementAndGet();
            } finally {
                try {
                    if (completion != null) completion.run();
                } finally {
                    completed();
                }
            }
        };
        if (group == null) executor.execute(job);
        else group.enqueue(executor, job);
    }

    private synchronized void completed() {
        if (--pending == 0) notifyAll();
    }

    public long errorCount() { return errors.get(); }
    public synchronized void awaitIdle() throws InterruptedException {
        while (pending != 0) wait();
    }

    public synchronized void shutdown() { executor.shutdown(); }
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        return executor.awaitTermination(timeout, unit);
    }
    @Override public void close() { shutdown(); }
}
