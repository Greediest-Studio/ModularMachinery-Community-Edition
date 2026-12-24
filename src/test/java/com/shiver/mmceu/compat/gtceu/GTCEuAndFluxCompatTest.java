package com.shiver.mmceu.compat.gtceu;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.compat.fluxnetworks.FluxEnergyBridge;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.EnumFacing;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class GTCEuAndFluxCompatTest {
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }
    private final TileHatchStatic tile = new TileHatchStatic(HatchSpec.builder("bridge")
            .role(HatchRole.HYBRID).resource(BuiltinResources.ENERGY)
            .behavior(StorageBehaviors.energy(9000000000L, 6000000000L, 6000000000L)).build());
    private final LongEnergyStorage storage = (LongEnergyStorage) tile.behavior(StorageBehavior.class).handler();
    private final List<Integer> masks = new ArrayList<>();
    private static final EnumFacing SIDE = EnumFacing.UP;

    @Test public void wholeEuPacketsRespectVoltageAmperageAndDirection() {
        GTCEuEnergyBridge gt = new GTCEuEnergyBridge(storage, 4, 32, 2, tile::ioRole);
        storage.setEnergyLong(3);
        tile.resetCoalescingWindow();
        tile.subscribe((rev, mask) -> masks.add(mask));
        assertEquals(0, gt.acceptEnergyFromNetwork(SIDE, 33, 1));
        assertEquals(0, gt.acceptEnergyFromNetwork(SIDE, Long.MAX_VALUE, 1));
        assertEquals(0, gt.acceptEnergyFromNetwork(SIDE, 0, 1));
        assertTrue(masks.isEmpty());
        assertEquals(2, gt.acceptEnergyFromNetwork(SIDE, 32, Long.MAX_VALUE));
        assertEquals(259, storage.getEnergyLong());
        assertEquals(64, gt.getEnergyStored());
        tile.resetCoalescingWindow();
        assertEquals(-64, gt.changeEnergy(Long.MIN_VALUE));
        assertEquals(3, storage.getEnergyLong());
        assertEquals(Arrays.asList(ResourceMask.ENERGY, ResourceMask.ENERGY), masks);
        tile.setIoRole(HatchRole.INPUT);
        assertEquals(64, gt.changeEnergy(Long.MAX_VALUE));
        assertEquals(0, gt.changeEnergy(-1));
        tile.setIoRole(HatchRole.OUTPUT);
        assertEquals(0, gt.acceptEnergyFromNetwork(SIDE, 32, 1));
        assertEquals(-2, gt.changeEnergy(-2));
        assertEquals(251, storage.getEnergyLong());
    }

    @Test public void ratedThroughputSetsTheTierEvenWhenTheHatchIsHalfFull() {
        LongEnergyStorage energy = new LongEnergyStorage(512, 512, 512, 256);
        GTCEuEnergyBridge gt = GTCEuEnergyBridge.forStorage(energy, 4, tile::ioRole);
        assertEquals(128, gt.getInputVoltage());
        assertEquals(128, gt.getOutputVoltage());
        assertEquals(0, gt.acceptEnergyFromNetwork(SIDE, 128, 1));
        energy.setEnergyLong(0);
        assertEquals(1, gt.acceptEnergyFromNetwork(SIDE, 128, 1));
        assertEquals(512, energy.getEnergyLong());
    }

    @Test public void partiallyFilledBufferCannotAcceptFractionalAmps() {
        LongEnergyStorage small = new LongEnergyStorage(1000, 500, 500, 810);
        GTCEuEnergyBridge gt = new GTCEuEnergyBridge(small, 5, 32, 2, tile::ioRole);
        assertEquals(1, gt.acceptEnergyFromNetwork(SIDE, 32, 2));
        assertEquals(0, gt.acceptEnergyFromNetwork(SIDE, 32, 1));
        assertEquals(970, small.getEnergyLong());
        assertEquals(6, gt.changeEnergy(100));
        assertEquals(200, gt.getEnergyStored());
    }

    @Test public void fluxSimulatesAndTransfersLongWithoutTruncatingOrSpuriousWakeups() {
        FluxEnergyBridge flux = new FluxEnergyBridge();
        tile.subscribe((rev, mask) -> masks.add(mask));
        long n = 5000000000L;
        assertTrue(flux.hasCapability(tile, SIDE));
        assertEquals(n, flux.addEnergy(n, tile, SIDE, true));
        assertEquals(0, storage.getEnergyLong());
        assertTrue(masks.isEmpty());
        assertEquals(n, flux.addEnergy(n, tile, SIDE, false));
        assertEquals(n, storage.getEnergyLong());
        tile.resetCoalescingWindow();
        assertEquals(n, flux.removeEnergy(Long.MAX_VALUE, tile, SIDE));
        assertEquals(0, storage.getEnergyLong());
        assertEquals(Arrays.asList(ResourceMask.ENERGY, ResourceMask.ENERGY), masks);
        tile.setIoRole(HatchRole.OUTPUT);
        assertFalse(flux.canAddEnergy(tile, SIDE));
        assertEquals(0, flux.addEnergy(n, tile, SIDE, false));
        tile.setIoRole(HatchRole.INPUT);
        assertFalse(flux.canRemoveEnergy(tile, SIDE));
    }
}
