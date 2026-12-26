package com.shiver.mmceu.machine;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.structure.validation.StructureEventHook;
import com.shiver.mmceu.structure.validation.WorldStructureAccess;
import java.util.UUID;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

public abstract class ControllerSync extends TileEntity {
    private static java.util.function.BiConsumer<TileController, Boolean> visualListener;

    public static void visualListener(java.util.function.BiConsumer<TileController, Boolean> listener) {
        visualListener = listener;
    }

    protected void visualChanged(boolean attached) {
        if (world != null && world.isRemote && visualListener != null) {
            visualListener.accept((TileController) this, attached);
        }
    }

    private boolean clientRunning;

    public boolean animationRunning() {
        return clientRunning;
    }

    private boolean modelDisabled;

    public boolean modelEnabled() {
        return !modelDisabled;
    }

    public void toggleModel() {
        setModelEnabled(modelDisabled);
    }

    public void setModelEnabled(boolean enabled) {
        if (enabled == modelEnabled()) {
            return;
        }
        modelDisabled = !enabled;
        syncVisual();
    }

    private ItemStack blueprint = ItemStack.EMPTY;
    private boolean dedicated;
    private UUID ownerUuid;
    private String ownerName;
    private NBTTagCompound pendingNbt;
    private boolean pendingListener;

    public void markDedicated() {
        dedicated = true;
    }

    public boolean isDedicatedController() {
        if (dedicated) {
            return true;
        }
        return world != null
                && world.getBlockState(pos).getBlock() instanceof BlockController bc
                && bc.boundMachineId() != null;
    }

    public boolean hasRequiredBlueprint(ResourceLocation machineId) {
        if (blueprint.isEmpty() || !blueprint.hasTagCompound()) {
            return false;
        }
        String raw = blueprint.getTagCompound().getString("dynamicmachine");
        if (raw.isEmpty()) {
            return false;
        }
        try {
            return NamespaceAliases.normalize(machineId).equals(NamespaceAliases.parse(raw));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public boolean hasPendingNbt() {
        return pendingNbt != null;
    }

    protected void storePendingNbt(NBTTagCompound tag) {
        pendingNbt = tag.copy();
    }

    protected NBTTagCompound takeAutomaticState(ResourceLocation target, EnumFacing facing) {
        NBTTagCompound tag = pendingNbt;
        pendingNbt = null;
        return tag != null
                        && tag.getBoolean("AutoForm")
                        && target.toString().equals(tag.getString("Machine"))
                        && facing.getHorizontalIndex() == tag.getInteger("Facing")
                ? tag
                : null;
    }

    protected void clearPendingNbt() {
        pendingNbt = null;
    }

    void deferDedicatedBinding(ResourceLocation machineId, EnumFacing facing, int color) {
        dedicated = true;
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Machine", NamespaceAliases.normalize(machineId).toString());
        tag.setInteger("Facing", facing.getHorizontalIndex());
        tag.setInteger("Color", color & 0xffffff);
        tag.setBoolean("DedicatedFresh", true);
        pendingNbt = tag;
    }

    protected void registerPendingListener(TileController tile, com.shiver.mmceu.core.registry.RegistryHolder holder) {
        holder.register(tile);
        pendingListener = true;
    }

    protected void clearPendingListener(TileController tile, com.shiver.mmceu.core.registry.RegistryHolder holder) {
        if (pendingListener) {
            holder.unregister(tile);
            pendingListener = false;
        }
    }

    protected NBTTagCompound bindPendingNbt(
            TileController tile, com.shiver.mmceu.core.registry.RegistrySnapshot snapshot) {
        if (pendingNbt == null || tile.structure() != null) {
            return null;
        }
        ResourceLocation id = NamespaceAliases.parse(pendingNbt.getString("Machine"));
        EnumFacing direction = EnumFacing.byHorizontalIndex(pendingNbt.getInteger("Facing"));
        if (!BlockController.bind(tile, snapshot, id, direction)) {
            return null;
        }
        NBTTagCompound saved = pendingNbt;
        pendingNbt = null;
        return saved;
    }

    protected void writeBaseNbt(NBTTagCompound tag) {
        if (getKey(getClass()) != null) {
            super.writeToNBT(tag);
        } else {
            tag.setInteger("x", pos.getX());
            tag.setInteger("y", pos.getY());
            tag.setInteger("z", pos.getZ());
        }
        writeMetaNbt(tag);
    }

    protected void writePendingNbt(NBTTagCompound target) {
        if (pendingNbt == null) {
            return;
        }
        for (String key : pendingNbt.getKeySet()) {
            if ("x".equals(key)
                    || "y".equals(key)
                    || "z".equals(key)
                    || "id".equals(key)
                    || "Blueprint".equals(key)
                    || "OwnerUUID".equals(key)
                    || "OwnerPlayer".equals(key)) {
                continue;
            }
            target.setTag(key, pendingNbt.getTag(key).copy());
        }
    }

    public UUID ownerUuid() {
        return ownerUuid;
    }

    public String ownerName() {
        return ownerName;
    }

    public void setOwner(UUID uuid, String name) {
        this.ownerUuid = uuid;
        this.ownerName = name;
        syncVisual();
        if (world == null) markDirty();
    }

    public ItemStack getBlueprintStack() {
        return blueprint;
    }

    public void setBlueprintStack(ItemStack stack) {
        ItemStack next = stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copy();
        if (!next.isEmpty()) {
            next.setCount(1);
        }
        blueprint = next;
        TileController tile = (TileController) this;
        if (world != null && !world.isRemote || tile.attachedGeneric()) {
            applyBlueprintBinding(tile);
        }
        markDirty();
    }

    protected void applyBlueprintBinding(TileController tile) {
        if (isDedicatedController()) {
            tile.blueprintChanged();
            syncVisual();
            return;
        }
        ResourceLocation target = null;
        if (!blueprint.isEmpty() && blueprint.hasTagCompound()) {
            String raw = blueprint.getTagCompound().getString("dynamicmachine");
            if (!raw.isEmpty()) {
                try {
                    target = NamespaceAliases.parse(raw);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        if (target != null && tile.structure() != null && target.equals(tile.machineId())) {
            tile.automatic = false;
            syncVisual();
            return;
        }
        tile.changeBinding(target, tile.bindingFacing());
    }

    protected void writeMetaNbt(NBTTagCompound tag) {
        if (!blueprint.isEmpty()) {
            tag.setTag("Blueprint", blueprint.writeToNBT(new NBTTagCompound()));
        }
        if (ownerUuid != null) {
            tag.setUniqueId("OwnerUUID", ownerUuid);
            if (ownerName != null) {
                tag.setString("OwnerPlayer", ownerName);
            }
        }
    }

    protected void readMetaNbt(NBTTagCompound tag) {
        blueprint = tag.hasKey("Blueprint") ? new ItemStack(tag.getCompoundTag("Blueprint")) : ItemStack.EMPTY;
        ownerUuid = tag.hasUniqueId("OwnerUUID") ? tag.getUniqueId("OwnerUUID") : null;
        ownerName = tag.hasKey("OwnerPlayer") ? tag.getString("OwnerPlayer") : null;
    }

    protected void writeVisual(NBTTagCompound tag) {
        tag.setBoolean("ModelDisabled", modelDisabled);
    }

    protected void readVisual(NBTTagCompound tag) {
        modelDisabled = tag.hasKey("ModelDisabled")
                ? tag.getBoolean("ModelDisabled")
                : tag.hasKey("geoModelEnabled") && !tag.getBoolean("geoModelEnabled");
    }

    @Override
    public boolean shouldRefresh(
            net.minecraft.world.World world,
            net.minecraft.util.math.BlockPos pos,
            IBlockState oldState,
            IBlockState newState) {
        return oldState.getBlock() != newState.getBlock();
    }

    protected IBlockState syncFormedState() {
        if (world == null || world.isRemote) {
            return null;
        }
        IBlockState state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof BlockController)) {
            return state;
        }
        TileController tile = (TileController) this;
        boolean formed = tile.structure() != null
                && tile.structure().structureState() == com.shiver.mmceu.api.structure.StructureState.FORMED;
        if (state.getValue(BlockController.FORMED) != formed) {
            IBlockState updated = state.withProperty(BlockController.FORMED, formed);
            world.setBlockState(pos, updated, 2);
            return updated;
        }
        return state;
    }

    protected void syncVisual() {
        if (world == null || world.isRemote) {
            return;
        }
        markDirty();
        IBlockState state = syncFormedState();
        if (state != null) {
            world.notifyBlockUpdate(pos, state, state, 2);
        }
    }

    @Override
    public NBTTagCompound getUpdateTag() {
        TileController tile = (TileController) this;
        NBTTagCompound tag = new NBTTagCompound();
        writeBaseNbt(tag);
        tag.setBoolean("FactoryController", tile.isFactoryMachine());
        if (tile.structure() == null) {
            return tag;
        }
        tag.setString("Machine", tile.machineId().toString());
        tag.setInteger("Facing", tile.facing().getHorizontalIndex());
        tag.setInteger("Color", tile.color());
        tag.setInteger("SelectedMode", tile.mode());
        tile.modes().write(tag);
        tag.setBoolean("Running", tile.slots().stream().anyMatch(slot -> slot.active()));
        tile.structure().write(tag);
        writeVisual(tag);
        return tag;
    }

    @Override
    public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(pos, 0, getUpdateTag());
    }

    @Override
    public void handleUpdateTag(NBTTagCompound tag) {
        super.readFromNBT(tag);
        TileController tile = (TileController) this;
        int prevColor = tile.color();
        if (tag.hasKey("FactoryController")) {
            boolean factory = tag.getBoolean("FactoryController");
            if (tile.structure() != null && tile.isFactoryMachine() != factory) tile.unbindBlueprint();
            tile.controllerKind(factory);
        }
        readMetaNbt(tag);
        if (!tag.hasKey("Machine")) {
            if (tile.structure() != null) {
                tile.unbindBlueprint();
                if (world != null && world.isRemote) {
                    world.markBlockRangeForRenderUpdate(pos, pos);
                }
            }
            return;
        }
        ResourceLocation target = NamespaceAliases.parse(tag.getString("Machine"));
        EnumFacing dir = EnumFacing.byHorizontalIndex(tag.getInteger("Facing"));
        boolean rebound = false;
        if (tile.structure() != null && (!target.equals(tile.machineId()) || dir != tile.facing())) {
            tile.unbindBlueprint();
            rebound = true;
        }
        if (tile.structure() == null) {
            if (!BlockController.bind(tile, target, dir)) {
                return;
            }
            rebound = true;
        }
        long version = tile.structure().version();
        boolean enabled = modelEnabled();
        tile.structure().read(tag);
        int mode = tag.getInteger("SelectedMode");
        if (tag.hasKey("ModeGroups")) {
            tile.modes().read(tag);
        } else if (mode >= 0 && mode < tile.modes().size()) {
            tile.selectMode(mode);
        }
        tile.setColor(tag.getInteger("Color") & 0xffffff);
        clientRunning = tag.getBoolean("Running");
        readVisual(tag);
        if (rebound || version != tile.structure().version() || enabled != modelEnabled()) {
            visualChanged(true);
        }
        if (world != null && world.isRemote && (rebound || prevColor != tile.color())) {
            world.markBlockRangeForRenderUpdate(pos, pos);
        }
    }

    @Override
    public void onDataPacket(NetworkManager manager, SPacketUpdateTileEntity packet) {
        handleUpdateTag(packet.getNbtCompound());
    }

    protected void attachBoundToWorld(TileController tile, com.shiver.mmceu.core.registry.RegistryHolder holder) {
        if (world == null || world.isRemote) {
            return;
        }
        tile.attach(
                ControllerWorld.scheduler(world),
                StructureEventHook.forWorld(world).index(),
                new WorldStructureAccess(world),
                holder);
    }
}
