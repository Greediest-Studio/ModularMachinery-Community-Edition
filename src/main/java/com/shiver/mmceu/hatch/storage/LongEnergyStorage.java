package com.shiver.mmceu.hatch.storage;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.resource.ResourceHandler;
import net.minecraftforge.energy.IEnergyStorage;

public final class LongEnergyStorage implements ResourceHandler, IEnergyStorage, ChangeSource {
    private Runnable listener;

    @Override
    public void setChangeListener(Runnable callback) {
        listener = callback;
    }

    private void changed() {
        revision++;
        if (listener != null) {
            listener.run();
        }
    }

    private final long maxReceive, maxExtract;
    private long capacity;

    /** Reconfigure a live buffer without invalidating recipe bindings. */
    public void resize(long value) {
        if (value < 0) throw new IllegalArgumentException("Negative capacity");
        if (capacity == value) return;
        capacity = value;
        energy = Math.min(energy, value);
        changed();
    }

    private long energy, revision;
    private long pushRemaining = -1;

    public void beginPush() {
        pushRemaining = maxExtract;
    }

    public void endPush() {
        pushRemaining = -1;
    }

    public LongEnergyStorage(long capacity) {
        this(capacity, capacity, capacity);
    }

    public LongEnergyStorage(long capacity, long maxReceive, long maxExtract) {
        this(capacity, maxReceive, maxExtract, 0);
    }

    public LongEnergyStorage(long capacity, long maxReceive, long maxExtract, long energy) {
        if (capacity < 0 || maxReceive < 0 || maxExtract < 0 || energy < 0 || energy > capacity) {
            throw new IllegalArgumentException("Invalid energy storage bounds");
        }
        this.capacity = capacity;
        this.maxReceive = maxReceive;
        this.maxExtract = maxExtract;
        this.energy = energy;
    }

    @Override
    public long getRevision() {
        return revision;
    }

    public long getEnergyLong() {
        return energy;
    }

    public long maxReceiveLong() {
        return maxReceive;
    }

    public long maxExtractLong() {
        return pushRemaining < 0 ? maxExtract : pushRemaining;
    }

    public long getCapacityLong() {
        return capacity;
    }

    public long receiveEnergyLong(long requested, boolean simulate) {
        if (requested <= 0) {
            return 0;
        }
        long accepted = Math.min(Math.min(requested, maxReceive), capacity - energy);
        if (!simulate) {
            setEnergyLong(energy + accepted);
        }
        return accepted;
    }

    public long extractEnergyLong(long requested, boolean simulate) {
        if (requested <= 0) {
            return 0;
        }
        long extracted = Math.min(Math.min(requested, maxExtractLong()), energy);
        if (!simulate) {
            if (pushRemaining >= 0) {
                pushRemaining -= extracted;
            }
            setEnergyLong(energy - extracted);
        }
        return extracted;
    }

    public void setEnergyLong(long value) {
        if (value < 0 || value > capacity) {
            throw new IllegalArgumentException("Energy outside capacity");
        }
        if (value != energy) {
            energy = value;
            changed();
        }
    }

    @Override
    public boolean canReceive() {
        return maxReceive > 0;
    }

    @Override
    public boolean canExtract() {
        return maxExtract > 0;
    }

    @Override
    public int getEnergyStored() {
        return (int) Math.min(energy, Integer.MAX_VALUE);
    }

    @Override
    public int getMaxEnergyStored() {
        return (int) Math.min(capacity, Integer.MAX_VALUE);
    }

    @Override
    public int receiveEnergy(int max, boolean simulate) {
        return (int) receiveEnergyLong(max, simulate);
    }

    @Override
    public int extractEnergy(int max, boolean simulate) {
        return (int) extractEnergyLong(max, simulate);
    }
}
