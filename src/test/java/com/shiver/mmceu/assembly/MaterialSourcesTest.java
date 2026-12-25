package com.shiver.mmceu.assembly;

import static net.minecraftforge.fluids.FluidRegistry.LAVA;
import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.assembly.source.CompositeMaterialSource;
import com.shiver.mmceu.assembly.source.FluidContainerSource;
import com.shiver.mmceu.assembly.source.MaterialSource;
import com.shiver.mmceu.assembly.source.NestedContainerSource;
import com.shiver.mmceu.assembly.source.PlayerInventorySource;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.templates.FluidHandlerItemStack;
import net.minecraftforge.items.ItemStackHandler;
import org.junit.BeforeClass;
import org.junit.Test;

public class MaterialSourcesTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void exactMetaAndNbtAndSimulation() {
        ItemStackHandler slots = new ItemStackHandler(3);
        ItemStack wool = new ItemStack(Blocks.WOOL, 4, 3);
        slots.setStackInSlot(0, new ItemStack(Blocks.WOOL, 5, 4));
        slots.setStackInSlot(1, wool.copy());
        wool.setStackDisplayName("label");
        slots.setStackInSlot(2, wool.copy());
        PlayerInventorySource source = new PlayerInventorySource(slots);
        assertEquals(4, source.extractItem(wool, 10, true));
        assertEquals(4, slots.getStackInSlot(2).getCount());
        assertEquals(3, source.extractItem(wool, 3, false));
        assertEquals(1, slots.getStackInSlot(2).getCount());
        assertEquals(4, slots.getStackInSlot(1).getCount());
        assertEquals(5, slots.getStackInSlot(0).getCount());
        assertEquals(0, source.insertItem(wool, false));
        assertEquals(5, slots.getStackInSlot(2).getCount());
    }

    @Test
    public void shulkerNbtAndBagHandlerRoundTripAndPreserveMetadata() {
        ItemStackHandler slots = new ItemStackHandler(2);
        ItemStack box = new ItemStack(Blocks.RED_SHULKER_BOX);
        box.getOrCreateSubCompound("BlockEntityTag").setString("CustomName", "supplies");
        slots.setStackInSlot(0, box);
        ItemStack stone = new ItemStack(Blocks.STONE, 6);
        NestedContainerSource source = new NestedContainerSource(slots);
        assertEquals(0, source.insertItem(stone, true));
        assertFalse(box.getSubCompound("BlockEntityTag").hasKey("Items"));
        assertEquals(0, source.insertItem(stone, false));
        assertEquals(
                1,
                slots.getStackInSlot(0)
                        .getSubCompound("BlockEntityTag")
                        .getTagList("Items", 10)
                        .tagCount());
        assertEquals(6, source.extractItem(stone, 10, true));
        assertEquals(6, source.extractItem(stone, 10, false));
        assertEquals(
                "supplies",
                slots.getStackInSlot(0).getSubCompound("BlockEntityTag").getString("CustomName"));
        assertEquals(0, source.extractItem(stone, 1, false));
        assertEquals(1, source.insertItem(box, false));
        slots.setStackInSlot(0, ItemStack.EMPTY);
        slots.setStackInSlot(1, new ItemStack(Items.LEATHER_CHESTPLATE));
        ItemStackHandler bag = new ItemStackHandler(1);
        source = new NestedContainerSource(slots, stack -> bag);
        assertEquals(0, source.insertItem(stone, false));
        assertEquals(6, bag.getStackInSlot(0).getCount());
        assertEquals(6, source.extractItem(stone, 7, false));
        assertTrue(bag.getStackInSlot(0).isEmpty());
    }

    @Test
    public void bucketConversionsAreWholeAndRespectFreeSpace() {
        ItemStackHandler slots = new ItemStackHandler(1);
        FluidContainerSource source = new FluidContainerSource(slots);
        for (Fluid fluid : new Fluid[] {WATER, LAVA}) {
            Item filled = fluid == WATER ? Items.WATER_BUCKET : Items.LAVA_BUCKET;
            slots.setStackInSlot(0, new ItemStack(filled));
            FluidStack request = new FluidStack(fluid, 1000);
            assertEquals(0, source.extractFluid(request, 999, false));
            assertEquals(1000, source.extractFluid(request, 1000, true));
            assertSame(filled, slots.getStackInSlot(0).getItem());
            assertEquals(1000, source.extractFluid(request, 1000, false));
            assertSame(Items.BUCKET, slots.getStackInSlot(0).getItem());
            assertEquals(1000, source.insertFluid(request, true));
            assertSame(Items.BUCKET, slots.getStackInSlot(0).getItem());
            assertEquals(1000, source.insertFluid(request, false));
            assertSame(filled, slots.getStackInSlot(0).getItem());
        }
        slots.setStackInSlot(0, new ItemStack(Items.BUCKET, 3));
        assertEquals(0, source.insertFluid(new FluidStack(WATER, 3000), false));
        assertEquals(3, slots.getStackInSlot(0).getCount());
        slots.setSize(3);
        slots.setStackInSlot(0, new ItemStack(Items.BUCKET, 3));
        assertEquals(3000, source.insertFluid(new FluidStack(WATER, 3000), true));
        assertEquals(3000, source.insertFluid(new FluidStack(WATER, 3000), false));
        for (int i = 0; i < 3; i++) {
            assertSame(Items.WATER_BUCKET, slots.getStackInSlot(i).getItem());
        }
    }

    @Test
    public void forgeTankCommitsOnlyNewContainerAndHandlesPartialDrain() {
        ItemStackHandler slots = new ItemStackHandler(1);
        slots.setStackInSlot(0, new ItemStack(Items.GLASS_BOTTLE));
        FluidContainerSource source = new FluidContainerSource(slots, stack -> new FluidHandlerItemStack(stack, 1500));
        FluidStack water = new FluidStack(WATER, 2000);
        assertEquals(1500, source.insertFluid(water, true));
        assertFalse(slots.getStackInSlot(0).hasTagCompound());
        assertEquals(1500, source.insertFluid(water, false));
        assertEquals(0, source.extractFluid(new FluidStack(LAVA, 1), 500, false));
        assertEquals(700, source.extractFluid(water, 700, false));
        assertEquals(800, source.extractFluid(water, 1000, true));
        assertEquals(800, source.extractFluid(water, 1000, false));
        assertEquals(0, source.extractFluid(water, 1000, false));
    }

    @Test
    public void partialFluidRecoveryIsReversedBeforeRestoringTheWorld() {
        ItemStackHandler slots = new ItemStackHandler(1);
        slots.setStackInSlot(0, new ItemStack(Items.GLASS_BOTTLE));
        FluidContainerSource tank = new FluidContainerSource(slots, stack -> new FluidHandlerItemStack(stack, 375));
        MaterialSource disconnected = new MaterialSource() {
            @Override
            public int priority() {
                return 0;
            }

            @Override
            public int insertFluid(FluidStack stack, boolean simulate) {
                return simulate ? stack.amount : 0;
            }
        };
        CompositeMaterialSource sources = new CompositeMaterialSource(disconnected, tank);
        FluidStack water = new FluidStack(WATER, 1000);
        boolean[] removed = {false};
        int shortfall = sources.recoverExact(ItemStack.EMPTY, water, 1000, () -> removed[0] = true, () -> {
            assertTrue(removed[0]);
            assertEquals(0, tank.extractFluid(water, 1000, true));
            removed[0] = false;
            return true;
        });
        assertFalse(removed[0]);
        assertEquals(625, shortfall);
    }

    @Test
    public void staleSimulationAndRefusedEditsRollBackAcrossSources() {
        ItemStackHandler slots = new ItemStackHandler(1);
        ItemStack stone = new ItemStack(Blocks.STONE, 2);
        slots.setStackInSlot(0, stone.copy());
        MaterialSource stale = new MaterialSource() {
            @Override
            public int priority() {
                return 0;
            }

            @Override
            public int extractItem(ItemStack stack, int n, boolean simulate) {
                return simulate ? n : 0;
            }
        };
        CompositeMaterialSource sources = new CompositeMaterialSource(stale, new PlayerInventorySource(slots));
        assertEquals(1, sources.supplyExact(stone, null, 3, () -> {
            throw new AssertionError();
        }));
        assertEquals(2, slots.getStackInSlot(0).getCount());
        assertEquals(-1, sources.supplyExact(stone, null, 2, () -> false));
        assertEquals(2, slots.getStackInSlot(0).getCount());
        assertEquals(-1, sources.recoverExact(stone, null, 1, () -> false, () -> {
            throw new AssertionError();
        }));
        assertEquals(2, slots.getStackInSlot(0).getCount());
    }
}
