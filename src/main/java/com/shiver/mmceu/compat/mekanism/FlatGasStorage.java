package com.shiver.mmceu.compat.mekanism;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.TransactionLog;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasStack;
import mekanism.api.gas.GasTankInfo;
import mekanism.api.gas.IGasHandler;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.EnumFacing;

public final class FlatGasStorage implements ResourceHandler, ResourceHandler.Gauge, ChangeSource, IGasHandler {
    @FunctionalInterface
    public interface TankGuard {
        boolean test(int slot, Gas resource, @Nullable TransactionLog tx);
    }

    private GasStack[] tanks;
    private final int capacity;
    private final boolean oneGasOneSlot;
    private long revision;
    private Runnable listener;
    private BooleanSupplier fillGuard;
    private TransactionLog transaction;
    private TankGuard tankGuard;
    private Object exclusiveLock;

    public FlatGasStorage(int count, int capacity) {
        this(count, capacity, false);
    }

    public FlatGasStorage(int count, int capacity, boolean oneGasOneSlot) {
        if (count <= 0 || capacity <= 0) {
            throw new IllegalArgumentException("Invalid gas dimensions");
        }
        tanks = new GasStack[count];
        this.capacity = capacity;
        this.oneGasOneSlot = oneGasOneSlot;
    }

    public void setTankGuard(TankGuard guard) {
        tankGuard = guard;
    }

    public void setFillGuard(@Nullable BooleanSupplier guard) {
        fillGuard = guard;
    }

    public void setExclusiveLock(@Nullable Object lock) {
        exclusiveLock = lock;
    }

    @Nullable
    public Object exclusiveLock() {
        return exclusiveLock;
    }

    public int fillTank(int slot, Gas gas, int requested) {
        if (requested <= 0 || (tankGuard != null && !tankGuard.test(slot, gas, transaction))) {
            return 0;
        }
        GasStack stack = tanks[slot];
        if ((stack != null && stack.getGas() != gas) || (stack == null && oneGasOneSlot && stored(gas) > 0)) {
            return 0;
        }
        int old = stack == null ? 0 : stack.amount;
        int moved = Math.min(capacity - old, requested);
        if (moved > 0) {
            tanks[slot] = new GasStack(gas, old + moved);
            changed();
        }
        return moved;
    }

    @Override
    public long getRevision() {
        return revision;
    }

    @Override
    public void setChangeListener(@Nullable Runnable callback) {
        listener = callback;
    }

    private void changed() {
        revision++;
        if (listener != null) {
            listener.run();
        }
    }

    @Override
    public long amount() {
        long total = 0;
        for (GasStack stack : tanks) {
            if (stack != null) {
                total += stack.amount;
            }
        }
        return total;
    }

    @Override
    public long capacity() {
        return (long) tanks.length * capacity;
    }

    @Override
    public String unit() {
        return tanks.length == 1 && tanks[0] != null ? tanks[0].getGas().getName() : "gas";
    }

    public int getTankCount() {
        return tanks.length;
    }

    public int getCapacity() {
        return capacity;
    }

    @Nullable
    public GasStack getTank(int slot) {
        return tanks[slot] == null ? null : tanks[slot].copy();
    }

    Gas gasAt(int slot) {
        return tanks[slot] == null ? null : tanks[slot].getGas();
    }

    int amountAt(int slot) {
        return tanks[slot] == null ? 0 : tanks[slot].amount;
    }

    boolean isOneGasOneSlot() {
        return oneGasOneSlot;
    }

    public long stored(Gas gas) {
        long amount = 0;
        for (GasStack stack : tanks) {
            if (stack != null && stack.getGas() == gas) {
                amount += stack.amount;
            }
        }
        return amount;
    }

    void accumulate(GasLedger ledger) {
        for (GasStack stack : tanks) {
            if (stack != null) {
                ledger.add(stack.getGas(), stack.amount);
            }
        }
    }

    public long fill(Gas gas, long amount, boolean execute) {
        return transfer(gas, amount, true, execute);
    }

    public long drain(Gas gas, long amount, boolean execute) {
        return transfer(gas, amount, false, execute);
    }

    private long transfer(Gas gas, long amount, boolean fill, boolean execute) {
        Objects.requireNonNull(gas);
        if (amount <= 0 || (fill && fillGuard != null && !fillGuard.getAsBoolean())) {
            return 0;
        }
        long left = amount;
        search:
        for (int pass = 0; pass < (fill ? 2 : 1); pass++) {
            for (int i = 0; i < tanks.length; i++) {
                GasStack stack = tanks[i];
                if (pass == 0 ? stack == null || stack.getGas() != gas : stack != null) {
                    continue;
                }
                if (fill && tankGuard != null && !tankGuard.test(i, gas, transaction)) continue;
                int old = stack == null ? 0 : stack.amount;
                int moved = (int) Math.min(left, fill ? capacity - old : old);
                if (execute && moved > 0) {
                    int next = fill ? old + moved : old - moved;
                    tanks[i] = next == 0 ? null : new GasStack(gas, next);
                }
                left -= moved;
                if (left == 0 || oneGasOneSlot) {
                    break search;
                }
            }
        }
        if (execute && left != amount) {
            changed();
        }
        return amount - left;
    }

    public FlatGasStorage fork() {
        return fork(null);
    }

    FlatGasStorage fork(TransactionLog tx) {
        FlatGasStorage copy = new FlatGasStorage(tanks.length, capacity, oneGasOneSlot);
        System.arraycopy(tanks, 0, copy.tanks, 0, tanks.length);
        copy.tankGuard = tankGuard;
        copy.transaction = tx;
        copy.fillGuard = fillGuard;
        copy.exclusiveLock = exclusiveLock;
        return copy;
    }

    public void swapContents(FlatGasStorage other) {
        if (fillGuard != null && other.amount() > 0 && !fillGuard.getAsBoolean()) {
            throw new IllegalStateException("Gas storage blocked by exclusive storage");
        }
        for (int i = 0; i < tanks.length; i++) {
            GasStack a = tanks[i], b = other.tanks[i];
            if (a == b || (a != null && b != null && a.getGas() == b.getGas() && a.amount == b.amount)) {
                continue;
            }
            GasStack[] old = tanks;
            tanks = other.tanks;
            other.tanks = old;
            changed();
            return;
        }
    }

    public void writeToNbt(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < tanks.length; i++) {
            if (tanks[i] == null) {
                continue;
            }
            NBTTagCompound entry = new NBTTagCompound();
            tanks[i].write(entry);
            entry.setInteger("Tank", i);
            list.appendTag(entry);
        }
        tag.setTag("Gases", list);
    }

    public void readFromNbt(NBTTagCompound tag) {
        FlatGasStorage restored = new FlatGasStorage(tanks.length, capacity, oneGasOneSlot);
        if (fillGuard != null && !fillGuard.getAsBoolean()) {
            swapContents(restored);
            return;
        }
        NBTTagList list = tag.getTagList("Gases", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int slot = entry.getInteger("Tank");
            if (!entry.hasKey("Tank", 99) || slot < 0 || slot >= tanks.length || restored.tanks[slot] != null) {
                MMCEUMod.LOG.warn("Skipping invalid or duplicate gas tank {}", slot);
                continue;
            }
            GasStack stack = GasStack.readFromNBT(entry);
            if (stack == null
                    || stack.getGas() == null
                    || stack.amount <= 0
                    || (tankGuard != null && !tankGuard.test(slot, stack.getGas(), transaction))
                    || (oneGasOneSlot && restored.stored(stack.getGas()) > 0)) {
                MMCEUMod.LOG.warn("Skipping invalid or duplicate gas in tank {}", slot);
                continue;
            }
            if (stack.amount > capacity) {
                MMCEUMod.LOG.warn("Clamping gas tank {} from {} to {}", slot, stack.amount, capacity);
                stack.amount = capacity;
            }
            restored.tanks[slot] = stack;
        }
        swapContents(restored);
    }

    @Override
    public int receiveGas(EnumFacing side, GasStack stack, boolean execute) {
        return stack == null ? 0 : (int) fill(stack.getGas(), stack.amount, execute);
    }

    @Override
    @Nullable
    public GasStack drawGas(EnumFacing side, int amount, boolean execute) {
        if (amount <= 0) {
            return null;
        }
        for (GasStack stack : tanks) {
            if (stack == null) {
                continue;
            }
            Gas gas = stack.getGas();
            return new GasStack(gas, (int) drain(gas, amount, execute));
        }
        return null;
    }

    @Override
    public boolean canReceiveGas(EnumFacing side, Gas gas) {
        if (fillGuard != null && !fillGuard.getAsBoolean()) {
            return false;
        }
        if (gas != null) {
            return fill(gas, 1, false) > 0;
        }
        for (GasStack stack : tanks) {
            if (stack == null || stack.amount < capacity) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean canDrawGas(EnumFacing side, Gas gas) {
        for (GasStack stack : tanks) {
            if (stack != null && (gas == null || stack.getGas() == gas)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public GasTankInfo[] getTankInfo() {
        GasTankInfo[] info = new GasTankInfo[tanks.length];
        for (int i = 0; i < info.length; i++) {
            GasStack stack = tanks[i];
            info[i] = new GasTankInfo() {
                @Override
                public GasStack getGas() {
                    return stack == null ? null : stack.copy();
                }

                @Override
                public int getStored() {
                    return stack == null ? 0 : stack.amount;
                }

                @Override
                public int getMaxGas() {
                    return capacity;
                }
            };
        }
        return info;
    }
}
