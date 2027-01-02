package com.shiver.mmceu.hatch;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.hatch.RevisionListener;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.behavior.RevisionBus;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.InventoryHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.items.IItemHandler;

public abstract class TileHatch extends TileEntity implements HatchContext {
    private static final java.util.concurrent.atomic.AtomicLong NEXT_ID = new java.util.concurrent.atomic.AtomicLong();
    private final long physicalId = NEXT_ID.incrementAndGet();

    public long physicalHatchId() {
        return physicalId;
    }

    private static final HatchBehavior[] EMPTY = new HatchBehavior[0];
    private final RevisionBus revisions = new RevisionBus();
    private HatchSpec spec;
    private HatchRole ioOverride;
    private NBTTagCompound filters;
    private SlotFilter[] filterCache;

    // The original entry remains authoritative for target updates, settings transfer and saves.
    private static final class SlotFilter {
        final NBTTagCompound entry;
        final ItemStack template;

        SlotFilter(NBTTagCompound entry) {
            this.entry = entry;
            template = new ItemStack(entry);
        }

        boolean matches(ItemStack stack) {
            return ItemStack.areItemsEqual(template, stack) && ItemStack.areItemStackTagsEqual(template, stack);
        }
    }

    @Override
    public HatchRole ioRole() {
        return ioOverride == null ? spec().role() : ioOverride;
    }

    public void setIoRole(HatchRole role) {
        if (role != HatchRole.INPUT && role != HatchRole.OUTPUT) {
            throw new IllegalArgumentException("Invalid IO");
        }
        if (spec().fixedRole() || ioRole() == role) {
            return;
        }
        ioOverride = role;
        revisions.resetCoalescingWindow();
        notifyContentChanged(ResourceMask.CONTROL);
    }

    @Nullable
    public net.minecraftforge.items.IItemHandlerModifiable extraGuiItemHandler() {
        return null;
    }

    public NBTTagCompound filterData() {
        return filters == null ? new NBTTagCompound() : filters.copy();
    }

    public boolean canOpenPanel(EntityPlayer player) {
        return true;
    }

    public int maxFilterTarget() {
        return spec().maxFilterTarget();
    }

    @Override
    public void updateFilterTarget(int slot, int target) {
        String key = Integer.toString(slot);
        if (filters != null && filters.hasKey(key)) {
            filters.getCompoundTag(key).setInteger("Target", target);
        }
    }

    public void setFilter(int slot, ItemStack template, int target) {
        int slots = spec().guiSchema().filterCount();
        if (slot < 0 || slot >= slots) {
            throw new IndexOutOfBoundsException();
        }
        if (filters == null) {
            filters = new NBTTagCompound();
        }
        String key = Integer.toString(slot);
        int amount = template.isEmpty() ? 0 : Math.max(0, Math.min(maxFilterTarget(), target));
        ItemStack ghost = amount == 0 ? ItemStack.EMPTY : template.copy();
        if (amount == 0) {
            filters.removeTag(key);
        } else {
            ghost.setCount(1);
            NBTTagCompound entry = ghost.writeToNBT(new NBTTagCompound());
            entry.setInteger("Target", amount);
            filters.setTag(key, entry);
        }
        if (filterCache != null) filterCache[slot] = readFilter(slot);
        batchChanges(() -> {
            for (HatchBehavior behavior : behaviors) {
                behavior.onFilterChanged(slot, ghost, amount);
            }
            notifyContentChanged(ResourceMask.CONTROL);
        });
    }

    @Nullable
    private SlotFilter readFilter(int slot) {
        String key = Integer.toString(slot);
        return filters.hasKey(key) ? new SlotFilter(filters.getCompoundTag(key)) : null;
    }

    @Nullable
    private SlotFilter filter(int slot) {
        if (filters == null) return null;
        if (filterCache == null) {
            filterCache = new SlotFilter[spec().guiSchema().filterCount()];
            for (int i = 0; i < filterCache.length; i++) filterCache[i] = readFilter(i);
        }
        return slot >= 0 && slot < filterCache.length ? filterCache[slot] : readFilter(slot);
    }

    @Override
    public int filterLimit(int slot, ItemStack stack) {
        SlotFilter filter = filter(slot);
        if (filter == null) return Integer.MAX_VALUE;
        return filter.matches(stack) ? filter.entry.getInteger("Target") : 0;
    }

    public boolean acceptsFilter(int slot, ItemStack stack) {
        SlotFilter filter = filter(slot);
        return filter == null || filter.matches(stack);
    }

    private HatchBehavior[] behaviors = EMPTY;
    private HatchBehavior[] active = EMPTY;
    private boolean loading, loaded;
    private int batchDepth, pendingMask;
    private int lastComparatorLevel = -1;
    private static final int UNSET = -1;
    private int manualColor = UNSET, machineColor = UNSET;

    protected TileHatch() {}

    protected TileHatch(HatchSpec spec) {
        attach(spec);
    }

    private void attach(HatchSpec definition) {
        if (definition.requiresTick() != (this instanceof ITickable)) {
            throw new IllegalArgumentException("Wrong tile tick policy for " + definition.id());
        }
        spec = definition;
        manualColor = machineColor = UNSET;
        behaviors = spec.createBehaviors();
        List<HatchBehavior> ticking = new ArrayList<>();
        // Bind storage before its consumers, keeping the original behavior indices for NBT.
        for (HatchBehavior behavior : behaviors) {
            if (behavior instanceof com.shiver.mmceu.hatch.behavior.StorageBehavior) behavior.onAttach(this);
        }
        for (HatchBehavior behavior : behaviors) {
            if (!(behavior instanceof com.shiver.mmceu.hatch.behavior.StorageBehavior)) behavior.onAttach(this);
            if (behavior.requiresTick()) {
                ticking.add(behavior);
            }
        }
        active = ticking.toArray(EMPTY);
    }

    @Override
    public HatchSpec spec() {
        return Objects.requireNonNull(spec, "Unbound hatch tile");
    }

    @Override
    public long getRevision() {
        return revisions.getRevision();
    }

    @Override
    public long currentTick() {
        return world == null ? 0L : world.getTotalWorldTime();
    }

    @Override
    @Nullable
    public World world() {
        return world;
    }

    @Override
    public BlockPos pos() {
        return pos;
    }

    public int color() {
        return manualColor != UNSET ? manualColor : machineColor != UNSET ? machineColor : spec().color();
    }

    public int machineColor() {
        return machineColor == UNSET ? spec().color() : machineColor;
    }

    public boolean setColor(int rgb) {
        if ((rgb & 0xff000000) != 0) {
            throw new IllegalArgumentException("Expected RGB color");
        }
        if (!spec().colorable() || rgb == manualColor) {
            return false;
        }
        int previous = color();
        manualColor = rgb;
        notifyContentChanged(ResourceMask.CONTROL);
        syncColor(previous);
        return true;
    }

    public boolean applyMachineColor(int rgb) {
        if ((rgb & 0xff000000) != 0) {
            throw new IllegalArgumentException("Expected RGB color");
        }
        return changeMachineColor(rgb);
    }

    public boolean clearMachineColor() {
        return changeMachineColor(UNSET);
    }

    private boolean changeMachineColor(int rgb) {
        if (!spec().colorable() || rgb == machineColor) {
            return false;
        }
        int previous = color();
        machineColor = rgb;
        markDirty();
        syncColor(previous);
        return true;
    }

    private void syncColor(int previous) {
        if (world != null && !world.isRemote && previous != color()) {
            IBlockState state = world.getBlockState(pos);
            world.notifyBlockUpdate(pos, state, state, 2);
        }
    }

    public void subscribe(RevisionListener listener) {
        revisions.subscribe(listener);
    }

    public void unsubscribe(RevisionListener listener) {
        revisions.unsubscribe(listener);
    }

    @Override
    public void resetCoalescingWindow() {
        revisions.resetCoalescingWindow();
    }

    public void appendGuiStatus(NBTTagCompound tag) {
        for (HatchBehavior behavior : behaviors) {
            behavior.appendGuiStatus(this, tag);
        }
    }

    public void handleGuiAction(@Nullable net.minecraft.entity.player.EntityPlayerMP player, HatchGuiAction action) {
        boolean singleTarget =
                action.type() != HatchGuiAction.Type.CONTROL_STEP && action.type() != HatchGuiAction.Type.CONTROL_EXACT;
        for (HatchBehavior behavior : behaviors) {
            if (behavior.handleGuiAction(this, player, action) && singleTarget) {
                return;
            }
        }
    }

    @Override
    public void markDirty() {
        if (world != null && !world.isRemote) {
            world.markChunkDirty(pos, this);
        }
    }

    @Override
    public void notifyContentChanged(int mask) {
        if (loading || mask == 0) {
            return;
        }
        if (batchDepth != 0) {
            pendingMask |= mask;
            return;
        }
        revisions.changed(currentTick(), mask);
        if (world == null || world.isRemote) {
            return;
        }
        markDirty();
        if (getBlockType() instanceof BlockHatch block && block.hasComparatorInputOverride(block.getDefaultState())) {
            int level = block.comparatorLevel(this);
            if (lastComparatorLevel != level) {
                lastComparatorLevel = level;
                world.updateComparatorOutputLevel(pos, block);
            }
        }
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

    @Nullable
    public net.minecraftforge.items.IItemHandlerModifiable guiItemHandler() {
        return findStorageHandler(net.minecraftforge.items.IItemHandlerModifiable.class);
    }

    @Nullable
    public com.shiver.mmceu.hatch.storage.FlatFluidStorage manualTank() {
        for (HatchBehavior behavior : behaviors) {
            if (behavior instanceof com.shiver.mmceu.hatch.behavior.StorageBehavior<?> storage) {
                var tank = storage.manualTank();
                if (tank != null) {
                    return tank;
                }
            }
        }
        return null;
    }

    @Nullable
    public <T> T findStorageHandler(Class<T> type) {
        for (HatchBehavior behavior : behaviors) {
            if (behavior instanceof com.shiver.mmceu.hatch.behavior.StorageBehavior<?> storage
                    && type.isInstance(storage.handler())) {
                return type.cast(storage.handler());
            }
        }
        for (HatchBehavior behavior : behaviors) {
            if (type.isInstance(behavior)) {
                return type.cast(behavior);
            }
        }
        return null;
    }

    @Override
    @Nullable
    public <B extends HatchBehavior> B behavior(Class<B> type) {
        for (HatchBehavior behavior : behaviors) {
            if (type.isInstance(behavior)) {
                return type.cast(behavior);
            }
        }
        return null;
    }

    @Override
    public <H> void collectResourceHandlers(ResourceType<?, ?, H> type, List<H> out) {
        for (HatchBehavior behavior : behaviors) {
            behavior.collectResourceHandlers(this, type, out);
        }
    }

    @Override
    public boolean shouldRefresh(World world, BlockPos pos, IBlockState oldState, IBlockState newState) {
        if (spec != null
                && spec.indicator() != HatchSpec.Indicator.NONE
                && oldState.getBlock() == newState.getBlock()) {
            if (world != null && !world.isRemote && oldState != newState) {
                for (HatchBehavior behavior : behaviors) {
                    behavior.onBlockStateChanged(this, oldState, newState);
                }
            }
            return false;
        }
        return super.shouldRefresh(world, pos, oldState, newState);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (loaded) {
            return;
        }
        loaded = true;
        for (HatchBehavior behavior : behaviors) {
            behavior.onLoad(this);
        }
    }

    public void placedBy(net.minecraft.entity.EntityLivingBase placer) {
        for (HatchBehavior behavior : behaviors) {
            behavior.onPlaced(this, placer);
        }
    }

    public boolean preservesNbtOnDrop() {
        return spec != null && spec.preservesNbtOnDrop();
    }

    public boolean hasDropNbtData() {
        for (HatchBehavior behavior : behaviors) {
            if (behavior.hasDropNbtData(this)) {
                return true;
            }
        }
        return false;
    }

    public void writeDropNbt(NBTTagCompound tag) {
        NBTTagCompound data = writeToNBT(new NBTTagCompound());
        data.removeTag("x");
        data.removeTag("y");
        data.removeTag("z");
        data.removeTag("id");
        data.removeTag("Revision");
        tag.setTag(BlockHatch.DROP_NBT_KEY, data);
    }

    public void readDropNbt(NBTTagCompound tag) {
        if (tag == null || !tag.hasKey(BlockHatch.DROP_NBT_KEY, 10)) {
            return;
        }
        NBTTagCompound data = tag.getCompoundTag(BlockHatch.DROP_NBT_KEY).copy();
        data.setInteger("x", pos.getX());
        data.setInteger("y", pos.getY());
        data.setInteger("z", pos.getZ());
        readFromNBT(data);
    }

    public void dropContents(World world, BlockPos pos) {
        if (behaviors == null) {
            return;
        }
        for (HatchBehavior behavior : behaviors) {
            if (behavior instanceof com.shiver.mmceu.hatch.behavior.StorageBehavior<?> storage
                    && storage.handler() instanceof IItemHandler items) {
                for (int i = 0; i < items.getSlots(); i++) {
                    ItemStack stack = items.getStackInSlot(i);
                    if (!stack.isEmpty()) {
                        InventoryHelper.spawnItemStack(world, pos.getX(), pos.getY(), pos.getZ(), stack.copy());
                    }
                }
            }
        }
    }

    public EnumActionResult activate(EntityPlayer player, EnumHand hand) {
        for (HatchBehavior behavior : behaviors) {
            var result = behavior.onActivated(this, player, hand);
            if (result != EnumActionResult.PASS) {
                return result;
            }
        }
        return EnumActionResult.PASS;
    }

    public void neighborChanged(BlockPos from) {
        for (HatchBehavior behavior : behaviors) {
            behavior.onNeighborChanged(this, from);
        }
    }

    protected final void tickBehaviors() {
        if (isInvalid()) {
            return;
        }
        boolean client = world != null && world.isRemote;
        for (HatchBehavior behavior : active) {
            if (client) {
                behavior.onClientTick(this);
            } else {
                behavior.onTick(this);
            }
        }
    }

    /** Called while the tile is still available, only when its block is broken. */
    public void onBroken() {
        for (HatchBehavior behavior : behaviors) {
            behavior.onBroken(this);
        }
    }

    private void unload() {
        revisions.clearSubscribers();
        if (!loaded) {
            return;
        }
        loaded = false;
        for (HatchBehavior behavior : behaviors) {
            behavior.onUnload(this);
        }
    }

    @Override
    public void onChunkUnload() {
        unload();
        super.onChunkUnload();
    }

    @Override
    public void invalidate() {
        unload();
        super.invalidate();
    }

    @Override
    public boolean hasCapability(Capability<?> cap, @Nullable EnumFacing side) {
        if (cap == null) {
            return false;
        }
        if (behaviors != null) {
            for (HatchBehavior behavior : behaviors) {
                if (behavior.hasCapability(this, cap, side)) {
                    return true;
                }
            }
        }
        return super.hasCapability(cap, side);
    }

    @Override
    @Nullable
    public <T> T getCapability(Capability<T> cap, @Nullable EnumFacing side) {
        if (cap == null) {
            return null;
        }
        if (behaviors != null) {
            for (HatchBehavior behavior : behaviors) {
                T value = behavior.getCapability(this, cap, side);
                if (value != null) {
                    return value;
                }
            }
        }
        return super.getCapability(cap, side);
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        if (TileEntity.getKey(getClass()) != null) {
            super.writeToNBT(tag);
        } else {
            tag.setInteger("x", pos.getX());
            tag.setInteger("y", pos.getY());
            tag.setInteger("z", pos.getZ());
        }
        if (filters != null) {
            tag.setTag("Filters", filterData());
        }
        if (ioOverride != null) {
            tag.setString("IoRole", ioOverride.name());
        }
        tag.setString("Hatch", NamespaceAliases.normalize(spec().id()).toString());
        tag.setInteger("ManualColor", manualColor);
        tag.setInteger("MachineColor", machineColor);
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

    @Override
    public NBTTagCompound getUpdateTag() {
        return writeToNBT(new NBTTagCompound());
    }

    @Override
    public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(pos, 0, getUpdateTag());
    }

    @Override
    public void handleUpdateTag(NBTTagCompound tag) {
        int previousColor = color();
        readFromNBT(tag);
        if (world != null && world.isRemote && previousColor != color()) {
            world.markBlockRangeForRenderUpdate(pos, pos);
        }
    }

    @Override
    public void onDataPacket(NetworkManager net, SPacketUpdateTileEntity pkt) {
        handleUpdateTag(pkt.getNbtCompound());
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        filterCache = null;
        filters = tag.hasKey("Filters") ? tag.getCompoundTag("Filters").copy() : null;
        String io = tag.getString("IoRole");
        ioOverride = "INPUT".equals(io) ? HatchRole.INPUT : "OUTPUT".equals(io) ? HatchRole.OUTPUT : null;
        String id = tag.getString("Hatch");
        if (spec == null) {
            HatchSpec definition = HatchRegistry.GLOBAL.getById(id);
            if (definition == null) {
                throw new IllegalArgumentException("Unknown saved hatch " + id);
            }
            attach(definition);
        } else if (!NamespaceAliases.normalize(spec.id()).equals(NamespaceAliases.parse(id))) {
            throw new IllegalArgumentException("Mismatched saved hatch " + id);
        }
        if (spec.fixedRole()) ioOverride = null;
        loading = true;
        try {
            manualColor = machineColor = UNSET;
            if (spec.colorable()) {
                if (tag.hasKey("ManualColor") && tag.getInteger("ManualColor") != UNSET) {
                    manualColor = tag.getInteger("ManualColor") & 0xffffff;
                }
                if (tag.hasKey("MachineColor") && tag.getInteger("MachineColor") != UNSET) {
                    machineColor = tag.getInteger("MachineColor") & 0xffffff;
                }
            }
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
