package com.shiver.mmceu.hatch;

import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.behavior.RedstoneBehavior;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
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
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.IItemHandler;
import org.junit.BeforeClass;
import org.junit.Test;

public class HatchBehaviorsNbtTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void exactTankGapsOverstackedItemsTagsAndLongEnergySurviveLoad() {
        HatchSpec spec = HatchSpec.builder("combined")
                .behavior(StorageBehaviors.hybrid(() -> new HybridMultiStorage(
                        new FlatItemStorage(3, 1024),
                        new FlatFluidStorage(3, 100),
                        new LongEnergyStorage(Long.MAX_VALUE))))
                .build();
        TileHatch a = new TileHatchStatic(spec);
        TileHatch b = new TileHatchStatic(spec);
        HybridMultiStorage original =
                (HybridMultiStorage) a.behavior(StorageBehavior.class).handler();
        HybridMultiStorage restored =
                (HybridMultiStorage) b.behavior(StorageBehavior.class).handler();
        assertNotSame(original, restored);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("quality", "perfect");
        ItemStack dye = new ItemStack(Items.DYE, 768, 3);
        dye.setTagCompound(tag);
        original.getItems().setStackInSlot(2, dye);
        original.getFluids().fill(new FluidStack(WATER, 175, tag), true);
        original.getFluids().drain(100, true);
        original.getEnergy().receiveEnergyLong(9_000_000_000L, false);
        assertTrue(a.setColor(0x123456));
        assertEquals(0, b.getRevision());
        restored.getItems().setStackInSlot(0, new ItemStack(Items.COAL));
        List<Integer> events = new ArrayList<>();
        b.subscribe((rev, mask) -> events.add(mask));
        b.readFromNBT(a.writeToNBT(new NBTTagCompound()));
        assertTrue(events.isEmpty());
        assertEquals(a.getRevision(), b.getRevision());
        assertEquals(0x123456, b.color());
        assertTrue(restored.getItems().getSlotDirect(0).isEmpty());
        assertEquals(768, restored.getItems().countItemMeta(Items.DYE, 3));
        assertEquals(tag, restored.getItems().getSlotDirect(2).getTagCompound());
        assertNull(restored.getFluids().getTankDirect(0));
        assertEquals(75, restored.getFluids().getTankDirect(1).amount);
        assertEquals(tag, restored.getFluids().getTankDirect(1).tag);
        assertEquals(9_000_000_000L, restored.getEnergy().getEnergyLong());
        restored.getFluids().drain(1, true);
        assertEquals(Arrays.asList(ResourceMask.FLUID), events);
    }

    @Test
    public void noArgTileRecoversSpecAndSeparateBehaviorSlotsFromRegistry() {
        HatchSpec spec = HatchRegistry.GLOBAL.register(HatchSpec.builder("test:nbt_slots")
                .behavior(StorageBehaviors.items(2, 128))
                .behavior(StorageBehaviors.items(4, 512))
                .build());
        TileHatch tile = new TileHatchStatic(spec);
        List<IItemHandler> handlers = new ArrayList<>();
        tile.collectResourceHandlers(BuiltinResources.ITEM, handlers);
        handlers.get(0).insertItem(1, new ItemStack(Items.DYE, 128), false);
        handlers.get(1).insertItem(3, new ItemStack(Items.EMERALD, 456), false);
        TileHatch restored = new TileHatchStatic();
        restored.readFromNBT(tile.writeToNBT(new NBTTagCompound()));
        assertSame(spec, restored.spec());
        handlers.clear();
        restored.collectResourceHandlers(BuiltinResources.ITEM, handlers);
        assertEquals(128, handlers.get(0).getStackInSlot(1).getCount());
        assertEquals(456, handlers.get(1).getStackInSlot(3).getCount());
    }

    @Test
    public void parallelControllerAcceptsZeroAndRejectsOutOfRangePackets() {
        var spec = HatchSpec.builder("parallel_config")
                .behavior(new ParallelBehavior(100))
                .build();
        var a = new TileHatchStatic(spec);
        var parallel = a.behavior(ParallelBehavior.class);
        assertEquals(100, parallel.parallel());
        parallel.setParallel(0);
        assertEquals(0, parallel.parallel());
        NBTTagCompound saved = new NBTTagCompound();
        parallel.writeToNbt(a, saved);
        parallel.setParallel(75);
        parallel.readFromNbt(a, saved);
        assertEquals(0, parallel.parallel());
        assertFalse(parallel.handleGuiAction(a, null, com.shiver.mmceu.api.hatch.HatchGuiAction.setParallel(101)));
        assertEquals(0, parallel.parallel());
        assertTrue(parallel.handleGuiAction(a, null, com.shiver.mmceu.api.hatch.HatchGuiAction.setParallel(100)));
        assertEquals(100, parallel.parallel());
        assertTrue(parallel.handleGuiAction(a, null, com.shiver.mmceu.api.hatch.HatchGuiAction.setParallel(0)));
        assertEquals(0, parallel.parallel());
    }

    @Test
    public void controlsUpgradesAndPendingPulsePersistOncePerChange() {
        HatchSpec spec = HatchSpec.builder("control")
                .defaultGroupId(5)
                .colorable(false)
                .behavior(new ParallelBehavior(100))
                .behavior(SmartInterfaceBehavior::new)
                .behavior(GroupInputBehavior::new)
                .behavior(new RedstoneBehavior())
                .behavior(new UpgradeBehavior(3))
                .build();
        TileHatch a = new TileHatchStatic(spec);
        List<Integer> events = new ArrayList<>();
        a.subscribe((rev, mask) -> events.add(mask));
        assertFalse(a.setColor(0x112233));
        ParallelBehavior parallel = a.behavior(ParallelBehavior.class);
        parallel.setParallel(75);
        parallel.setParallel(75);
        assertThrows(IllegalArgumentException.class, () -> parallel.setParallel(101));
        a.behavior(SmartInterfaceBehavior.class).set("speed", 1.25F);
        a.behavior(SmartInterfaceBehavior.class).set("speed", 1.25F);
        GroupInputBehavior group = a.behavior(GroupInputBehavior.class);
        assertEquals(5, group.groupId());
        group.setGroupId(7);
        group.setIsolated(true);
        RedstoneBehavior signal = a.behavior(RedstoneBehavior.class);
        assertTrue(signal.enabled());
        signal.setMode(RedstoneBehavior.Mode.PULSE);
        signal.setPowered(true);
        signal.setPowered(true);
        a.behavior(UpgradeBehavior.class).handler().setStackInSlot(2, new ItemStack(Items.EMERALD, 4));
        assertEquals(7, a.getRevision());
        assertEquals(Arrays.asList(ResourceMask.CONTROL, ResourceMask.UPGRADE), events);
        TileHatch b = new TileHatchStatic(spec);
        b.readFromNBT(a.writeToNBT(new NBTTagCompound()));
        assertEquals(75, b.behavior(ParallelBehavior.class).parallel());
        assertEquals(100, b.behavior(ParallelBehavior.class).maxParallel());
        assertEquals("speed", b.behavior(SmartInterfaceBehavior.class).typeKey());
        assertEquals(1.25F, b.behavior(SmartInterfaceBehavior.class).value(), 0);
        assertEquals(7, b.behavior(GroupInputBehavior.class).groupId());
        assertTrue(b.behavior(GroupInputBehavior.class).isolated());
        NBTTagCompound missingGroup = a.writeToNBT(new NBTTagCompound());
        missingGroup.getCompoundTag("Behaviors").getCompoundTag("2").removeTag("Group");
        b.readFromNBT(missingGroup);
        assertEquals(5, b.behavior(GroupInputBehavior.class).groupId());
        assertEquals(4, b.behavior(UpgradeBehavior.class).handler().countItemMeta(Items.EMERALD, 0));
        List<IItemHandler> inputs = new ArrayList<>();
        b.collectResourceHandlers(BuiltinResources.ITEM, inputs);
        assertTrue(inputs.isEmpty());
        RedstoneBehavior pulse = b.behavior(RedstoneBehavior.class);
        assertEquals(RedstoneBehavior.Mode.PULSE, pulse.mode());
        assertTrue(pulse.powered());
        assertTrue(pulse.tryActivate());
        assertFalse(pulse.tryActivate());
        pulse.setPowered(false);
        pulse.setPowered(true);
        assertTrue(pulse.tryActivate());
        pulse.setMode(RedstoneBehavior.Mode.LOW);
        assertFalse(pulse.enabled());
        pulse.setMode(RedstoneBehavior.Mode.HIGH);
        assertTrue(pulse.enabled());
    }

    @Test
    public void corruptEntriesDoNotDiscardValidNeighborsOrExceedReducedCapacities() {
        FlatItemStorage items = new FlatItemStorage(4, 16);
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagList savedItems = new NBTTagList();
        tag.setTag("Items", savedItems);
        for (int slot : new int[] {-1, 9, 0, 0, 1, 2, 3}) {
            NBTTagCompound entry = new ItemStack(Items.COAL).writeToNBT(new NBTTagCompound());
            entry.setInteger("Slot", slot);
            entry.setInteger("Size", slot == 2 ? 0 : savedItems.tagCount() == 2 ? 100 : 7);
            if (slot == 1) {
                entry.setString("id", "removed:missing");
            }
            savedItems.appendTag(entry);
        }
        StorageBehaviors.ITEMS.read(items, tag);
        assertEquals(16, items.getSlotDirect(0).getCount());
        assertTrue(items.getSlotDirect(1).isEmpty());
        assertTrue(items.getSlotDirect(2).isEmpty());
        assertEquals(7, items.getSlotDirect(3).getCount());

        FlatFluidStorage tanks = new FlatFluidStorage(new int[] {100, 200, 300, 400}, true);
        NBTTagList fluids = new NBTTagList();
        tag.setTag("Fluids", fluids);
        for (int slot : new int[] {8, 0, 0, 1, 2, 3}) {
            NBTTagCompound entry = new FluidStack(WATER, 250).writeToNBT(new NBTTagCompound());
            entry.setInteger("Tank", slot);
            if (slot == 1) {
                entry.setString("FluidName", "removed_fluid");
            }
            if (slot == 3) {
                entry.setString("FluidName", "lava");
            }
            fluids.appendTag(entry);
        }
        StorageBehaviors.FLUIDS.read(tanks, tag);
        assertEquals(100, tanks.getTankDirect(0).amount);
        assertNull(tanks.getTankDirect(1));
        assertNull(tanks.getTankDirect(2));
        assertEquals(250, tanks.getTankDirect(3).amount);

        TileHatch tile = new TileHatchStatic(HatchSpec.builder("reduced")
                .behavior(StorageBehaviors.energy(500L, 500L, 500L))
                .build());
        NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
        NBTTagCompound energy = saved.getCompoundTag("Behaviors").getCompoundTag("0");
        energy.setLong("Energy", Long.MAX_VALUE);
        tile.readFromNBT(saved);
        assertEquals(500, tile.findStorageHandler(LongEnergyStorage.class).getEnergyLong());
        energy.setLong("Energy", -1);
        tile.readFromNBT(saved);
        assertEquals(0, tile.findStorageHandler(LongEnergyStorage.class).getEnergyLong());
    }
}
