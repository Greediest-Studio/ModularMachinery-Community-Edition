package com.shiver.mmceu.compat.multichunk;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

public final class MultiChunkHatchBehavior implements HatchBehavior {
    private final MultiChunkResourceType type;
    private final Function<HatchContext, MultiChunkResourceType.Backend> backendFactory;
    private MultiChunkResourceType.SnapshotBuffer buffer;

    public MultiChunkHatchBehavior(
            MultiChunkResourceType type, Function<HatchContext, MultiChunkResourceType.Backend> backendFactory) {
        this.type = Objects.requireNonNull(type);
        this.backendFactory = Objects.requireNonNull(backendFactory);
    }

    @Override
    public HatchBehavior newInstance() {
        return new MultiChunkHatchBehavior(type, backendFactory);
    }

    @Override
    public boolean requiresTick() {
        return true;
    }

    @Override
    public void onAttach(HatchContext ctx) {
        buffer = new MultiChunkResourceType.SnapshotBuffer(type);
        buffer.setChangeListener(() -> ctx.notifyContentChanged(ResourceMask.CUSTOM));
        buffer.attach(backendFactory.apply(ctx));
    }

    @Override
    public void onLoad(HatchContext ctx) {
        if (ctx.world() != null && !ctx.world().isRemote && buffer != null) {
            buffer.refresh();
        }
    }

    @Override
    public void onTick(HatchContext ctx) {
        if (ctx.world() == null || ctx.world().isRemote || buffer == null) {
            return;
        }
        if (buffer.needsRangeExpansion() || buffer.scheduler().isRefreshDue()) {
            buffer.refresh();
        }
    }

    public MultiChunkResourceType.SnapshotBuffer buffer() {
        return buffer;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> query, List<H> out) {
        if (query == type && buffer != null) {
            out.add((H) buffer);
        }
    }
}
