package com.shiver.mmceu.compat.ae2.wireless;

import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.assembly.source.CompositeMaterialSource;
import com.shiver.mmceu.assembly.source.PlayerInventorySource;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.ItemStackHandler;
import org.junit.BeforeClass;
import org.junit.Test;

public class AE2WirelessMaterialSourceTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private static final class Network implements AE2WirelessEndpoint, AE2WirelessEndpoint.Link {
        boolean bound, powered, local, remote, insert;
        int calls, items = 8, fluid = 2000;

        @Override
        public Link connect(boolean insert) {
            this.insert = insert;
            return this;
        }

        @Override
        public boolean bound() {
            return bound;
        }

        @Override
        public boolean powered() {
            return powered;
        }

        @Override
        public boolean inRange() {
            return local;
        }

        @Override
        public boolean crossDimensional() {
            return remote;
        }

        @Override
        public int item(ItemStack template, int count, boolean simulate) {
            calls++;
            int n = Math.min(count, insert ? 10 - items : items);
            if (!simulate) {
                items += insert ? n : -n;
            }
            return n;
        }

        @Override
        public int fluid(FluidStack template, int amount, boolean simulate) {
            calls++;
            int n = Math.min(amount, insert ? 4000 - fluid : fluid);
            if (!simulate) {
                fluid += insert ? n : -n;
            }
            return n;
        }
    }

    @Test
    public void everyOperationRechecksBindingPowerAndReachability() {
        Network network = new Network();
        AE2WirelessMaterialSource source = new AE2WirelessMaterialSource(network);
        ItemStack stone = new ItemStack(Blocks.STONE, 3);
        FluidStack water = new FluidStack(WATER, 1000);
        network.powered = network.local = true;
        assertEquals(0, source.extractItem(stone, 2, false));
        network.bound = true;
        network.powered = false;
        assertEquals(0, source.insertFluid(water, false));
        network.powered = true;
        network.local = false;
        assertEquals(3, source.insertItem(stone, false));
        assertEquals(0, source.extractFluid(water, 1000, false));
        assertEquals(0, network.calls);
        network.local = true;
        assertEquals(3, source.extractItem(stone, 3, true));
        assertEquals(8, network.items);
        assertEquals(3, source.extractItem(stone, 3, false));
        network.local = false;
        network.remote = true;
        assertEquals(1000, source.extractFluid(water, 1000, false));
        assertEquals(1000, network.fluid);
        assertEquals(1000, source.insertFluid(water, false));
        assertEquals(2000, network.fluid);
        assertEquals(0, source.insertItem(stone, false));
        assertEquals(8, network.items);
    }

    @Test
    public void returnToMeFirstThenUseInventoryForOverflowOrDisconnect() {
        Network network = new Network();
        network.bound = network.powered = network.local = true;
        ItemStackHandler inventory = new ItemStackHandler(1);
        CompositeMaterialSource source = new CompositeMaterialSource(
                new PlayerInventorySource(inventory), new AE2WirelessMaterialSource(network));
        ItemStack stone = new ItemStack(Blocks.STONE, 5);
        assertEquals(0, source.insertItem(stone, false));
        assertEquals(10, network.items);
        assertEquals(3, inventory.getStackInSlot(0).getCount());
        network.powered = false;
        assertEquals(0, source.insertItem(stone, false));
        assertEquals(8, inventory.getStackInSlot(0).getCount());
        assertEquals(1, network.calls);
    }
}
