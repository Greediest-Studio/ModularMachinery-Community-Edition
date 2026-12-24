package com.shiver.mmceu.machine;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;

/** Forge transport for the controller's visible state. No inventory or running recipe payload. */
public abstract class ControllerSync extends TileEntity {
    /** The physical client installs this hook. No render classes are resolved on the server. */
    private static java.util.function.BiConsumer<TileController, Boolean> visualListener;
    public static void visualListener(java.util.function.BiConsumer<TileController, Boolean> listener) {
        visualListener = listener;
    }
    protected void visualChanged(boolean attached) {
        if (world != null && world.isRemote && visualListener != null) visualListener.accept((TileController) this, attached);
    }

    private boolean clientRunning;
    public boolean animationRunning() { return clientRunning; }
    private boolean modelDisabled;
    public boolean modelEnabled() { return !modelDisabled; }
    public void toggleModel() { setModelEnabled(modelDisabled); }
    public void setModelEnabled(boolean enabled) {
        if (enabled == modelEnabled()) return;
        modelDisabled = !enabled;
        syncVisual();
    }
    protected void writeVisual(NBTTagCompound tag) { tag.setBoolean("ModelDisabled", modelDisabled); }
    protected void readVisual(NBTTagCompound tag) {
        modelDisabled = tag.hasKey("ModelDisabled") ? tag.getBoolean("ModelDisabled")
                : tag.hasKey("geoModelEnabled") && !tag.getBoolean("geoModelEnabled");
    }

    protected void syncVisual() {
        if (world == null || world.isRemote) return;
        markDirty();
        net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
        world.notifyBlockUpdate(pos, state, state, 2);
    }

    @Override public NBTTagCompound getUpdateTag() {
        TileController tile = (TileController) this;
        NBTTagCompound tag = super.writeToNBT(new NBTTagCompound());
        if (tile.structure() == null) return tag;
        tag.setString("Machine", tile.machineId().toString());
        tag.setInteger("Facing", tile.facing().getHorizontalIndex());
        tag.setInteger("Color", tile.color());
        tag.setInteger("SelectedMode", tile.mode());
        tag.setBoolean("Running", tile.slots().stream().anyMatch(slot -> slot.active()));
        tile.structure().write(tag);
        writeVisual(tag);
        return tag;
    }
    @Override public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(pos, 0, getUpdateTag());
    }
    @Override public void handleUpdateTag(NBTTagCompound tag) {
        super.readFromNBT(tag);
        TileController tile = (TileController) this;
        if (!tag.hasKey("Machine")) return;
        if (tile.structure() == null) BlockController.bind(tile,
                new net.minecraft.util.ResourceLocation(tag.getString("Machine")),
                net.minecraft.util.EnumFacing.byHorizontalIndex(tag.getInteger("Facing")));
        long version = tile.structure().version();
        boolean enabled = modelEnabled();
        tile.structure().read(tag);
        int mode = tag.getInteger("SelectedMode");
        if (mode >= 0 && mode < tile.structure().definition.meta.modes.size()) tile.selectMode(mode);
        tile.setColor(tag.getInteger("Color"));
        clientRunning = tag.getBoolean("Running");
        readVisual(tag);
        if (version != tile.structure().version() || enabled != modelEnabled()) visualChanged(true);
    }
    @Override public void onDataPacket(NetworkManager manager, SPacketUpdateTileEntity packet) {
        handleUpdateTag(packet.getNbtCompound());
    }
}
