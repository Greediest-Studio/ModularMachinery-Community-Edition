package com.shiver.mmceu.core.diagnostics;

import static org.junit.Assert.*;

import org.junit.Test;

public class RollingMicrosWindowTest {
    @Test
    public void emptyWindowHasFiniteZeros() {
        RollingMicrosWindow.Snapshot s = new RollingMicrosWindow().snapshot();
        assertEquals(0, s.count);
        assertArrayEquals(
                new double[5], new double[] {s.avgMicros, s.maxMicros, s.p50Micros, s.p95Micros, s.p99Micros}, 0);
        assertThrows(IllegalArgumentException.class, () -> new RollingMicrosWindow(0));
    }

    @Test
    public void snapshotDoesNotReorderOrRetainEvictedSamples() {
        RollingMicrosWindow window = new RollingMicrosWindow(3);
        window.recordNanos(9000);
        window.recordNanos(500);
        window.recordNanos(2500);
        RollingMicrosWindow.Snapshot first = window.snapshot();
        window.recordNanos(1500);
        RollingMicrosWindow.Snapshot next = window.snapshot();
        assertEquals(3, next.count);
        assertEquals(9, first.maxMicros, 0);
        assertEquals(1.5, next.avgMicros, 0);
        assertEquals(1.5, next.p50Micros, 0);
        assertEquals(2.5, next.maxMicros, 0);
    }

    @Test
    public void nearestRankUsesOnlyFilledSlots() {
        RollingMicrosWindow window = new RollingMicrosWindow(128);
        for (int i = 100; i > 0; i--) {
            window.recordNanos(i * 1000L);
        }
        RollingMicrosWindow.Snapshot s = window.snapshot();
        assertEquals(100, s.count);
        assertEquals(50.5, s.avgMicros, 0);
        assertEquals(50, s.p50Micros, 0);
        assertEquals(95, s.p95Micros, 0);
        assertEquals(99, s.p99Micros, 0);
        assertEquals(100, s.maxMicros, 0);
    }
}
