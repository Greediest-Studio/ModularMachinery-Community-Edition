package com.shiver.mmceu.compat.gtceu;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import gregtech.api.capability.IEnergyContainer;
import net.minecraft.util.EnumFacing;
import java.util.function.Supplier;

/** Network transfers accept whole packets. Direct transfers accept whole EU and retain fractional FE. */
public final class GTCEuEnergyBridge implements IEnergyContainer {
    private final LongEnergyStorage storage;
    private final long ratio, voltage, amps;
    private final Supplier<HatchRole> role;

    public GTCEuEnergyBridge(LongEnergyStorage storage, long ratio, long voltage, long amps, Supplier<HatchRole> role) {
        if (ratio <= 0 || voltage <= 0 || amps <= 0 || voltage > Long.MAX_VALUE / ratio)
            throw new IllegalArgumentException("Invalid EU limits");
        this.storage = storage;
        this.ratio = ratio;
        this.voltage = voltage;
        this.amps = amps;
        this.role = role;
    }
    static GTCEuEnergyBridge forStorage(LongEnergyStorage storage, int ratio, Supplier<HatchRole> role) {
        long max = Math.min(storage.getCapacityLong(), Math.max(storage.maxReceiveLong(), storage.maxExtractLong())) / ratio;
        long voltage = 8;
        while (voltage <= max / 4 && voltage < 2147483648L) voltage *= 4;
        return new GTCEuEnergyBridge(storage, ratio, voltage, 1, role);
    }

    @Override public boolean inputsEnergy(EnumFacing side) {
        return storage.canReceive() && (role.get() == HatchRole.INPUT || role.get() == HatchRole.HYBRID);
    }
    @Override public boolean outputsEnergy(EnumFacing side) {
        return storage.canExtract() && (role.get() == HatchRole.OUTPUT || role.get() == HatchRole.HYBRID);
    }
    @Override public long acceptEnergyFromNetwork(EnumFacing side, long volts, long amperage) {
        if (!inputsEnergy(side) || volts <= 0 || volts > voltage || amperage <= 0) return 0;
        long packet = volts * ratio;
        long accepted = Math.min(Math.min(amps, amperage), storage.receiveEnergyLong(Long.MAX_VALUE, true) / packet);
        if (accepted > 0) storage.receiveEnergyLong(accepted * packet, false);
        return accepted;
    }
    @Override public long changeEnergy(long eu) {
        if (eu == 0 || (eu > 0 ? !inputsEnergy(null) : !outputsEnergy(null))) return 0;
        long available = eu > 0 ? storage.receiveEnergyLong(Long.MAX_VALUE, true)
                : storage.extractEnergyLong(Long.MAX_VALUE, true);
        long limit = amps > Long.MAX_VALUE / voltage ? Long.MAX_VALUE : amps * voltage;
        long n = Math.min(Math.min(limit, available / ratio), eu == Long.MIN_VALUE ? Long.MAX_VALUE : Math.abs(eu));
        if (eu > 0) return storage.receiveEnergyLong(n * ratio, false) / ratio;
        return -(storage.extractEnergyLong(n * ratio, false) / ratio);
    }
    @Override public long getEnergyStored() { return storage.getEnergyLong() / ratio; }
    @Override public long getEnergyCapacity() { return storage.getCapacityLong() / ratio; }
    @Override public long getEnergyCanBeInserted() { return inputsEnergy(null) ? storage.receiveEnergyLong(Long.MAX_VALUE, true) / ratio : 0; }
    @Override public long getInputVoltage() { return inputsEnergy(null) ? voltage : 0; }
    @Override public long getInputAmperage() { return inputsEnergy(null) ? amps : 0; }
    @Override public long getOutputVoltage() { return outputsEnergy(null) ? voltage : 0; }
    @Override public long getOutputAmperage() { return outputsEnergy(null) ? amps : 0; }
}
