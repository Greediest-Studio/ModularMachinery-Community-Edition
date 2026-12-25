package com.shiver.mmceu.hatch.storage;

import static org.junit.Assert.*;

import java.util.Random;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class FlatItemStorageTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    @Test
    public void overstackSimulationAndPublicCopiesAreSafe() {
        FlatItemStorage storage = new FlatItemStorage(2, 512);
        ItemStack input = new ItemStack(Items.IRON_INGOT, 600);
        assertEquals(88, storage.insertItem(0, input, true).getCount());
        assertEquals(0, storage.getRevision());
        ItemStack rest = storage.insertItem(0, input, false);
        assertEquals(600, input.getCount());
        assertEquals(88, rest.getCount());
        rest.shrink(1);
        storage.getStackInSlot(0).setCount(3);
        assertEquals(64, storage.extractItem(0, 512, true).getCount());
        assertEquals(512, storage.countItemMeta(Items.IRON_INGOT, 0));
        storage.setStackInSlot(0, storage.getStackInSlot(0));
        storage.insertItem(0, new ItemStack(Items.DIAMOND), false);
        assertEquals(1, storage.getRevision());
        storage.extractItem(0, 128, false).setCount(2);
        assertEquals(448, storage.getSlotDirect(0).getCount());
        assertEquals(2, storage.getRevision());
        assertFalse(storage.isNativeThreadSafe());
    }

    @Test
    public void aggregateMatchesIndependentSlotScanAfterEveryEdit() {
        FlatItemStorage storage = new FlatItemStorage(8, 128);
        Random random = new Random(712);
        for (int step = 0; step < 500; step++) {
            int slot = random.nextInt(8);
            ItemStack value = new ItemStack(Items.DYE, random.nextInt(128) + 1, random.nextInt(4));
            switch (random.nextInt(4)) {
                case 0:
                    storage.setStackInSlot(slot, value);
                    break;
                case 1:
                    storage.insertItem(slot, value, false);
                    break;
                case 2:
                    storage.setStackInSlot(slot, ItemStack.EMPTY);
                    break;
                default:
                    storage.extractItem(slot, random.nextInt(80), false);
            }
            value.setCount(1);
            long[] totals = new long[4];
            for (int i = 0; i < 8; i++) {
                ItemStack actual = storage.getSlotDirect(i);
                if (!actual.isEmpty()) {
                    totals[actual.getMetadata()] += actual.getCount();
                }
            }
            for (int meta = 0; meta < 4; meta++) {
                assertEquals(totals[meta], storage.countItemMeta(Items.DYE, meta));
                assertEquals(totals[meta] > 0, storage.containsItemMeta(Items.DYE, meta));
            }
        }
    }
}
