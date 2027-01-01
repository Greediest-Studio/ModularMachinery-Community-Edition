package com.shiver.mmceu.compat.fluxnetworks;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import sonar.fluxnetworks.api.energy.ITileEnergyHandler;

public final class FluxEnergyBridge implements ITileEnergyHandler {
    private static LongEnergyStorage storage(TileEntity tile, HatchRole direction) {
        if (!(tile instanceof TileHatch hatch)
                || tile.isInvalid()
                || !hatch.spec().externalEnergy()) {
            return null;
        }
        StorageBehavior<?> behavior = hatch.behavior(StorageBehavior.class);
        if (behavior == null || !(behavior.handler() instanceof LongEnergyStorage energy)) {
            return null;
        }
        return direction == null || hatch.ioRole() == direction || hatch.ioRole() == HatchRole.HYBRID ? energy : null;
    }

    @Override
    public boolean hasCapability(TileEntity tile, EnumFacing face) {
        return storage(tile, null) != null;
    }

    @Override
    public boolean canAddEnergy(TileEntity tile, EnumFacing face) {
        LongEnergyStorage h = storage(tile, HatchRole.INPUT);
        return h != null && h.canReceive();
    }

    @Override
    public boolean canRemoveEnergy(TileEntity tile, EnumFacing face) {
        LongEnergyStorage h = storage(tile, HatchRole.OUTPUT);
        return h != null && h.canExtract();
    }

    @Override
    public long addEnergy(long amount, TileEntity tile, EnumFacing side, boolean simulate) {
        LongEnergyStorage h = storage(tile, HatchRole.INPUT);
        return h == null ? 0 : h.receiveEnergyLong(amount, simulate);
    }

    @Override
    public long removeEnergy(long amount, TileEntity tile, EnumFacing side) {
        LongEnergyStorage h = storage(tile, HatchRole.OUTPUT);
        return h == null ? 0 : h.extractEnergyLong(amount, false);
    }
}
