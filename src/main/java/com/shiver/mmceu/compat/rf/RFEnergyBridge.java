package com.shiver.mmceu.compat.rf;

import cofh.redstoneflux.api.IEnergyProvider;
import cofh.redstoneflux.api.IEnergyReceiver;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import net.minecraft.util.EnumFacing;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * RedstoneFlux API bridge adapting a 64-bit {@link LongEnergyStorage} to 32-bit
 * {@link IEnergyReceiver} / {@link IEnergyProvider} with safe clamping and live revision notifications.
 */
public final class RFEnergyBridge implements IEnergyReceiver, IEnergyProvider {
    private final LongEnergyStorage storage;
    private final Supplier<HatchRole> role;

    public RFEnergyBridge(LongEnergyStorage storage, Supplier<HatchRole> role) {
        this.storage = Objects.requireNonNull(storage);
        this.role = Objects.requireNonNull(role);
    }

    @Nullable
    public static RFEnergyBridge forHatch(TileHatch hatch) {
        if (hatch == null || hatch.isInvalid()) return null;
        LongEnergyStorage storage = hatch.findStorageHandler(LongEnergyStorage.class);
        return storage == null ? null : new RFEnergyBridge(storage, hatch::ioRole);
    }

    private boolean allowsInput() {
        HatchRole r = role.get();
        return storage.canReceive() && (r == HatchRole.INPUT || r == HatchRole.HYBRID);
    }

    private boolean allowsOutput() {
        HatchRole r = role.get();
        return storage.canExtract() && (r == HatchRole.OUTPUT || r == HatchRole.HYBRID);
    }

    @Override
    public boolean canConnectEnergy(@Nullable EnumFacing from) {
        HatchRole r = role.get();
        return r == HatchRole.INPUT || r == HatchRole.OUTPUT || r == HatchRole.HYBRID;
    }

    @Override
    public int receiveEnergy(@Nullable EnumFacing from, int maxReceive, boolean simulate) {
        if (maxReceive <= 0 || !allowsInput()) return 0;
        long accepted = storage.receiveEnergyLong(maxReceive, simulate);
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, accepted));
    }

    @Override
    public int extractEnergy(@Nullable EnumFacing from, int maxExtract, boolean simulate) {
        if (maxExtract <= 0 || !allowsOutput()) return 0;
        long extracted = storage.extractEnergyLong(maxExtract, simulate);
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, extracted));
    }

    @Override
    public int getEnergyStored(@Nullable EnumFacing from) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, storage.getEnergyLong()));
    }

    @Override
    public int getMaxEnergyStored(@Nullable EnumFacing from) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, storage.getCapacityLong()));
    }
}
