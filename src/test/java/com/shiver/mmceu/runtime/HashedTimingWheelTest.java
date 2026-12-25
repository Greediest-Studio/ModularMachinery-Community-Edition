package com.shiver.mmceu.runtime;

import static org.junit.Assert.*;

import com.shiver.mmceu.runtime.HashedTimingWheel.TimerEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class HashedTimingWheelTest {
    @Test
    public void everyDurationThroughFiftyThousandExpiresExactlyOnceAndInOrder() {
        long start = 1_234_567L;
        HashedTimingWheel wheel = new HashedTimingWheel(start);
        for (int duration = 50_000; duration >= 1; duration--) {
            wheel.schedule(start + duration, new TimerEntry());
        }
        long[] seen = {0};
        wheel.advanceTo(start + 50_000, entry -> {
            assertEquals(start + ++seen[0], entry.targetTick());
            assertEquals(entry.targetTick(), wheel.currentTick());
            assertFalse(entry.scheduled());
        });
        assertEquals(50_000L, seen[0]);
        assertEquals(0, wheel.size());
    }

    @Test
    public void fifoCancellationAndRearmingDuringCallback() {
        HashedTimingWheel wheel = new HashedTimingWheel();
        TimerEntry a = new TimerEntry(), b = new TimerEntry(), c = new TimerEntry(), d = new TimerEntry();
        wheel.schedule(512, a);
        wheel.schedule(512, b);
        wheel.schedule(512, c);
        wheel.schedule(1024, d);
        assertThrows(IllegalStateException.class, () -> wheel.schedule(3, c));
        List<TimerEntry> seen = new ArrayList<>();
        wheel.advanceTo(1024, entry -> {
            seen.add(entry);
            if (entry == a && wheel.currentTick() == 512) {
                assertTrue(wheel.cancel(b));
                assertFalse(wheel.cancel(b));
                wheel.schedule(1024, a);
            }
        });
        assertEquals(Arrays.asList(a, c, d, a), seen);
        assertEquals(0, wheel.size());
        assertThrows(IllegalArgumentException.class, () -> wheel.schedule(1024, b));
    }

    @Test
    public void cancellationIsOwnerScopedAndReusable() {
        HashedTimingWheel wheel = new HashedTimingWheel();
        TimerEntry entry = new TimerEntry();
        wheel.schedule(50_000, entry);
        assertFalse(new HashedTimingWheel().cancel(entry));
        assertTrue(wheel.cancel(entry));
        wheel.advanceTo(50_000, ignored -> fail());
        wheel.schedule(50_001, entry);
        wheel.advanceTo(50_001, expired -> assertSame(entry, expired));
        assertFalse(entry.scheduled());
    }
}
