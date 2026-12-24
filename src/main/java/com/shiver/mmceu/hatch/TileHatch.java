package com.shiver.mmceu.hatch;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.hatch.RevisionListener;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.behavior.RevisionBus;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.capabilities.Capability;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Main-thread composition host. Passive subclasses never enter the world's tick list. */
public abstract class TileHatch extends TileEntity implements HatchContext {
    private static final java.util.concurrent.atomic.AtomicLong NEXT_ID = new java.util.concurrent.atomic.AtomicLong();
    private final long physicalId = NEXT_ID.incrementAndGet();
    /** Stable within this tile lifetime. Mirrored buses may supply their underlying provider's identity. */
    public long physicalHatchId() { return physicalId; }
    private static final HatchBehavior[] EMPTY = new HatchBehavior[0];
    private final RevisionBus revisions = new RevisionBus();
    private HatchSpec spec;
    private HatchBehavior[] behaviors = EMPTY;
    private HatchBehavior[] active = EMPTY;
    private boolean loading, loaded;
    private int batchDepth, pendingMask;
    private int color;

    protected TileHatch() {}
    protected TileHatch(HatchSpec spec) { attach(spec); }

    private void attach(HatchSpec definition) {
        if (definition.requiresTick() != (this instanceof ITickable)) {
            throw new IllegalArgumentException("Wrong tile tick policy for " + definition.id());
        }
        spec = definition;
        color = spec.color();
        behaviors = spec.createBehaviors();
        List<HatchBehavior> ticking = new ArrayList<>();
        for (HatchBehavior behavior : behaviors) {
            behavior.onAttach(this);
            if (behavior.requiresTick()) ticking.add(behavior);
        }
        active = ticking.toArray(EMPTY);
    }

    @Override public HatchSpec spec() { return Objects.requireNonNull(spec, "Unbound hatch tile"); }
    @Override public long getRevision() { return revisions.getRevision(); }
    @Override public long currentTick() { return world == null ? 0L : world.getTotalWorldTime(); }
    @Override @Nullable public World world() { return world; }
    @Override public BlockPos pos() { return pos; }
    public int color() { return color; }

    public boolean setColor(int rgb) {
        if (!spec().colorable() || rgb == color) return false;
        if ((rgb & 0xff000000) != 0) throw new IllegalArgumentException("Expected RGB color");
        color = rgb;
        notifyContentChanged(ResourceMask.CONTROL);
        return true;
    }

    public void subscribe(RevisionListener listener) { revisions.subscribe(listener); }
    public void unsubscribe(RevisionListener listener) { revisions.unsubscribe(listener); }
    public void resetCoalescingWindow() { revisions.resetCoalescingWindow(); }

    @Override
    public void notifyContentChanged(int mask) {
        if (loading || mask == 0) return;
        if (batchDepth != 0) {
            pendingMask |= mask;
            return;
        }
        revisions.changed(currentTick(), mask);
        markDirty();
    }

    @Override
    public void batchChanges(Runnable operation) {
        batchDepth++;
        try {
            operation.run();
        } finally {
            if (--batchDepth == 0) {
                int changed = pendingMask;
                pendingMask = 0;
                notifyContentChanged(changed);
            }
        }
    }

    @Override
    @Nullable
    public <B extends HatchBehavior> B behavior(Class<B> type) {
        for (HatchBehavior behavior : behaviors) if (type.isInstance(behavior)) return type.cast(behavior);
        return null;
    }

    @Override
    public <H> void collectResourceHandlers(ResourceType<?, ?, H> type, List<H> out) {
        for (HatchBehavior behavior : behaviors) behavior.collectResourceHandlers(this, type, out);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (loaded) return;
        loaded = true;
        for (HatchBehavior behavior : behaviors) behavior.onLoad(this);
    }

    protected final void tickBehaviors() {
        if (!isInvalid() && (world == null || !world.isRemote)) {
            for (HatchBehavior behavior : active) behavior.onTick(this);
        }
    }

    private void unload() {
        revisions.clearSubscribers();
        if (!loaded) return;
        loaded = false;
        for (HatchBehavior behavior : behaviors) behavior.onUnload(this);
    }

    @Override public void onChunkUnload() { unload(); super.onChunkUnload(); }
    @Override public void invalidate() { unload(); super.invalidate(); }

    @Override
    public boolean hasCapability(Capability<?> cap, @Nullable EnumFacing side) {
        if (cap == null) return false;
        if (behaviors != null) {
            for (HatchBehavior behavior : behaviors) if (behavior.hasCapability(this, cap, side)) return true;
        }
        return super.hasCapability(cap, side);
    }

    @Override
    @Nullable
    public <T> T getCapability(Capability<T> cap, @Nullable EnumFacing side) {
        if (cap == null) return null;
        if (behaviors != null) {
            for (HatchBehavior behavior : behaviors) {
                T value = behavior.getCapability(this, cap, side);
                if (value != null) return value;
            }
        }
        return super.getCapability(cap, side);
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        // Headless definitions may exist before Forge has registered the tile classes.
        if (TileEntity.getKey(getClass()) != null) super.writeToNBT(tag);
        else {
            tag.setInteger("x", pos.getX());
            tag.setInteger("y", pos.getY());
            tag.setInteger("z", pos.getZ());
        }
        tag.setString("Hatch", NamespaceAliases.normalize(spec().id()).toString());
        tag.setInteger("Color", color);
        tag.setLong("Revision", getRevision());
        NBTTagCompound parts = new NBTTagCompound();
        for (int i = 0; i < behaviors.length; i++) {
            NBTTagCompound part = new NBTTagCompound();
            behaviors[i].writeToNbt(this, part);
            parts.setTag(Integer.toString(i), part);
        }
        tag.setTag("Behaviors", parts);
        return tag;
    }

    @Override public NBTTagCompound getUpdateTag() { return writeToNBT(new NBTTagCompound()); }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        String id = tag.getString("Hatch");
        if (spec == null) {
            HatchSpec definition = HatchRegistry.GLOBAL.getById(id);
            if (definition == null) throw new IllegalArgumentException("Unknown saved hatch " + id);
            attach(definition);
        } else if (!NamespaceAliases.normalize(spec.id()).equals(NamespaceAliases.parse(id))) {
            throw new IllegalArgumentException("Mismatched saved hatch " + id);
        }
        loading = true;
        try {
            color = spec.colorable() && tag.hasKey("Color") ? tag.getInteger("Color") & 0xffffff : spec.color();
            NBTTagCompound parts = tag.getCompoundTag("Behaviors");
            for (int i = 0; i < behaviors.length; i++) {
                behaviors[i].readFromNbt(this, parts.getCompoundTag(Integer.toString(i)));
            }
            revisions.restore(tag.getLong("Revision"));
        } finally {
            loading = false;
        }
    }
}
