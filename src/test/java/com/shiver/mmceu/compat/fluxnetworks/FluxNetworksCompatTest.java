package com.shiver.mmceu.compat.fluxnetworks;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.EnumFacing;
import org.junit.BeforeClass;
import org.junit.Test;

public class FluxNetworksCompatTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    private final TileHatchStatic tile = new TileHatchStatic(HatchSpec.builder("bridge")
            .role(HatchRole.HYBRID)
            .resource(BuiltinResources.ENERGY)
            .behavior(StorageBehaviors.energy(9000000000L, 6000000000L, 6000000000L))
            .build());
    private final LongEnergyStorage storage =
            (LongEnergyStorage) tile.behavior(StorageBehavior.class).handler();
    private final List<Integer> masks = new ArrayList<>();
    private static final EnumFacing SIDE = EnumFacing.UP;

    @Test
    public void fluxSimulatesAndTransfersLongWithoutTruncatingOrSpuriousWakeups() {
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
