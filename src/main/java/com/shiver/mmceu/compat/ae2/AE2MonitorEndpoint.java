package com.shiver.mmceu.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IBaseMonitor;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.util.Platform;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

public final class AE2MonitorEndpoint implements MENetworkTransferEndpoint {
    private final IEnergySource energy;
    private final boolean poweredItemInsert;
    private final IActionSource source;
    private final IMEMonitor<IAEItemStack> items;
    private final IMEMonitor<IAEFluidStack> fluids;
    private final Watch<IAEItemStack> itemWatch = new Watch<>();
    private final Watch<IAEFluidStack> fluidWatch = new Watch<>();
    private Runnable listener;

    public AE2MonitorEndpoint(
            IEnergySource energy,
            IActionSource source,
            IMEMonitor<IAEItemStack> items,
            IMEMonitor<IAEFluidStack> fluids) {
        this(energy, source, items, fluids, true);
    }

    public AE2MonitorEndpoint(
            IEnergySource energy,
            IActionSource source,
            IMEMonitor<IAEItemStack> items,
            IMEMonitor<IAEFluidStack> fluids,
            boolean poweredItemInsert) {
        this.poweredItemInsert = poweredItemInsert;
        this.energy = Objects.requireNonNull(energy);
        this.source = Objects.requireNonNull(source);
        this.items = Objects.requireNonNull(items);
        this.fluids = Objects.requireNonNull(fluids);
    }

    @Override
    public void setChangeListener(@Nullable Runnable next) {
        if (listener != null) {
            items.removeListener(itemWatch);
            fluids.removeListener(fluidWatch);
        }
        listener = next;
        if (next != null) {
            items.addListener(itemWatch, this);
            fluids.addListener(fluidWatch, this);
        }
    }

    private final class Watch<T extends IAEStack<T>> implements IMEMonitorHandlerReceiver<T> {
        @Override
        public boolean isValid(Object token) {
            return token == AE2MonitorEndpoint.this && listener != null;
        }

        @Override
        public void onListUpdate() {
            if (listener != null) {
                listener.run();
            }
        }

        @Override
        public void postChange(IBaseMonitor<T> monitor, Iterable<T> change, IActionSource cause) {
            if (cause != source) {
                onListUpdate();
            }
        }
    }

    @Override
    public ItemStack pullItem(ItemStack request) {
        IAEItemStack stack = items.getChannel().createStack(request);
        if (stack == null) {
            return ItemStack.EMPTY;
        }
        IAEItemStack result = Platform.poweredExtraction(energy, items, stack, source);
        return result == null ? ItemStack.EMPTY : result.createItemStack();
    }

    @Override
    public int pushItem(ItemStack offer) {
        IAEItemStack stack = items.getChannel().createStack(offer);
        if (stack == null) {
            return 0;
        }
        IAEItemStack rest = poweredItemInsert
                ? Platform.poweredInsert(energy, items, stack, source)
                : items.injectItems(stack, Actionable.MODULATE, source);
        return offer.getCount() - (rest == null ? 0 : Math.toIntExact(rest.getStackSize()));
    }

    @Override
    public FluidStack pullFluid(FluidStack request) {
        IAEFluidStack stack = fluids.getChannel().createStack(request);
        if (stack == null) {
            return null;
        }
        IAEFluidStack result = Platform.poweredExtraction(energy, fluids, stack, source);
        return result == null ? null : result.getFluidStack();
    }

    @Override
    public int pushFluid(FluidStack offer) {
        IAEFluidStack stack = fluids.getChannel().createStack(offer);
        if (stack == null) {
            return 0;
        }
        IAEFluidStack rest = Platform.poweredInsert(energy, fluids, stack, source);
        return offer.amount - (rest == null ? 0 : Math.toIntExact(rest.getStackSize()));
    }
}
