package com.shiver.mmceu.hatch;

import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.hatch.RevisionListener;
import com.shiver.mmceu.hatch.behavior.RevisionBus;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.HybridMultiStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class RevisionPushCoalescingTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private static final class Host extends TileHatchStatic {
        long tick;

        Host(HatchSpec spec) {
            super(spec);
        }

        @Override
        public long currentTick() {
            return tick;
        }
    }

    @Test
    public void sixtyFourActualWritesWakeEachSubscriberOnce() {
        Host host = new Host(HatchSpec.builder("bus")
                .behavior(StorageBehaviors.items(1, 128))
                .build());
        FlatItemStorage storage =
                (FlatItemStorage) host.behavior(StorageBehavior.class).handler();
        List<Long> events = new ArrayList<>();
        RevisionListener listener = (rev, mask) -> {
            assertEquals(ResourceMask.ITEM, mask);
            assertEquals(host.getRevision(), rev);
            events.add(rev);
        };
        host.subscribe(listener);
        host.subscribe(listener);
        ItemStack iron = new ItemStack(Items.IRON_INGOT);
        storage.insertItem(0, iron, true);
        assertEquals(0, host.getRevision());
        for (int i = 0; i < 64; i++) {
            storage.insertItem(0, iron, false);
        }
        storage.setStackInSlot(0, storage.getStackInSlot(0));
        storage.extractItem(0, 3, true);
        assertEquals(64, storage.getRevision());
        assertEquals(64, host.getRevision());
        assertEquals(Arrays.asList(1L), events);
        host.tick++;
        storage.extractItem(0, 1, false);
        host.resetCoalescingWindow();
        storage.insertItem(0, iron, false);
        host.unsubscribe(listener);
        host.tick++;
        storage.extractItem(0, 1, false);
        assertEquals(Arrays.asList(1L, 65L, 66L), events);
        assertEquals(67, host.getRevision());
    }

    @Test
    public void hybridEmitsEachNewBitAndTracksOnlyActualChanges() {
        Host host = new Host(HatchSpec.builder("all")
                .behavior(StorageBehaviors.hybrid(() -> new HybridMultiStorage(
                        new FlatItemStorage(2), new FlatFluidStorage(2, 200), new LongEnergyStorage(90))))
                .build());
        HybridMultiStorage storage =
                (HybridMultiStorage) host.behavior(StorageBehavior.class).handler();
        List<Integer> masks = new ArrayList<>();
        host.subscribe((rev, mask) -> masks.add(mask));
        storage.getItems().insertItem(0, new ItemStack(Items.DYE), false);
        storage.getFluids().fill(new FluidStack(WATER, 100), false);
        storage.getFluids().fill(new FluidStack(WATER, 100), true);
        storage.getFluids().drain(25, true);
        storage.getEnergy().receiveEnergy(90, false);
        storage.getEnergy().receiveEnergy(90, false);
        assertEquals(4, host.getRevision());
        assertEquals(4, storage.getRevision());
        assertEquals(Arrays.asList(ResourceMask.ITEM, ResourceMask.FLUID, ResourceMask.ENERGY), masks);
        host.notifyContentChanged(ResourceMask.ENERGY | ResourceMask.CONTROL);
        assertEquals(Integer.valueOf(ResourceMask.CONTROL), masks.get(3));
        LongEnergyStorage extra = new LongEnergyStorage(200);
        storage.register(BuiltinResources.ENERGY, extra);
        host.tick++;
        extra.receiveEnergy(5, false);
        assertEquals(Integer.valueOf(ResourceMask.CUSTOM), masks.get(5));
        assertEquals(7, host.getRevision());
        storage.setChangeListener(null);
        extra.extractEnergy(5, false);
        assertEquals(7, host.getRevision());
    }

    @Test
    public void rollbackOfClockAndMutationDuringDispatchAreSafe() {
        RevisionBus bus = new RevisionBus();
        List<Long> events = new ArrayList<>();
        RevisionListener listener = (rev, bits) -> events.add(rev);
        bus.subscribe((rev, bits) -> bus.unsubscribe(listener));
        bus.subscribe(listener);
        bus.changed(500, 1);
        bus.changed(500, 1);
        bus.subscribe(listener);
        bus.changed(499, 1);
        assertEquals(Arrays.asList(1L, 3L), events);
        assertEquals(3, bus.getRevision());
    }
}
