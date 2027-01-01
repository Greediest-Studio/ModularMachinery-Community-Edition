package com.shiver.mmceu.compat.fluxnetworks;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import sonar.fluxnetworks.api.network.ConnectionType;
import sonar.fluxnetworks.api.network.IFluxNetwork;
import sonar.fluxnetworks.api.network.ITransferHandler;
import sonar.fluxnetworks.api.tiles.IFluxPlug;
import sonar.fluxnetworks.api.tiles.IFluxPoint;
import sonar.fluxnetworks.common.connection.FluxNetworkInvalid;
import sonar.fluxnetworks.common.core.FluxUtils;
import sonar.fluxnetworks.common.tileentity.TileFluxCore;

/**
 * Flux 4.1's batch editor casts every online connector to TileFluxCore, even before
 * filtering by coordinates. Only this adapter enters that list. The world still
 * contains the MMCEU hatch, which owns the energy, saved settings and lifecycle.
 */
abstract class FluxNetworkPort extends TileFluxCore {
    private final FluxHatchTile hatch;

    static FluxNetworkPort create(FluxHatchTile hatch) {
        return hatch instanceof IFluxPoint ? new Point(hatch) : new Plug(hatch);
    }

    private static final class Point extends FluxNetworkPort implements IFluxPoint {
        Point(FluxHatchTile hatch) {
            super(hatch);
        }
    }

    private static final class Plug extends FluxNetworkPort implements IFluxPlug {
        Plug(FluxHatchTile hatch) {
            super(hatch);
        }
    }

    private FluxNetworkPort(FluxHatchTile hatch) {
        this.hatch = hatch;
        setWorld(hatch.getWorld());
        setPos(hatch.getPos());
        refresh();
    }

    void refresh() {
        FluxBehavior settings = hatch.flux();
        network = settings.network == null ? FluxNetworkInvalid.instance : settings.network;
        networkID = settings.networkId;
        connected = network != null && !network.isInvalid();
        playerUUID = settings.owner == null ? FluxUtils.UUID_DEFAULT : settings.owner;
        priority = settings.priority;
        limit = settings.limit;
        customName = settings.name;
        folderID = settings.folder;
        surgeMode = settings.surge;
        disableLimit = settings.unlimited;
        chunkLoading = settings.chunkLoading && settings.allowed;
    }

    // PacketBatchEditing writes public fields, then calls sendPackets to publish the edit.
    @Override
    public boolean canAccess(EntityPlayer player) {
        return hatch.canAccess(player);
    }

    @Override
    public void setChunkLoaded(boolean loaded) {
        hatch.setChunkLoaded(loaded);
    }

    @Override
    public void sendPackets() {
        hatch.flux().applyNetworkEdit(this);
    }

    @Override
    public void disconnect(IFluxNetwork network) {
        hatch.disconnect(network);
    }

    @Override
    public void connect(IFluxNetwork network) {
        hatch.connect(network);
    }

    @Override
    public String getPeripheralName() {
        return hatch.spec().id().getPath();
    }

    @Override
    public ConnectionType getConnectionType() {
        return hatch.getConnectionType();
    }

    @Override
    public ITransferHandler getTransferHandler() {
        return hatch.getTransferHandler();
    }

    @Override
    public int getLogicPriority() {
        return hatch.getLogicPriority();
    }

    @Override
    public String getCustomName() {
        return hatch.getCustomName();
    }

    @Override
    public ItemStack getDisplayStack() {
        return hatch.getDisplayStack();
    }

    @Override
    public boolean isChunkLoaded() {
        return hatch.isChunkLoaded();
    }

    @Override
    public boolean isActive() {
        return hatch.isActive();
    }
}
