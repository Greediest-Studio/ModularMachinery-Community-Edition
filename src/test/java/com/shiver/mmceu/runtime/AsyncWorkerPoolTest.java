package com.shiver.mmceu.runtime;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class AsyncWorkerPoolTest {
    @Test(timeout = 10000) public void blockedWorkerDiscardsOldGenerationsAndIsolatesFailures() throws Exception {
        AsyncWorkerPool pool = new AsyncWorkerPool(1);
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AsyncWorkerPool.Generation blocker = new AsyncWorkerPool.Generation();
        AsyncWorkerPool.Generation machine = new AsyncWorkerPool.Generation();
        AsyncWorkerPool.Generation other = new AsyncWorkerPool.Generation();
        List<Integer> order = new ArrayList<>();
        AtomicReference<Thread> worker = new AtomicReference<>();
        try {
            pool.submit(blocker, blocker.next(), () -> {
                worker.set(Thread.currentThread());
                entered.countDown();
                try { release.await(); }
                catch (InterruptedException e) { throw new AssertionError(e); }
            });
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            pool.submit(machine, machine.next(), () -> order.add(1));
            pool.submit(other, other.next(), () -> { throw new IllegalStateException("isolated search"); });
            pool.submit(machine, machine.next(), () -> order.add(2));
            pool.submit(blocker, blocker.next(), () -> {
                assertSame(worker.get(), Thread.currentThread());
                order.add(3);
            });
            release.countDown();
            pool.awaitIdle();
            assertEquals(Arrays.asList(2, 3), order);
            assertEquals(1, pool.errorCount());
            assertTrue(worker.get().isDaemon());
        } finally {
            release.countDown();
            pool.shutdown();
        }
        assertTrue(pool.awaitTermination(3, TimeUnit.SECONDS));
        assertThrows(RejectedExecutionException.class, () -> pool.submit(machine, machine.next(), () -> {}));
    }

    @Test(timeout = 10000) public void idleWorkerParksAndWakesForNextSubmission() throws Exception {
        AsyncWorkerPool.Generation token = new AsyncWorkerPool.Generation();
        AtomicReference<Thread> worker = new AtomicReference<>();
        CountDownLatch resumed = new CountDownLatch(1);
        try (AsyncWorkerPool pool = new AsyncWorkerPool(1)) {
            pool.submit(token, token.next(), () -> worker.set(Thread.currentThread()));
            pool.awaitIdle();
            // A parked worker waits on the blocking queue indefinitely. No timing assumption about startup.
            CountDownLatch pause = new CountDownLatch(1);
            for (int i = 0; i < 100 && worker.get().getState() != Thread.State.WAITING; i++) {
                pause.await(2, TimeUnit.MILLISECONDS);
            }
            assertEquals(Thread.State.WAITING, worker.get().getState());
            pool.submit(token, token.next(), resumed::countDown);
            assertTrue(resumed.await(3, TimeUnit.SECONDS));
            pool.awaitIdle();
            assertEquals(0, pool.errorCount());
        }
    }
}
