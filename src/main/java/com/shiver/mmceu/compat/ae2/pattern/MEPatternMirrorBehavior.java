package com.shiver.mmceu.compat.ae2.pattern;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.IsolatedSlotProvider;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.hatch.RevisionListener;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.TileHatch;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class MEPatternMirrorBehavior implements HatchBehavior, IsolatedSlotProvider {
    private HatchContext host;

    @Nullable
    private BlockPos providerPos;

    @Nullable
    private TileHatch subscribedProvider;

    private final RevisionListener providerForwarder = (revision, mask) -> {
        if (host != null && mask != 0) {
            if ((mask & ResourceMask.CONTROL) != 0 && host instanceof TileHatch hatch) {
                hatch.resetCoalescingWindow();
            }
            host.notifyContentChanged(mask);
        }
    };

    @Override
    public MEPatternMirrorBehavior newInstance() {
        return new MEPatternMirrorBehavior();
    }

    @Override
    public void onAttach(HatchContext ctx) {
        this.host = ctx;
    }

    @Override
    public void onLoad(HatchContext ctx) {
        resolveProvider(ctx);
    }

    @Override
    public void onUnload(HatchContext ctx) {
        detachProvider();
    }

    private void detachProvider() {
        if (subscribedProvider != null) {
            subscribedProvider.unsubscribe(providerForwarder);
            subscribedProvider = null;
        }
    }

    private void syncSubscription(@Nullable TileHatch provider) {
        if (subscribedProvider == provider) {
            return;
        }
        detachProvider();
        if (provider != null && !provider.isInvalid()) {
            provider.subscribe(providerForwarder);
            subscribedProvider = provider;
        }
    }

    @Nullable
    @Override
    public BlockPos providerPosition() {
        return providerPos;
    }

    @Override
    public void onCraftCompleted() {
        MEPatternProviderBehavior provider = resolveProviderBehavior();
        if (provider != null) provider.onCraftCompleted();
    }

    public BlockPos providerPos() {
        return providerPos;
    }

    public void setProviderPos(@Nullable BlockPos pos) {
        BlockPos next = pos == null ? null : pos.toImmutable();
        if (Objects.equals(providerPos, next)) {
            return;
        }
        detachProvider();
        providerPos = next;
        if (host != null) {
            resolveProvider(host);
            if (host instanceof TileHatch hatch) {
                hatch.resetCoalescingWindow();
            }
            host.notifyContentChanged(ResourceMask.CONTROL);
        }
    }

    @Nullable
    public TileHatch resolveProvider(HatchContext ctx) {
        World world = ctx.world();
        if (world == null || providerPos == null || providerPos.equals(ctx.pos())) {
            syncSubscription(null);
            return null;
        }
        if (!world.isBlockLoaded(providerPos)) {
            syncSubscription(null);
            return null;
        }
        TileEntity tile = world.getTileEntity(providerPos);
        if (tile instanceof TileHatch hatch
                && !hatch.isInvalid()
                && hatch.behavior(MEPatternProviderBehavior.class) != null) {
            syncSubscription(hatch);
            return hatch;
        }
        syncSubscription(null);
        return null;
    }

    @Override
    public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {
        TileHatch provider = resolveProvider(ctx);
        if (provider != null) {
            provider.collectResourceHandlers(type, out);
        }
    }

    @Nullable
    private MEPatternProviderBehavior resolveProviderBehavior() {
        TileHatch provider = host == null ? null : resolveProvider(host);
        return provider == null ? null : provider.behavior(MEPatternProviderBehavior.class);
    }

    @Override
    public boolean isIsolatedMode() {
        MEPatternProviderBehavior b = resolveProviderBehavior();
        return b != null && b.isIsolatedMode();
    }

    @Override
    public int isolatedSlotCount() {
        MEPatternProviderBehavior b = resolveProviderBehavior();
        return b == null ? 0 : b.isolatedSlotCount();
    }

    @Override
    public boolean hasIsolatedSlotContent(int slot) {
        MEPatternProviderBehavior b = resolveProviderBehavior();
        return b != null && b.hasIsolatedSlotContent(slot);
    }

    @Override
    public long isolatedOccupancySignature() {
        MEPatternProviderBehavior b = resolveProviderBehavior();
        return b == null ? 0L : b.isolatedOccupancySignature();
    }

    @Override
    public long isolatedLayoutVersion() {
        MEPatternProviderBehavior provider = resolveProviderBehavior();
        return provider == null ? 0L : provider.isolatedLayoutVersion();
    }

    @Override
    public <H> void collectIsolatedSlotHandlers(int slot, ResourceType<?, ?, H> type, List<H> out) {
        MEPatternProviderBehavior b = resolveProviderBehavior();
        if (b != null) {
            b.collectIsolatedSlotHandlers(slot, type, out);
        }
    }

    @Override
    public void onControllerRecipeStarted(int isolatedSlot) {
        MEPatternProviderBehavior b = resolveProviderBehavior();
        if (b != null) {
            b.onControllerRecipeStarted(isolatedSlot);
        }
    }

    @Override
    public void onControllerRecipeFinished(int isolatedSlot) {
        MEPatternProviderBehavior b = resolveProviderBehavior();
        if (b != null) {
            b.onControllerRecipeFinished(isolatedSlot);
        }
    }

    @Override
    public void onControllerIdle() {
        MEPatternProviderBehavior b = resolveProviderBehavior();
        if (b != null) {
            b.onControllerIdle();
        }
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        if (providerPos != null) {
            tag.setLong("providerPos", providerPos.toLong());
        }
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        providerPos = tag.hasKey("providerPos") ? BlockPos.fromLong(tag.getLong("providerPos")) : null;
    }
}
