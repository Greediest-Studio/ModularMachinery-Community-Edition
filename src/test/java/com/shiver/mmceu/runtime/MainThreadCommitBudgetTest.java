package com.shiver.mmceu.runtime;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

public class MainThreadCommitBudgetTest {
    @Test
    public void boundedFifoDefersRemainingWorkAndAlwaysMakesProgress() {
        AtomicLong now = new AtomicLong();
        MainThreadCommitBudget queue = new MainThreadCommitBudget(4, now::get);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            int id = i;
            assertTrue(queue.submit(() -> {
                order.add(id);
                now.addAndGet(10);
            }));
        }
        assertFalse(queue.submit(() -> fail()));
        assertEquals(2, queue.drainWithinBudget(20));
        assertEquals(2, queue.pendingCount());
        assertEquals(1, queue.drainWithinBudget(0));
        assertEquals(1, queue.drainWithinBudget(1));
        assertEquals(0, queue.drainWithinBudget(0));
        assertEquals(Arrays.asList(0, 1, 2, 3), order);
    }

    @Test
    public void callbacksCannotExtendTheCurrentBatch() {
        MainThreadCommitBudget queue = new MainThreadCommitBudget(1, () -> 0L);
        AtomicLong count = new AtomicLong();
        queue.submit(() -> assertTrue(queue.submit(count::incrementAndGet)));
        assertEquals(1, queue.drainWithinBudget());
        assertEquals(0, count.get());
        assertEquals(1, queue.drainWithinBudget());
        assertEquals(1, count.get());
    }
}
