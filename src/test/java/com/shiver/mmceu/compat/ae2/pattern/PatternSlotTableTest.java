package com.shiver.mmceu.compat.ae2.pattern;

import static java.util.Collections.singletonList;
import static net.minecraftforge.fluids.FluidRegistry.LAVA;
import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class PatternSlotTableTest {
    private static final String[] KEYS = {"a", "b", "c", "d", "e", "f"};

    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void emptySingleAndSparseSlotsReleaseOnLastDrain() {
        PatternSlotTable table = new PatternSlotTable();
        assertEquals(36, table.size());
        for (int i = 0; i < 36; i++) {
            assertNull(table.get(i));
        }
        assertEquals(0, table.allocatedBuffers());
        assertThrows(IllegalArgumentException.class, () -> table.setPattern(0, " "));
        table.pushItem(7, ItemStack.EMPTY);
        table.pushFluid(7, new FluidStack(WATER, 0));
        assertNull(table.get(7));
        for (int i = 0; i < 6; i++) {
            table.setPattern(i, KEYS[i]);
            assertEquals(i + 1, table.allocatedBuffers());
            assertNull(table.get(i).itemStorage());
            assertNull(table.get(i).fluidStorage());
        }
        assertTrue(table.pushItem(3, new ItemStack(Items.APPLE, 4)).isEmpty());
        assertEquals(20, table.pushFluid(3, new FluidStack(WATER, 20)));
        for (int i = 0; i < 6; i++) {
            table.removePattern(i);
        }
        assertEquals(1, table.allocatedBuffers());
        table.get(3).itemStorage().extractItem(0, 4, false);
        assertNotNull(table.get(3));
        table.get(3).fluidStorage().drain(20, true);
        assertNull(table.get(3));
        assertEquals(0, table.allocatedBuffers());
    }

    @Test
    public void rollbackReattachesOrphanedMaterialsButStaleReferencesCannotOverwriteReload() {
        PatternSlotTable table = new PatternSlotTable();
        table.setPattern(1, "key");
        table.pushItem(1, new ItemStack(Items.APPLE, 4));
        table.pushFluid(1, new FluidStack(WATER, 100));
        table.removePattern(1);
        PatternSlotTable.SlotBuffer buffer = table.get(1);
        NBTTagCompound before = table.writeToNbt();
        TransactionLog tx = new TransactionLog();
        assertTrue(BuiltinResources.ITEM.reserveInput(
                new ItemRequirementStack(Items.APPLE, 0, 4), 1, singletonList(buffer.itemStorage()), tx));
        assertTrue(BuiltinResources.FLUID.reserveInput(
                new FluidRequirementStack(WATER, 100), 1, singletonList(buffer.fluidStorage()), tx));
        tx.record(new TransactionLog.Action() {
            @Override
            public void commit() {
                assertNull(table.get(1));
                throw new IllegalStateException("later action failed");
            }

            @Override
            public void rollback() {}
        });
        assertThrows(IllegalStateException.class, tx::commit);
        assertSame(buffer, table.get(1));
        assertEquals(before, table.writeToNbt());
        buffer.itemStorage().extractItem(0, 4, false);
        buffer.fluidStorage().drain(100, true);
        assertNull(table.get(1));
        table.readFromNbt(new NBTTagCompound());
        buffer.fluidStorage().fill(new FluidStack(LAVA, 30), true);
        assertNull(table.get(1));
    }

    @Test
    public void sparseNbtPreservesTagsOverstacksSharedAndOrphanBuffers() {
        TileHatchStatic host = new TileHatchStatic(HatchSpec.builder("table").build());
        AtomicInteger mask = new AtomicInteger();
        host.subscribe((revision, bits) -> mask.updateAndGet(previous -> previous | bits));
        PatternSlotTable table = new PatternSlotTable(36, host);
        table.setPattern(35, "key");
        table.setPattern(9, "empty");
        ItemStack stack = new ItemStack(Items.APPLE, 4096);
        NBTTagCompound data = new NBTTagCompound();
        data.setString("label", "isolated");
        stack.setTagCompound(data);
        table.pushItem(35, stack);
        table.pushFluid(4, new FluidStack(WATER, 555, data));
        table.sharedItems().setStackInSlot(5, new ItemStack(Items.DIAMOND, 900));
        table.sharedFluids().fill(new FluidStack(LAVA, 80), true);
        assertEquals(ResourceMask.CONTROL | ResourceMask.ITEM | ResourceMask.FLUID, mask.get());
        assertEquals(3, table.allocatedBuffers());
        NBTTagCompound nbt = table.writeToNbt();
        assertEquals(3, nbt.getTagList("Slots", 10).tagCount());
        PatternSlotTable restored = new PatternSlotTable();
        restored.setPattern(7, "obsolete");
        restored.readFromNbt(nbt);
        assertNull(restored.get(7));
        assertEquals("key", restored.pattern(35));
        assertTrue(ItemStack.areItemStacksEqual(
                stack, restored.get(35).itemStorage().getSlotDirect(0)));
        assertEquals(data, restored.get(4).fluidStorage().getTankDirect(0).tag);
        assertNull(restored.pattern(4));
        assertEquals(900, restored.sharedItems().getSlotDirect(5).getCount());
        assertEquals(80, restored.sharedFluids().getTankDirect(0).amount);
        assertEquals(nbt, restored.writeToNbt());
        restored.readFromNbt(new NBTTagCompound());
        assertTrue(restored.isEmpty());
        assertEquals(0, restored.allocatedBuffers());
    }
}
