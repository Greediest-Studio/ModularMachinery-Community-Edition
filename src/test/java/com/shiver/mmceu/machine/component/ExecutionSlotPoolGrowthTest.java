package com.shiver.mmceu.machine.component;

import static org.junit.Assert.*;

import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.RecipeDriver;
import com.shiver.mmceu.machine.TileController;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.BeforeClass;
import org.junit.Test;

public class ExecutionSlotPoolGrowthTest {
    @BeforeClass
    public static void setup() {
        Bootstrap.register();
    }

    private static void start(ExecutionSlotPool pool, TileController tile, int index) {
        var proposal = new RecipeDriver.Start(
                tile.captureVersions(), index, 100, ControllerFixture.RECIPE, 1, false, false, false);
        assertTrue(pool.start(proposal, 1));
    }

    @Test
    public void fillingAnEarlierHoleUnlocksAdditionalThreadsWhileLastSlotKeepsRunning() {
        try (var fixture = new ControllerFixture(1, 64, 6)) {
            var driver = new ControllerFixture.Driver();
            driver.automatic = true;
            var tile = fixture.attach(0, driver);
            fixture.form();
            var pool = new ExecutionSlotPool(tile, driver, 64);
            for (int i = 0; i < 64; i++) start(pool, tile, i);
            assertEquals(-1, pool.freeSlot());
            var last = pool.view().get(63);
            pool.completeSlot(0);
            pool.setBaseCapacity(128, fixture.scheduler);
            assertEquals(64, pool.view().size());
            assertEquals(0, pool.freeSlot());

            start(pool, tile, 0);
            assertEquals(64, pool.freeSlot());
            start(pool, tile, 64);
            assertEquals(65, pool.activeCount());
            assertSame(last, pool.view().get(63));
            assertTrue(last.active());
            tile.detach();
        }
    }

    @Test
    public void reloadGrowsOnlyWhenAllMaterializedSlotsAreBusy() {
        try (var fixture = new ControllerFixture(1, 64, 6)) {
            var driver = new ControllerFixture.Driver();
            driver.automatic = true;
            var tile = fixture.attach(0, driver);
            fixture.form();
            var pool = new ExecutionSlotPool(tile, driver, 64);
            start(pool, tile, 63);
            var saved = new NBTTagCompound();
            pool.write(saved);
            var restored = new ExecutionSlotPool(tile, driver, 128);
            restored.read(saved);
            assertEquals(64, restored.view().size());
            assertEquals(0, restored.freeSlot());

            for (int i = 0; i < 63; i++) start(pool, tile, i);
            pool.write(saved);
            restored.read(saved);
            assertEquals(64, restored.freeSlot());
            assertEquals(128, restored.view().size());
            tile.detach();
        }
    }
}
