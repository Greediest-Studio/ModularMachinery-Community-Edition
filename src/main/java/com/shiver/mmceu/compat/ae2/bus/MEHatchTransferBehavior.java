package com.shiver.mmceu.compat.ae2.bus;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior;
import com.shiver.mmceu.compat.ae2.pattern.PatternGasBuffer;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import javax.annotation.Nullable;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.ItemHandlerHelper;

public final class MEHatchTransferBehavior implements MEFlushable {
    private final boolean providerOnly;
    private HatchContext host;
    private MEGridNodeBehavior node;
    private FlatItemStorage items, itemFilters;
    private FlatFluidStorage fluids, fluidFilters;
    private long lastNetwork = -1, lastLocal = -1;
    private HatchRole lastRole;
    private int outputMaxStackSize = Integer.MAX_VALUE;
    private boolean configured, dirty = true, busy, idle;

    public MEHatchTransferBehavior() {
        this(false);
    }

    public MEHatchTransferBehavior(boolean providerOnly) {
        this.providerOnly = providerOnly;
    }

    @Override
    public MEHatchTransferBehavior newInstance() {
        return new MEHatchTransferBehavior(providerOnly);
    }

    @Override
    public boolean requiresTick() {
        return !providerOnly;
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
        node = ctx.behavior(MEGridNodeBehavior.class);
        if (providerOnly) {
            return;
        }
        Object storage = ctx.behavior(StorageBehavior.class).handler();
        if (storage instanceof FlatItemStorage) {
            items = (FlatItemStorage) storage;
            itemFilters = new FlatItemStorage(items.getSlots(), Integer.MAX_VALUE);
        } else {
            fluids = (FlatFluidStorage) storage;
            fluidFilters = new FlatFluidStorage(fluids.getTankCount(), Integer.MAX_VALUE);
        }
    }

    @Override
    public void onFilterChanged(int slot, ItemStack template, int target) {
        if (itemFilters != null && slot < itemFilters.getSlots()) {
            setItemFilter(slot, ItemHandlerHelper.copyStackWithSize(template, target));
        } else if (fluidFilters != null && slot < fluidFilters.getTankCount()) {
            FluidStack fluid =
                    template.isEmpty() ? null : net.minecraftforge.fluids.FluidUtil.getFluidContained(template.copy());
            setFluidFilter(slot, fluid == null ? null : new FluidStack(fluid, target));
        }
    }

    public int outputMaxStackSize() {
        return outputMaxStackSize;
    }

    public void setOutputMaxStackSize(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("Stack size must be positive");
        }
        if (outputMaxStackSize == limit && (items == null || items.maxSlotStackSize() == limit)) {
            return;
        }
        outputMaxStackSize = limit;
        if (items != null) {
            items.setMaxSlotStackSize(limit);
        }
        if (host != null) {
            host.notifyContentChanged(ResourceMask.CONTROL);
        }
    }

    @Nullable
    public FlatItemStorage itemFilters() {
        return itemFilters;
    }

    @Nullable
    public FlatFluidStorage fluidFilters() {
        return fluidFilters;
    }

    public void setItemFilter(int slot, ItemStack filter) {
        long before = itemFilters.getRevision();
        itemFilters.setStackInSlot(slot, filter);
        if (before != itemFilters.getRevision()) {
            filtersChanged();
        }
    }

    public void setFluidFilter(int tank, @Nullable FluidStack filter) {
        FluidStack[] next = new FluidStack[fluidFilters.getTankCount()];
        for (int i = 0; i < next.length; i++) {
            next[i] = fluidFilters.getTankDirect(i);
        }
        next[tank] = filter;
        long before = fluidFilters.getRevision();
        fluidFilters.restoreContents(next);
        if (before != fluidFilters.getRevision()) {
            filtersChanged();
        }
    }

    private void filtersChanged() {
        refreshFilters();
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    private void refreshFilters() {
        dirty = true;
        configured = false;
        if (itemFilters != null) {
            for (int i = 0; i < itemFilters.getSlots(); i++) {
                configured |= !itemFilters.getSlotDirect(i).isEmpty();
            }
        }
        if (fluidFilters != null) {
            for (int i = 0; i < fluidFilters.getTankCount(); i++) {
                configured |= fluidFilters.getTankDirect(i) != null;
            }
        }
    }

    @Override
    public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
        if (fluidFilters != null) {
            for (int i = 0; i < fluidFilters.getTankCount(); i++) {
                FluidStack filter = fluidFilters.getTankDirect(i);
                if (filter == null) {
                    continue;
                }
                tag.setString("FluidFilter" + i, filter.getFluid().getName());
                tag.setInteger("FluidFilterAmt" + i, filter.amount);
                if (filter.tag != null) {
                    tag.setTag("FluidFilterTag" + i, filter.tag.copy());
                }
            }
        }
        if (ctx.spec().role() == HatchRole.OUTPUT) {
            tag.setInteger("MEOutputStackSize", outputMaxStackSize);
        }
    }

    @Override
    public boolean handleGuiAction(HatchContext ctx, @Nullable EntityPlayerMP player, HatchGuiAction action) {
        if (action.type() != HatchGuiAction.Type.TANK_SCROLL
                || fluidFilters == null
                || ctx.spec().role() != HatchRole.INPUT) {
            return false;
        }
        int index = action.index();
        int steps = action.amount();
        if (index < 0
                || index >= fluidFilters.getTankCount()
                || (steps != 1 && steps != -1 && steps != 10 && steps != -10)) {
            return false;
        }
        FluidStack filter = fluidFilters.getTankDirect(index);
        if (filter == null) {
            return false;
        }
        int target = HatchGuiAction.adjustMillibuckets(filter.amount, steps, Math.abs(steps) == 10);
        ctx.updateFilterTarget(index, target);
        setFluidFilter(index, new FluidStack(filter, target));
        return true;
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        if (itemFilters != null) {
            StorageBehaviors.ITEMS.write(itemFilters, tag);
        }
        if (fluidFilters != null) {
            StorageBehaviors.FLUIDS.write(fluidFilters, tag);
        }
        if (items != null && outputMaxStackSize != Integer.MAX_VALUE) {
            tag.setInteger("OutputMaxStackSize", outputMaxStackSize);
        }
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        if (itemFilters != null) {
            StorageBehaviors.ITEMS.read(itemFilters, tag);
        }
        if (fluidFilters != null) {
            StorageBehaviors.FLUIDS.read(fluidFilters, tag);
        }
        outputMaxStackSize = tag.hasKey("OutputMaxStackSize")
                ? Math.max(1, tag.getInteger("OutputMaxStackSize"))
                : Integer.MAX_VALUE;
        if (items != null) {
            items.setMaxSlotStackSize(outputMaxStackSize);
        }
        refreshFilters();
    }

    private long localRevision() {
        return items != null ? items.getRevision() : fluids.getRevision();
    }

    @Override
    public void onTick(HatchContext ctx) {
        HatchRole role = ctx.ioRole();
        if (busy || providerOnly || !node.online()) {
            return;
        }
        if (!dirty && lastRole == role && lastLocal == localRevision() && (idle || lastNetwork == node.version())) {
            return;
        }
        busy = true;
        try {
            MENetworkTransferEndpoint endpoint = node.endpoint();
            dirty = false;
            lastNetwork = node.version();
            lastRole = role;
            ctx.batchChanges(() -> {
                if (lastRole == HatchRole.INPUT) {
                    pull(endpoint);
                } else {
                    push(endpoint, items, fluids, configured);
                }
                lastLocal = localRevision();
                idle = lastRole == HatchRole.INPUT && !configured && isEmpty();
            });
        } catch (RuntimeException ex) {
            dirty = true;
            throw ex;
        } finally {
            busy = false;
        }
    }

    private void pull(MENetworkTransferEndpoint endpoint) {
        if (items != null) {
            for (int i = 0; i < items.getSlots(); i++) {
                ItemStack filter = itemFilters.getSlotDirect(i);
                ItemStack old = items.getSlotDirect(i);
                int target = Math.min(filter.getCount(), items.getSlotLimit(i));
                if (!old.isEmpty()) {
                    boolean matches = !filter.isEmpty() && ItemHandlerHelper.canItemStacksStack(filter, old);
                    int excess = old.getCount() - (matches ? target : 0);
                    if (excess > 0) {
                        int moved = endpoint.pushItem(ItemHandlerHelper.copyStackWithSize(old, excess));
                        checkAmount(moved, excess);
                        if (moved > 0) {
                            items.shrinkSlot(i, moved);
                        }
                        if (moved < excess) {
                            if (moved > 0) {
                                dirty = true;
                            }
                            continue;
                        }
                        old = items.getSlotDirect(i);
                    }
                }
                if (filter.isEmpty()) {
                    continue;
                }
                int needed = target - old.getCount();
                if (needed <= 0) {
                    continue;
                }
                ItemStack received = endpoint.pullItem(ItemHandlerHelper.copyStackWithSize(filter, needed));
                if (received == null || received.isEmpty()) {
                    continue;
                }
                ItemStack rest = ItemHandlerHelper.canItemStacksStack(filter, received)
                        ? items.insertItem(i, received, false)
                        : received;
                if (!rest.isEmpty()) {
                    checkReturned(endpoint.pushItem(rest), rest.getCount());
                }
            }
        }
        if (fluids != null) {
            for (int i = 0; i < fluids.getTankCount(); i++) {
                FluidStack stack = fluids.getTankDirect(i);
                if (stack == null) {
                    continue;
                }
                long excess = storedFluid(stack) - fluidTarget(stack);
                if (excess <= 0) {
                    continue;
                }
                int offer = (int) Math.min(stack.amount, excess);
                int moved = endpoint.pushFluid(new FluidStack(stack, offer));
                checkAmount(moved, offer);
                if (moved > 0) {
                    fluids.drain(new FluidStack(stack, moved), true);
                    if (moved < offer) {
                        dirty = true;
                    }
                }
            }
            for (int i = 0; i < fluids.getTankCount(); i++) {
                FluidStack filter = fluidFilters.getTankDirect(i);
                if (filter == null) {
                    continue;
                }
                boolean earlier = false;
                for (int j = 0; j < i; j++) {
                    if (filter.isFluidEqual(fluidFilters.getTankDirect(j))) {
                        earlier = true;
                        break;
                    }
                }
                if (earlier) {
                    continue;
                }
                long target = fluidTarget(filter);
                long stored = storedFluid(filter);
                if (stored >= target) {
                    continue;
                }
                int space =
                        fluids.fill(new FluidStack(filter, (int) Math.min(Integer.MAX_VALUE, target - stored)), false);
                if (space == 0) {
                    continue;
                }
                FluidStack received = endpoint.pullFluid(new FluidStack(filter, space));
                if (received == null || received.amount <= 0) {
                    continue;
                }
                int accepted = received.isFluidEqual(filter) ? fluids.fill(received, true) : 0;
                if (accepted == Integer.MAX_VALUE && target - stored > accepted) {
                    dirty = true;
                }
                int rest = received.amount - accepted;
                if (rest > 0) {
                    checkReturned(endpoint.pushFluid(new FluidStack(received, rest)), rest);
                }
            }
        }
    }

    private static void checkReturned(int returned, int expected) {
        if (returned != expected) {
            throw new IllegalStateException("Network refused ME transfer remainder");
        }
    }

    private boolean matches(ItemStack stack) {
        for (int i = 0; i < itemFilters.getSlots(); i++) {
            if (ItemHandlerHelper.canItemStacksStack(stack, itemFilters.getSlotDirect(i))) {
                return true;
            }
        }
        return false;
    }

    private long storedFluid(FluidStack stack) {
        long stored = 0;
        for (int i = 0; i < fluids.getTankCount(); i++) {
            FluidStack content = fluids.getTankDirect(i);
            if (stack.isFluidEqual(content)) {
                stored += content.amount;
            }
        }
        return stored;
    }

    private long fluidTarget(FluidStack stack) {
        long target = 0;
        for (int i = 0; i < fluidFilters.getTankCount(); i++) {
            FluidStack filter = fluidFilters.getTankDirect(i);
            if (stack.isFluidEqual(filter)) {
                target += filter.amount;
            }
        }
        return target;
    }

    private void push(
            MENetworkTransferEndpoint endpoint, FlatItemStorage inventory, FlatFluidStorage tanks, boolean filtered) {
        if (inventory != null) {
            for (int i = 0; i < inventory.getSlots(); i++) {
                ItemStack stack = inventory.getSlotDirect(i);
                if (stack.isEmpty() || (filtered && !matches(stack))) {
                    continue;
                }
                int moved = endpoint.pushItem(stack.copy());
                checkAmount(moved, stack.getCount());
                if (moved > 0) {
                    inventory.shrinkSlot(i, moved);
                }
            }
        }
        if (tanks != null) {
            for (int i = 0; i < tanks.getTankCount(); i++) {
                FluidStack stack = tanks.getTankDirect(i);
                if (stack == null || (filtered && fluidTarget(stack) == 0)) {
                    continue;
                }
                int moved = endpoint.pushFluid(stack.copy());
                checkAmount(moved, stack.amount);
                if (moved > 0) {
                    tanks.drain(new FluidStack(stack, moved), true);
                }
            }
        }
    }

    private static void checkAmount(int moved, int offered) {
        if (moved < 0 || moved > offered) {
            throw new IllegalStateException("Invalid ME transfer amount");
        }
    }

    public void flush(FlatItemStorage inventory, FlatFluidStorage tanks) {
        if (node.online()) {
            push(node.endpoint(), inventory, tanks, false);
        }
    }

    public void flushGas(@Nullable PatternGasBuffer gases) {
        if (gases != null && !gases.isEmpty() && node.online()) {
            gases.flushTo(node.endpoint());
        }
    }

    private boolean isEmpty() {
        if (items != null) {
            for (int i = 0; i < items.getSlots(); i++) {
                if (!items.getSlotDirect(i).isEmpty()) {
                    return false;
                }
            }
        }
        if (fluids != null) {
            for (int i = 0; i < fluids.getTankCount(); i++) {
                if (fluids.getTankDirect(i) != null) {
                    return false;
                }
            }
        }
        return true;
    }

    public boolean flushResidualsToNetwork() {
        if (providerOnly) {
            return host.behavior(MEPatternProviderBehavior.class).flushResidualsToNetwork();
        }
        if (busy || !node.online()) {
            return false;
        }
        busy = true;
        try {
            host.batchChanges(() -> flush(items, fluids));
            dirty = true;
            return isEmpty();
        } finally {
            busy = false;
        }
    }
}
