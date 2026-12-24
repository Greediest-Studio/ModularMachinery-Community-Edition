package com.shiver.mmceu.core.network;

import org.junit.Test;

import static org.junit.Assert.*;

public class SyncRateLimiterTest {
    private final SyncRateLimiter limiter = new SyncRateLimiter();

    @Test
    public void repeatedUpdatesShareTheFirstDeadline() {
        assertTrue(limiter.tryAcquire(0, 0, 5));
        for (int tick = 0; tick < 5; tick++) {
            assertFalse(limiter.tryAcquire(0, tick, 5));
        }
        assertTrue(limiter.tryAcquire(0, 5, 5));
        assertFalse(limiter.tryAcquire(0, 5, 5));
        assertTrue(limiter.tryAcquire(0, 5, 0));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(1, 1, -1));
    }

    @Test
    public void invalidationAndWorldTimeResetAreLocal() {
        assertTrue(limiter.tryAcquire(-1L, 100, 4));
        assertTrue(limiter.tryAcquire(1L, 100, 4));
        limiter.invalidate(-1L);
        assertTrue(limiter.tryAcquire(-1L, 101, 4));
        assertFalse(limiter.tryAcquire(1L, 101, 4));
        assertTrue(limiter.tryAcquire(1L, 0, 4));
    }

    @Test
    public void expiryCountsOnlyOldEntries() {
        for (int i = 0; i < 100; i++) {
            limiter.tryAcquire(i, i, 5);
        }
        assertEquals(51, limiter.removeExpired(100, 50));
        assertEquals(0, limiter.removeExpired(100, 50));
        assertTrue(limiter.tryAcquire(50, 100, 100));
        assertFalse(limiter.tryAcquire(51, 100, 100));
        assertEquals(50, limiter.removeExpired(200, 50));
    }
}
