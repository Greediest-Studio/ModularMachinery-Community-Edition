package com.shiver.mmceu.compat.ae2.bus;

import appeng.api.AEApi;
import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IBaseMonitor;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.util.Platform;
import com.mekeng.github.common.me.data.IAEGasStack;
import com.mekeng.github.common.me.data.impl.AEGasStack;
import com.mekeng.github.common.me.storage.IGasStorageChannel;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import javax.annotation.Nullable;
import mekanism.api.gas.GasStack;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

public final class MekEngGasBridge implements MENetworkTransferEndpoint {
    private final MENetworkTransferEndpoint delegate;
    private final IEnergySource energy;
    private final IActionSource source;
    private final IMEMonitor<IAEGasStack> gases;
    private final Watch watch = new Watch();
    private Runnable listener;

    private MekEngGasBridge(
            MENetworkTransferEndpoint delegate,
            IEnergySource energy,
            IActionSource source,
            IMEMonitor<IAEGasStack> gases) {
        this.delegate = delegate;
        this.energy = energy;
        this.source = source;
        this.gases = gases;
    }

    public static MENetworkTransferEndpoint wrap(
            MENetworkTransferEndpoint delegate, IEnergySource energy, IActionSource source, IStorageGrid storageGrid) {
        try {
            IGasStorageChannel channel = AEApi.instance().storage().getStorageChannel(IGasStorageChannel.class);
            if (channel == null) {
                return delegate;
            }
            IMEMonitor<IAEGasStack> monitor = storageGrid.getInventory(channel);
            return monitor == null ? delegate : new MekEngGasBridge(delegate, energy, source, monitor);
        } catch (LinkageError | RuntimeException ignored) {
            return delegate;
        }
    }

    @Override
    public void setChangeListener(@Nullable Runnable next) {
        if (listener != null) {
            gases.removeListener(watch);
        }
        listener = next;
        delegate.setChangeListener(next);
        if (next != null) {
            gases.addListener(watch, this);
        }
    }

    private final class Watch implements IMEMonitorHandlerReceiver<IAEGasStack> {
        @Override
        public boolean isValid(Object token) {
            return token == MekEngGasBridge.this && listener != null;
        }

        @Override
        public void onListUpdate() {
            if (listener != null) {
                listener.run();
            }
        }

        @Override
        public void postChange(IBaseMonitor<IAEGasStack> monitor, Iterable<IAEGasStack> change, IActionSource cause) {
            if (cause != source) {
                onListUpdate();
            }
        }
    }

    @Override
    public ItemStack pullItem(ItemStack request) {
        return delegate.pullItem(request);
    }

    @Override
    public int pushItem(ItemStack offer) {
        return delegate.pushItem(offer);
    }

    @Override
    @Nullable
    public FluidStack pullFluid(FluidStack request) {
        return delegate.pullFluid(request);
    }

    @Override
    public int pushFluid(FluidStack offer) {
        return delegate.pushFluid(offer);
    }

    @Override
    @Nullable
    public Object pullGas(Object request) {
        if (!(request instanceof GasStack gas)) {
            return null;
        }
        IAEGasStack aeStack = AEGasStack.of(gas);
        if (aeStack == null) {
            return null;
        }
        IAEGasStack result = Platform.poweredExtraction(energy, gases, aeStack, source);
        return result == null ? null : result.getGasStack();
    }

    @Override
    public int pushGas(Object offer) {
        if (!(offer instanceof GasStack gas)) {
            return 0;
        }
        IAEGasStack aeStack = AEGasStack.of(gas);
        if (aeStack == null) {
            return 0;
        }
        IAEGasStack rest = Platform.poweredInsert(energy, gases, aeStack, source);
        return gas.amount - (rest == null ? 0 : Math.toIntExact(rest.getStackSize()));
    }
}
