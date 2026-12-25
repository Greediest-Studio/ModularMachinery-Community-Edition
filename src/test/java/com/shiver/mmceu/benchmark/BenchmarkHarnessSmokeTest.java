package com.shiver.mmceu.benchmark;

import static com.shiver.mmceu.benchmark.SyntheticMachineFixtures.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;
import java.util.EnumSet;
import org.junit.Test;

public class BenchmarkHarnessSmokeTest {
    @Test(timeout = 1000)
    public void repeatableWorkloadsAndTimedRounds() {
        for (int side : new int[] {32, 64, 160}) {
            Layout layout = structure(side);
            Layout again = structure(side);
            assertEquals(side * side * side - (int) Math.pow(side - 2, 3), layout.coordinates.length);
            assertArrayEquals(layout.coordinates, again.coordinates);
            assertArrayEquals(layout.palette, again.palette);
            int slots = 0;
            int previous = -1;
            for (int i = 0; i < layout.coordinates.length; i++) {
                int pos = layout.coordinates[i];
                int x = pos % side;
                int z = pos / side % side;
                int y = pos / side / side;
                assertTrue(pos > previous && y < side);
                assertTrue(x == 0 || z == 0 || y == 0 || x == side - 1 || z == side - 1 || y == side - 1);
                previous = pos;
                if (layout.palette[i] != 0) {
                    slots++;
                }
            }
            assertTrue(slots > 0 && slots < layout.coordinates.length);
        }

        Machine[] fleet = machines(500, 0.6, 0.3, 0.1, 0.2);
        Machine[] replay = machines(500, 0.6, 0.3, 0.1, 0.2);
        int[] states = new int[3];
        int[] users = new int[500];
        for (int i = 0; i < fleet.length; i++) {
            Machine m = fleet[i];
            assertSame(m.state, replay[i].state);
            assertEquals(m.hatchId, replay[i].hatchId);
            assertEquals(m.nextWakeTick, replay[i].nextWakeTick);
            states[m.state.ordinal()]++;
            users[m.hatchId]++;
        }
        assertArrayEquals(new int[] {300, 150, 50}, states);
        int sharing = 0;
        for (int count : users) {
            if (count > 1) {
                sharing += count;
            }
        }
        assertEquals(100, sharing);

        Recipe[] recipes = recipes(5000);
        Recipe[] repeated = recipes(5000);
        EnumSet<Ingredient> kinds = EnumSet.noneOf(Ingredient.class);
        int catalysts = 0, free = 0, checks = 0;
        for (int i = 0; i < recipes.length; i++) {
            Recipe a = recipes[i], b = repeated[i];
            assertSame(a.ingredient, b.ingredient);
            assertEquals(a.resourceId, b.resourceId);
            assertEquals(a.amount, b.amount);
            assertEquals(a.modeMask, b.modeMask);
            assertTrue(a.modeMask > 0
                    && a.catalyst == b.catalyst
                    && a.zeroConsumption == b.zeroConsumption
                    && a.preCheck == b.preCheck);
            kinds.add(a.ingredient);
            if (a.catalyst) {
                catalysts++;
            }
            if (a.zeroConsumption) {
                free++;
            }
            if (a.preCheck) {
                checks++;
            }
        }
        assertEquals(EnumSet.allOf(Ingredient.class), kinds);
        assertTrue(catalysts > 0 && free > 0 && checks > 0);

        RollingMicrosWindow target = new RollingMicrosWindow(128);
        int[] calls = {0};
        BenchmarkHarness.Result result =
                BenchmarkHarness.run("recordNanos", 1000, 10000, () -> target.recordNanos(++calls[0]));
        assertEquals(11000, calls[0]);
        assertEquals(10000, result.timings.count);
        assertEquals(11, target.snapshot().maxMicros, 0);
        assertTrue(result.timings.p50Micros <= result.timings.p95Micros);
        assertTrue(result.timings.p95Micros <= result.timings.p99Micros);
        assertTrue(result.timings.p99Micros <= result.timings.maxMicros);
        assertTrue(Double.isNaN(result.bytesPerOperation) || result.bytesPerOperation >= 0);
    }
}
