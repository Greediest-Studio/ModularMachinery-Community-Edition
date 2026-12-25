package com.shiver.mmceu.hatch.storage;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceType;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntConsumer;
import javax.annotation.Nullable;

public final class HybridMultiStorage implements ResourceHandler, ChangeSource {
    private IntConsumer listener;

    @Override
    public void setChangeListener(@Nullable Runnable callback) {
        setResourceListener(callback == null ? null : mask -> callback.run());
    }

    public void setResourceListener(@Nullable IntConsumer callback) {
        listener = callback;
        bind(items, ResourceMask.ITEM);
        bind(fluids, ResourceMask.FLUID);
        bind(energy, ResourceMask.ENERGY);
        for (Object handler : extensions.values()) {
            bind(handler, ResourceMask.CUSTOM);
        }
    }

    private void bind(Object child, int mask) {
        if (child instanceof ChangeSource) {
            ((ChangeSource) child)
                    .setChangeListener(
                            listener == null
                                    ? null
                                    : () -> {
                                        if (!(child instanceof ResourceHandler)) {
                                            revision++;
                                        }
                                        listener.accept(mask);
                                    });
        }
    }

    private final FlatItemStorage items;
    private final FlatFluidStorage fluids;
    private final LongEnergyStorage energy;
    private final Map<ResourceType<?, ?, ?>, Object> extensions = new IdentityHashMap<>();
    private long revision;

    public HybridMultiStorage(
            @Nullable FlatItemStorage items, @Nullable FlatFluidStorage fluids, @Nullable LongEnergyStorage energy) {
        this.items = items;
        this.fluids = fluids;
        this.energy = energy;
    }

    @Nullable
    public FlatItemStorage getItems() {
        return items;
    }

    @Nullable
    public FlatFluidStorage getFluids() {
        return fluids;
    }

    @Nullable
    public LongEnergyStorage getEnergy() {
        return energy;
    }

    public <H> void register(ResourceType<?, ?, H> type, H handler) {
        if (handler == this) {
            throw new IllegalArgumentException("Recursive storage");
        }
        H checked = type.handlerClass().cast(Objects.requireNonNull(handler));
        if (extensions.putIfAbsent(type, checked) != null) {
            throw new IllegalStateException("Duplicate " + type.id());
        }
        if (listener != null) {
            bind(checked, ResourceMask.CUSTOM);
        }
        markDirty();
    }

    @Nullable
    public <H> H get(ResourceType<?, ?, H> type) {
        return type.handlerClass().cast(extensions.get(type));
    }

    public void markDirty() {
        revision++;
        if (listener != null) {
            listener.accept(ResourceMask.CUSTOM);
        }
    }

    private static long revisionOf(Object handler) {
        return handler instanceof ResourceHandler ? ((ResourceHandler) handler).getRevision() : 0;
    }

    @Override
    public long getRevision() {
        long result = revision + revisionOf(items) + revisionOf(fluids) + revisionOf(energy);
        for (Object handler : extensions.values()) {
            result += revisionOf(handler);
        }
        return result;
    }
}
