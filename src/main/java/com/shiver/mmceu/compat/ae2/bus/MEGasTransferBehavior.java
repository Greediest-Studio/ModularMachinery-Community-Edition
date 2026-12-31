package com.shiver.mmceu.compat.ae2.bus;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.compat.mekanism.FlatGasStorage;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import javax.annotation.Nullable;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import mekanism.api.gas.IGasItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

public final class MEGasTransferBehavior implements MEFlushable {
    private HatchContext host;
    private MEGridNodeBehavior node;
    private FlatGasStorage gases;
    private GasStack[] gasFilters;
    private long lastNetwork = -1, lastLocal = -1;
    private HatchRole lastRole;
    private boolean configured, dirty = true, busy, idle;

    @Override
    public MEGasTransferBehavior newInstance() {
        return new MEGasTransferBehavior();
    }

    @Override
    public boolean requiresTick() {
        return true;
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
        node = ctx.behavior(MEGridNodeBehavior.class);
        gases = (FlatGasStorage) ctx.behavior(StorageBehavior.class).handler();
        gasFilters = new GasStack[gases.getTankCount()];
    }

    @Override
    public void onFilterChanged(int slot, ItemStack template, int target) {
        if (gasFilters == null || slot < 0 || slot >= gasFilters.length) {
            return;
        }
        if (template.isEmpty() || target <= 0) {
            setGasFilter(slot, null);
            return;
        }
        GasStack extracted = extractGasFromTemplate(template);
        setGasFilter(
                slot,
                extracted == null || extracted.getGas() == null ? null : new GasStack(extracted.getGas(), target));
    }

    @Nullable
    private static GasStack extractGasFromTemplate(ItemStack stack) {
        if (stack.getItem() instanceof IGasItem gasItem) {
            return gasItem.getGas(stack);
        }
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null) {
            if (tag.hasKey("GasName")) {
                Gas gas = GasRegistry.getGas(tag.getString("GasName"));
                if (gas != null) {
                    return new GasStack(gas, 1);
                }
            }
            if (tag.hasKey("gas")) {
                Gas gas = GasRegistry.getGas(tag.getString("gas"));
                if (gas != null) {
                    return new GasStack(gas, 1);
                }
            }
        }
        return null;
    }

    public void setGasFilter(int tank, @Nullable GasStack filter) {
        if (tank < 0 || tank >= gasFilters.length) {
            return;
        }
        GasStack prev = gasFilters[tank];
        GasStack next = filter == null || filter.getGas() == null || filter.amount <= 0 ? null : filter.copy();
        if (prev == null && next == null) {
            return;
        }
        if (prev != null && next != null && prev.getGas() == next.getGas() && prev.amount == next.amount) {
            return;
        }
        gasFilters[tank] = next;
        refreshFilters();
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    @Nullable
    public GasStack getGasFilter(int tank) {
        return tank < 0 || tank >= gasFilters.length || gasFilters[tank] == null ? null : gasFilters[tank].copy();
    }

    private void refreshFilters() {
        dirty = true;
        configured = false;
        for (GasStack filter : gasFilters) {
            if (filter != null && filter.getGas() != null && filter.amount > 0) {
                configured = true;
                break;
            }
        }
    }

    @Override
    public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
        if (gasFilters == null) {
            return;
        }
        for (int i = 0; i < gasFilters.length; i++) {
            GasStack f = gasFilters[i];
            if (f != null && f.getGas() != null) {
                tag.setString("GasFilter" + i, f.getGas().getName());
                tag.setInteger("GasFilterAmt" + i, f.amount);
            }
        }
    }

    @Override
    public boolean handleGuiAction(HatchContext ctx, @Nullable EntityPlayerMP player, HatchGuiAction action) {
        if (action.type() != HatchGuiAction.Type.TANK_SCROLL
                || gasFilters == null
                || ctx.spec().role() != HatchRole.INPUT) {
            return false;
        }
        int index = action.index();
        int steps = action.amount();
        if (index < 0 || index >= gasFilters.length || (steps != 1 && steps != -1 && steps != 10 && steps != -10)) {
            return false;
        }
        GasStack filter = getGasFilter(index);
        if (filter == null) {
            return false;
        }
        filter.amount = HatchGuiAction.adjustMillibuckets(filter.amount, steps, Math.abs(steps) == 10);
        ctx.updateFilterTarget(index, filter.amount);
        setGasFilter(index, filter);
        return true;
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < gasFilters.length; i++) {
            if (gasFilters[i] == null || gasFilters[i].getGas() == null) {
                continue;
            }
            NBTTagCompound entry = new NBTTagCompound();
            gasFilters[i].write(entry);
            entry.setInteger("Tank", i);
            list.appendTag(entry);
        }
        tag.setTag("GasFilters", list);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        gasFilters = new GasStack[gases.getTankCount()];
        NBTTagList list = tag.getTagList("GasFilters", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int slot = entry.getInteger("Tank");
            GasStack stack = GasStack.readFromNBT(entry);
            if (slot >= 0 && slot < gasFilters.length && stack != null && stack.getGas() != null && stack.amount > 0) {
                gasFilters[slot] = stack;
            }
        }
        refreshFilters();
    }

    @Override
    public void onTick(HatchContext ctx) {
        HatchRole role = ctx.ioRole();
        if (busy || !node.online()) {
            return;
        }
        if (!dirty && lastRole == role && lastLocal == gases.getRevision() && (idle || lastNetwork == node.version())) {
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
                    if (GAS.pull(endpoint, gases, gasFilters)) dirty = true;
                } else {
                    GAS.push(endpoint, gases, configured ? gasFilters : null);
                }
                lastLocal = gases.getRevision();
                idle = lastRole == HatchRole.INPUT && !configured && gases.amount() == 0;
            });
        } catch (RuntimeException ex) {
            dirty = true;
            throw ex;
        } finally {
            busy = false;
        }
    }

    private static final METankTransfer<FlatGasStorage, GasStack[], GasStack> GAS =
            new METankTransfer<FlatGasStorage, GasStack[], GasStack>("ME gas") {
                @Override
                int size(FlatGasStorage tanks) {
                    return tanks.getTankCount();
                }

                @Override
                GasStack content(FlatGasStorage tanks, int slot) {
                    return tanks.getTank(slot);
                }

                @Override
                GasStack filter(GasStack[] filters, int slot) {
                    return filters[slot];
                }

                @Override
                int amount(GasStack stack) {
                    return stack.amount;
                }

                @Override
                boolean same(GasStack a, GasStack b) {
                    return a.getGas() == b.getGas();
                }

                @Override
                long stored(FlatGasStorage tanks, GasStack stack) {
                    return tanks.stored(stack.getGas());
                }

                @Override
                int fill(FlatGasStorage tanks, GasStack stack, int amount, boolean execute) {
                    return (int) tanks.fill(stack.getGas(), amount, execute);
                }

                @Override
                void drain(FlatGasStorage tanks, GasStack stack, int amount) {
                    tanks.drain(stack.getGas(), amount, true);
                }

                @Override
                GasStack request(MENetworkTransferEndpoint endpoint, GasStack filter, int amount) {
                    Object pulled = endpoint.pullGas(new GasStack(filter.getGas(), amount));
                    return pulled instanceof GasStack received && received.getGas() != null ? received : null;
                }

                @Override
                int offer(MENetworkTransferEndpoint endpoint, GasStack stack, int amount) {
                    return endpoint.pushGas(new GasStack(stack.getGas(), amount));
                }
            };

    @Override
    public boolean flushResidualsToNetwork() {
        if (busy || !node.online()) {
            return false;
        }
        busy = true;
        try {
            host.batchChanges(() -> GAS.push(node.endpoint(), gases, null));
            dirty = true;
            for (int i = 0; i < gases.getTankCount(); i++) {
                if (gases.getTank(i) != null) {
                    return false;
                }
            }
            return true;
        } finally {
            busy = false;
        }
    }
}
