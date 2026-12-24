package com.shiver.mmceu.hatch.storage;

import com.shiver.mmceu.hatch.resource.BuiltinResources;
import net.minecraftforge.energy.IEnergyStorage;
import org.junit.Test;

import static org.junit.Assert.*;

public class LongEnergyStorageTest {
    @Test
    public void longTransfersSaturateAtCapacityAndForgeClamps() {
        LongEnergyStorage storage = new LongEnergyStorage(Long.MAX_VALUE);
        IEnergyStorage forge = storage;
        assertEquals(Long.MAX_VALUE, storage.receiveEnergyLong(Long.MAX_VALUE, true));
        assertEquals(0, storage.getRevision());
        assertEquals(5_000_000_000L, storage.receiveEnergyLong(5_000_000_000L, false));
        assertEquals(Integer.MAX_VALUE, forge.getMaxEnergyStored());
        assertEquals(Integer.MAX_VALUE, forge.getEnergyStored());
        assertEquals(Long.MAX_VALUE - 5_000_000_000L, storage.receiveEnergyLong(Long.MAX_VALUE, false));
        assertEquals(0, forge.receiveEnergy(5, false));
        assertEquals(0, forge.extractEnergy(-1, false));
        assertEquals(2, storage.getRevision());
        assertEquals(Long.MAX_VALUE, storage.extractEnergyLong(Long.MAX_VALUE, false));
        assertEquals(0, forge.getEnergyStored());
        assertEquals(3, storage.getRevision());
    }

    @Test
    public void hybridReflectsNativeAndExtensionRevisions() {
        LongEnergyStorage energy = new LongEnergyStorage(1000, 100, 10);
        HybridMultiStorage hybrid = new HybridMultiStorage(null, null, energy);
        assertEquals(100, energy.receiveEnergy(200, false));
        assertEquals(10, energy.extractEnergy(200, false));
        assertEquals(2, hybrid.getRevision());
        LongEnergyStorage extra = new LongEnergyStorage(200);
        hybrid.register(BuiltinResources.ENERGY, extra);
        long revision = hybrid.getRevision();
        hybrid.get(BuiltinResources.ENERGY).receiveEnergy(50, false);
        assertEquals(revision + 1, hybrid.getRevision());
        assertThrows(IllegalStateException.class, () -> hybrid.register(BuiltinResources.ENERGY, energy));
    }
}
