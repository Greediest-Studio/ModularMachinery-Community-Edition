package com.shiver.mmceu.hatch.storage;

import static net.minecraftforge.fluids.FluidRegistry.*;
import static org.junit.Assert.*;

import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class FlatFluidStorageTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    @Test
    public void uniqueFluidCannotSpillOrBypassWithDifferentTag() {
        FlatFluidStorage tanks = new FlatFluidStorage(2, 100, true);
        assertEquals(100, tanks.fill(new FluidStack(WATER, 150), true));
        assertEquals(0, tanks.fill(new FluidStack(WATER, 1), true));
        assertEquals(0, tanks.fill(new FluidStack(WATER, 1, new NBTTagCompound()), true));
        assertNull(tanks.getTankDirect(1));
        assertEquals(1, tanks.getRevision());
        assertEquals(20, tanks.fill(new FluidStack(LAVA, 20), true));
        assertEquals(100, tanks.drain(new FluidStack(WATER, 120), true).amount);
        assertEquals(30, tanks.fill(new FluidStack(LAVA, 30), true));
        assertNull(tanks.getTankDirect(0));
        assertEquals(50, tanks.getTankDirect(1).amount);
        assertEquals(4, tanks.getRevision());
    }

    @Test
    public void multiTankSimulationAndReturnedStacksAreIndependent() {
        FlatFluidStorage tanks = new FlatFluidStorage(new int[] {100, 200, 300}, false);
        FluidStack water = new FluidStack(WATER, 280);
        assertEquals(280, tanks.fill(water, false));
        assertEquals(0, tanks.getRevision());
        assertEquals(280, tanks.fill(water, true));
        water.amount = 1;
        tanks.getTankProperties()[0].getContents().amount = 2;
        assertEquals(100, tanks.getTankDirect(0).amount);
        assertEquals(180, tanks.getTankDirect(1).amount);
        assertEquals(280, tanks.drain(400, false).amount);
        assertNull(tanks.drain(new FluidStack(LAVA, 5), true));
        assertEquals(1, tanks.getRevision());
        assertEquals(120, tanks.drain(120, true).amount);
        assertNull(tanks.getTankDirect(0));
        assertEquals(160, tanks.getTankDirect(1).amount);
        assertEquals(2, tanks.getRevision());
    }

    @Test
    public void transactionForksIsolateDebitsAndRetainOneFluidPerSlot() {
        FlatFluidStorage live = new FlatFluidStorage(2, 1000, true);
        live.fill(new FluidStack(WATER, 1000), true);
        FlatFluidStorage working = live.fork();
        assertEquals(100, working.drain(new FluidStack(WATER, 100), true).amount);
        FlatFluidStorage independent = working.fork();
        assertEquals(100, working.fill(new FluidStack(WATER, 200), true));
        assertNull(working.getTankDirect(1));
        assertEquals(900, independent.getTankDirect(0).amount);
        assertEquals(1000, live.getTankDirect(0).amount);
        assertEquals(100, independent.fill(new FluidStack(WATER, 101), false));
    }
}
