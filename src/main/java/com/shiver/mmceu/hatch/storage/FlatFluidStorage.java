package com.shiver.mmceu.hatch.storage;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.TransactionLog;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.FluidTankProperties;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;

public final class FlatFluidStorage implements IFluidHandler, ResourceHandler, ChangeSource {
    @FunctionalInterface
    public interface TankGuard {
        boolean test(int slot, Fluid resource, @Nullable TransactionLog tx);
    }

    private Runnable listener;
    private FluidStack[] tanks;
    private final int[] capacities;
    private final boolean oneFluidOneSlot;
    private long revision;
    private BooleanSupplier fillGuard;
    private TransactionLog transaction;
    private TankGuard tankGuard;
    private Object exclusiveLock;

    public FlatFluidStorage(int count, int capacity) {
        this(count, capacity, false);
    }

    public FlatFluidStorage(int count, int capacity, boolean oneFluidOneSlot) {
        if (count < 0 || capacity <= 0) {
            throw new IllegalArgumentException("Invalid fluid storage size");
        }
        tanks = new FluidStack[count];
        capacities = new int[count];
        Arrays.fill(capacities, capacity);
        this.oneFluidOneSlot = oneFluidOneSlot;
    }

    public FlatFluidStorage(int[] capacities, boolean oneFluidOneSlot) {
        this.capacities = capacities.clone();
        for (int capacity : capacities) {
            if (capacity <= 0) {
                throw new IllegalArgumentException("Invalid tank capacity");
            }
        }
        this.oneFluidOneSlot = oneFluidOneSlot;
        tanks = new FluidStack[capacities.length];
    }

    private FlatFluidStorage(FlatFluidStorage source) {
        tanks = source.tanks.clone();
        for (int i = 0; i < tanks.length; i++) {
            if (tanks[i] != null) {
                tanks[i] = tanks[i].copy();
            }
        }
        capacities = source.capacities;
        oneFluidOneSlot = source.oneFluidOneSlot;
        tankGuard = source.tankGuard;
        fillGuard = source.fillGuard;
        exclusiveLock = source.exclusiveLock;
    }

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

    public void setTankGuard(TankGuard guard) {
        tankGuard = guard;
    }

    public void setFillGuard(@Nullable BooleanSupplier guard) {
        fillGuard = guard;
    }

    public boolean canAcceptMutuallyExclusive() {
        return fillGuard == null || fillGuard.getAsBoolean();
    }

    public void setExclusiveLock(@Nullable Object lock) {
        exclusiveLock = lock;
    }

    @Nullable
    public Object exclusiveLock() {
        return exclusiveLock;
    }

    public boolean isEmpty() {
        for (FluidStack stack : tanks) {
            if (stack != null && stack.amount > 0) {
                return false;
            }
        }
        return true;
    }

    public int fillTank(int slot, FluidStack stack, boolean execute) {
        if (stack == null
                || stack.amount <= 0
                || !canAcceptMutuallyExclusive()
                || (tankGuard != null && !tankGuard.test(slot, stack.getFluid(), transaction))) {
            return 0;
        }
        FluidStack current = tanks[slot];
        if (current != null && !current.isFluidEqual(stack)) {
            return 0;
        }
        if (oneFluidOneSlot && current == null) {
            for (FluidStack other : tanks) {
                if (other != null && other.getFluid() == stack.getFluid()) {
                    return 0;
                }
            }
        }
        int old = current == null ? 0 : current.amount;
        int moved = Math.min(capacities[slot] - old, stack.amount);
        if (execute && moved > 0) {
            tanks[slot] = new FluidStack(stack, old + moved);
            changed();
        }
        return moved;
    }

    public FlatFluidStorage fork() {
        return fork(null);
    }

    public FlatFluidStorage fork(@Nullable TransactionLog tx) {
        FlatFluidStorage copy = new FlatFluidStorage(this);
        copy.transaction = tx;
        return copy;
    }

    public void restoreContents(FluidStack[] contents) {
        if (contents.length != tanks.length) {
            throw new IllegalArgumentException("Tank count mismatch");
        }
        FlatFluidStorage copy = fork();
        Set<Fluid> unique = oneFluidOneSlot ? new HashSet<>() : null;
        for (int i = 0; i < tanks.length; i++) {
            FluidStack stack = contents[i];
            if (stack != null
                    && (stack.amount <= 0
                            || stack.amount > capacities[i]
                            || (unique != null && !unique.add(stack.getFluid())))) {
                throw new IllegalArgumentException("Invalid fluid contents in tank " + i);
            }
            copy.tanks[i] = stack == null ? null : stack.copy();
        }
        swapContents(copy);
    }

    public void swapContents(FlatFluidStorage working) {
        if (capacities != working.capacities) {
            throw new IllegalArgumentException("Unrelated tank layouts");
        }
        if (fillGuard != null && !working.isEmpty() && !fillGuard.getAsBoolean()) {
            throw new IllegalStateException("Fluid storage blocked by exclusive storage");
        }
        for (int i = 0; i < tanks.length; i++) {
            FluidStack current = tanks[i], next = working.tanks[i];
            if (current == next || (current != null && current.isFluidStackIdentical(next))) {
                continue;
            }
            FluidStack[] original = tanks;
            tanks = working.tanks;
            working.tanks = original;
            changed();
            working.changed();
            return;
        }
    }

    @Override
    public long getRevision() {
        return revision;
    }

    public boolean hasFillGuard() {
        return fillGuard != null;
    }

    public int getTankCount() {
        return tanks.length;
    }

    public int getTankCapacity(int tank) {
        return capacities[tank];
    }

    public boolean isOneFluidOneSlot() {
        return oneFluidOneSlot;
    }

    @Nullable
    public FluidStack getTankDirect(int tank) {
        return tanks[tank];
    }

    public boolean consumeExact(int tank, FluidStack template, int amount, boolean simulate) {
        FluidStack stored = tanks[tank];
        if (amount <= 0 || stored == null || stored.amount < amount || !stored.isFluidEqual(template)) {
            return false;
        }
        if (!simulate) {
            if (stored.amount == amount) {
                tanks[tank] = null;
            } else {
                stored.amount -= amount;
            }
            changed();
        }
        return true;
    }

    @Override
    public IFluidTankProperties[] getTankProperties() {
        boolean canFill = fillGuard == null || fillGuard.getAsBoolean();
        IFluidTankProperties[] properties = new IFluidTankProperties[tanks.length];
        for (int i = 0; i < tanks.length; i++) {
            properties[i] = new FluidTankProperties(tanks[i], capacities[i], canFill, true);
        }
        return properties;
    }

    @Override
    public int fill(FluidStack resource, boolean doFill) {
        if (resource == null || resource.amount <= 0 || (fillGuard != null && !fillGuard.getAsBoolean())) {
            return 0;
        }
        int remaining = resource.amount;
        for (int i = 0; i < tanks.length && remaining > 0; i++) {
            FluidStack old = tanks[i];
            if (old == null || old.getFluid() != resource.getFluid()) {
                continue;
            }
            if (old.isFluidEqual(resource)) {
                int added = Math.min(remaining, capacities[i] - old.amount);
                if (doFill && added > 0) {
                    tanks[i] = new FluidStack(old, old.amount + added);
                }
                remaining -= added;
            }
            if (oneFluidOneSlot) {
                return finish(resource.amount - remaining, doFill);
            }
        }
        for (int i = 0; i < tanks.length && remaining > 0; i++) {
            if (tanks[i] != null || tankGuard != null && !tankGuard.test(i, resource.getFluid(), transaction)) {
                continue;
            }
            int added = Math.min(capacities[i], remaining);
            if (doFill) {
                tanks[i] = new FluidStack(resource, added);
            }
            remaining -= added;
            if (oneFluidOneSlot) {
                break;
            }
        }
        return finish(resource.amount - remaining, doFill);
    }

    private int finish(int amount, boolean execute) {
        if (execute && amount > 0) {
            changed();
        }
        return amount;
    }

    @Override
    @Nullable
    public FluidStack drain(FluidStack resource, boolean doDrain) {
        if (resource == null || resource.amount <= 0) {
            return null;
        }
        return drainMatching(resource, resource.amount, doDrain);
    }

    @Override
    @Nullable
    public FluidStack drain(int maxDrain, boolean doDrain) {
        if (maxDrain > 0) {
            for (FluidStack stack : tanks) {
                if (stack != null) {
                    return drainMatching(stack, maxDrain, doDrain);
                }
            }
        }
        return null;
    }

    private FluidStack drainMatching(FluidStack type, int max, boolean execute) {
        int remaining = max;
        for (int i = 0; i < tanks.length && remaining > 0; i++) {
            FluidStack old = tanks[i];
            if (old == null || !old.isFluidEqual(type)) {
                continue;
            }
            int taken = Math.min(remaining, old.amount);
            if (execute) {
                tanks[i] = taken == old.amount ? null : new FluidStack(old, old.amount - taken);
            }
            remaining -= taken;
        }
        int taken = finish(max - remaining, execute);
        return taken == 0 ? null : new FluidStack(type, taken);
    }
}
