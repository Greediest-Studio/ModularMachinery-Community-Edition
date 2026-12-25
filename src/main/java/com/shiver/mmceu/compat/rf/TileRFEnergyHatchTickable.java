package com.shiver.mmceu.compat.rf;

import cofh.redstoneflux.api.IEnergyProvider;
import cofh.redstoneflux.api.IEnergyReceiver;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.TileHatchTickable;
import net.minecraft.util.EnumFacing;

import javax.annotation.Nullable;

/** Tickable energy output hatch tile exposing RedstoneFlux {@link IEnergyReceiver} / {@link IEnergyProvider}. */
public final class TileRFEnergyHatchTickable extends TileHatchTickable implements IEnergyReceiver, IEnergyProvider {
    private RFEnergyBridge bridge;

    public TileRFEnergyHatchTickable() {}
    public TileRFEnergyHatchTickable(HatchSpec spec) { super(spec); }

    @Nullable
    private RFEnergyBridge bridge() {
        if (bridge == null) bridge = RFEnergyBridge.forHatch(this);
        return bridge;
    }

    @Override
    public boolean canConnectEnergy(@Nullable EnumFacing from) {
        RFEnergyBridge b = bridge();
        return b != null && b.canConnectEnergy(from);
    }

    @Override
    public int receiveEnergy(@Nullable EnumFacing from, int maxReceive, boolean simulate) {
        RFEnergyBridge b = bridge();
        return b == null ? 0 : b.receiveEnergy(from, maxReceive, simulate);
    }

    @Override
    public int extractEnergy(@Nullable EnumFacing from, int maxExtract, boolean simulate) {
        RFEnergyBridge b = bridge();
        return b == null ? 0 : b.extractEnergy(from, maxExtract, simulate);
    }

    @Override
    public int getEnergyStored(@Nullable EnumFacing from) {
        RFEnergyBridge b = bridge();
        return b == null ? 0 : b.getEnergyStored(from);
    }

    @Override
    public int getMaxEnergyStored(@Nullable EnumFacing from) {
        RFEnergyBridge b = bridge();
        return b == null ? 0 : b.getMaxEnergyStored(from);
    }
}
