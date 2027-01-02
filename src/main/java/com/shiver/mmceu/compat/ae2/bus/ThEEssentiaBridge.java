package com.shiver.mmceu.compat.ae2.bus;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IBaseMonitor;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.api.storage.data.IItemList;
import java.util.Objects;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import thaumcraft.api.aspects.Aspect;
import thaumicenergistics.api.EssentiaStack;
import thaumicenergistics.api.storage.IAEEssentiaStack;
import thaumicenergistics.api.storage.IEssentiaStorageChannel;

/**
 * Isolated bridge connecting MMCEU ME Aspect buses to Thaumic Energistics' {@link IEssentiaStorageChannel}.
 * Only loaded through {@link MEAspectSupport} when both Thaumcraft and Thaumic Energistics are present.
 */
public final class ThEEssentiaBridge implements MEEssentiaEndpoint {
    private final IEssentiaStorageChannel channel;
    private final IActionSource source;
    private final IMEMonitor<IAEEssentiaStack> monitor;
    private final Watch watch = new Watch();
    private Runnable listener;

    ThEEssentiaBridge(IEssentiaStorageChannel channel, IActionSource source, IMEMonitor<IAEEssentiaStack> monitor) {
        this.channel = Objects.requireNonNull(channel);
        this.source = Objects.requireNonNull(source);
        this.monitor = Objects.requireNonNull(monitor);
    }

    @Nullable
    public static MEEssentiaEndpoint create(IActionSource source, IStorageGrid storageGrid) {
        try {
            IEssentiaStorageChannel channel =
                    AEApi.instance().storage().getStorageChannel(IEssentiaStorageChannel.class);
            if (channel == null) {
                return null;
            }
            IMEMonitor<IAEEssentiaStack> monitor = storageGrid.getInventory(channel);
            return monitor == null ? null : new ThEEssentiaBridge(channel, source, monitor);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }

    @Override
    public Object networkIdentity() {
        return monitor;
    }

    @Override
    public void setChangeListener(@Nullable Runnable next) {
        if (listener != null) {
            monitor.removeListener(watch);
        }
        listener = next;
        if (next != null) {
            monitor.addListener(watch, this);
        }
    }

    private final class Watch implements IMEMonitorHandlerReceiver<IAEEssentiaStack> {
        @Override
        public boolean isValid(Object token) {
            return token == ThEEssentiaBridge.this && listener != null;
        }

        @Override
        public void onListUpdate() {
            if (listener != null) {
                listener.run();
            }
        }

        @Override
        public void postChange(
                IBaseMonitor<IAEEssentiaStack> base, Iterable<IAEEssentiaStack> change, IActionSource cause) {
            if (cause != source) {
                onListUpdate();
            }
        }
    }

    @Nullable
    private IAEEssentiaStack createStack(Aspect aspect, long amount) {
        IAEEssentiaStack stack = channel.createStack(aspect);
        if (stack == null) {
            stack = channel.createStack(new EssentiaStack(aspect, (int) Math.min(Integer.MAX_VALUE, amount)));
        }
        if (stack != null) {
            stack.setStackSize(amount);
        }
        return stack;
    }

    @Override
    public void readAvailableEssentia(BiConsumer<Aspect, Long> sink) {
        // Query live network inventory (getAvailableItems) rather than NetworkMonitor.getStorageList(),
        // because Thaumic Energistics' EssentiaContainerAdapter (Essentia Storage Bus on jars) does
        // not post storage alterations to NetworkMonitor's cachedList.
        IItemList<IAEEssentiaStack> out = channel.createList();
        IItemList<IAEEssentiaStack> list = out != null ? monitor.getAvailableItems(out) : null;
        if (list == null) {
            list = monitor.getStorageList();
        }
        if (list == null) {
            return;
        }
        for (IAEEssentiaStack stack : list) {
            if (stack == null) {
                continue;
            }
            Aspect aspect = stack.getAspect();
            long count = stack.getStackSize();
            if (aspect != null && count > 0L) {
                sink.accept(aspect, count);
            }
        }
    }

    @Override
    public long extractEssentia(Aspect aspect, long amount, boolean simulate) {
        if (aspect == null || amount <= 0L) {
            return 0L;
        }
        if (simulate) {
            IAEEssentiaStack request = createStack(aspect, amount);
            if (request == null) {
                return 0L;
            }
            IAEEssentiaStack result = monitor.extractItems(request, Actionable.SIMULATE, source);
            return result == null ? 0L : Math.min(amount, Math.max(0L, result.getStackSize()));
        }
        // Chunk MODULATE calls to <= Integer.MAX_VALUE because ThE's EssentiaContainerAdapter casts
        // stackSize with (int) without clamping.
        long remaining = amount;
        long totalTaken = 0L;
        while (remaining > 0L) {
            long slice = Math.min(Integer.MAX_VALUE, remaining);
            IAEEssentiaStack request = createStack(aspect, slice);
            if (request == null) {
                break;
            }
            IAEEssentiaStack result = monitor.extractItems(request, Actionable.MODULATE, source);
            long taken = result == null ? 0L : Math.min(slice, Math.max(0L, result.getStackSize()));
            if (taken <= 0L) {
                break;
            }
            totalTaken += taken;
            remaining -= taken;
            if (taken < slice) {
                break;
            }
        }
        return totalTaken;
    }

    @Override
    public long injectEssentia(Aspect aspect, long amount, boolean simulate) {
        if (aspect == null || amount <= 0L) {
            return 0L;
        }
        if (simulate) {
            IAEEssentiaStack offer = createStack(aspect, amount);
            if (offer == null) {
                return 0L;
            }
            IAEEssentiaStack remainder = monitor.injectItems(offer, Actionable.SIMULATE, source);
            long rejected = remainder == null ? 0L : Math.min(amount, Math.max(0L, remainder.getStackSize()));
            return amount - rejected;
        }
        // Chunk MODULATE inserts to <= Integer.MAX_VALUE to prevent 32-bit l2i wraparound inside
        // ThE's EssentiaContainerAdapter.injectItems during huge-parallel rollback or output flush.
        long remaining = amount;
        long totalAccepted = 0L;
        while (remaining > 0L) {
            long slice = Math.min(Integer.MAX_VALUE, remaining);
            IAEEssentiaStack offer = createStack(aspect, slice);
            if (offer == null) {
                break;
            }
            IAEEssentiaStack remainder = monitor.injectItems(offer, Actionable.MODULATE, source);
            long rejected = remainder == null ? 0L : Math.min(slice, Math.max(0L, remainder.getStackSize()));
            long accepted = slice - rejected;
            if (accepted <= 0L) {
                break;
            }
            totalAccepted += accepted;
            remaining -= accepted;
            if (accepted < slice) {
                break;
            }
        }
        return totalAccepted;
    }
}
