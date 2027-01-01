package com.shiver.mmceu.compat.fluxnetworks;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import java.util.List;
import java.util.UUID;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.api.network.IFluxNetwork;
import sonar.fluxnetworks.api.network.ITransferHandler;
import sonar.fluxnetworks.api.utils.NBTType;
import sonar.fluxnetworks.common.connection.FluxNetworkCache;
import sonar.fluxnetworks.common.connection.FluxNetworkServer;

public final class FluxBehavior implements HatchBehavior, ITransferHandler {
    private static final long DEFAULT_BUFFER = 10000;
    final LongEnergyStorage buffer = new LongEnergyStorage(DEFAULT_BUFFER, Long.MAX_VALUE, Long.MAX_VALUE);
    private HatchContext host;
    private FluxNetworkPort port;
    private long delta, last;
    IFluxNetwork network;
    int networkId = -1, priority, folder = -1;
    UUID owner;
    String name = "";
    long limit = 800000;
    boolean unlimited = true, surge, chunkLoading, allowed = true, loaded = true;

    @Override
    public boolean requiresTick() {
        return true;
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
        buffer.resize(Math.min(DEFAULT_BUFFER, ceiling()));
        buffer.setChangeListener(() -> ctx.notifyContentChanged(ResourceMask.ENERGY));
    }

    long ceiling() {
        return MMCEUConfig.current.hatches.energyHatchSize(HatchTier.LUDICROUS);
    }

    @Override
    public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {
        if (type == BuiltinResources.ENERGY) out.add(type.handlerClass().cast(buffer));
    }

    @Override
    public void onPlaced(HatchContext ctx, EntityLivingBase placer) {
        owner = placer.getUniqueID();
        sync();
    }

    FluxNetworkPort port() {
        if (port == null) port = FluxNetworkPort.create((FluxHatchTile) host);
        return port;
    }

    private static String normalizeName(String value) {
        return value == null ? "" : value.substring(0, Math.min(24, value.length()));
    }

    void setPriority(int value, boolean boost) {
        if (value == priority && surge == boost) return;
        priority = value;
        surge = boost;
        if (network instanceof FluxNetworkServer server) server.sortConnections = true;
    }

    // Flux 4.1 mutates TileFluxCore's public fields and manages its chunk ticket
    // before calling sendPackets. Import those edits once, then refresh the mirror.
    void applyNetworkEdit(FluxNetworkPort source) {
        if (source != port) return;
        setPriority(source.priority, source.surgeMode);
        name = normalizeName(source.customName);
        limit = Math.max(0, source.limit);
        unlimited = source.disableLimit;
        folder = source.folderID;
        if (FluxConfig.enableChunkLoading) {
            chunkLoading = source.chunkLoading;
        } else if (chunkLoading) {
            setChunkLoading(false);
        }
        allowed = FluxConfig.enableChunkLoading;
        sync();
    }

    private void sync() {
        if (port != null) port.refresh();
        host.markDirty();
        if (host.world() != null && !host.world().isRemote) {
            var state = host.world().getBlockState(host.pos());
            host.world().notifyBlockUpdate(host.pos(), state, state, 2);
        }
    }

    void connect(IFluxNetwork next) {
        if (network != next) reset();
        network = next;
        networkId = next == null ? -1 : next.getNetworkID();
        sync();
    }

    IFluxNetwork currentNetwork() {
        if (host.world() != null
                && host.world().isRemote
                && networkId > 0
                && (network == null || network.isInvalid())) {
            network = FluxNetworkCache.instance.getClientNetwork(networkId);
        }
        return network;
    }

    @Override
    public void onTick(HatchContext ctx) {
        if (!(ctx instanceof FluxHatchTile tile) || ctx.world() == null) return;
        if (allowed != FluxConfig.enableChunkLoading || !FluxConfig.enableChunkLoading && chunkLoading) {
            allowed = FluxConfig.enableChunkLoading;
            if (!allowed) setChunkLoading(false);
            sync();
        }
        if (networkId > 0 && (network == null || network.isInvalid())) {
            IFluxNetwork next = FluxNetworkCache.instance.getNetwork(networkId);
            if (next != null && !next.isInvalid()) {
                loaded = true;
                connect(next);
                next.queueConnectionAddition(port());
            }
        }
    }

    private void detach(boolean unload) {
        if (network != null && port != null && host.world() != null && !host.world().isRemote)
            network.queueConnectionRemoval(port, unload);
        port = null;
        network = null;
        loaded = false;
    }

    @Override
    public void onUnload(HatchContext ctx) {
        detach(true);
    }

    @Override
    public void onBroken(HatchContext ctx) {
        if (chunkLoading && ctx.world() != null && !ctx.world().isRemote) setChunkLoading(false);
        detach(false);
    }

    private void setChunkLoading(boolean requested) {
        boolean enabled = requested && FluxConfig.enableChunkLoading;
        if (enabled == chunkLoading) return;
        var chunk = new net.minecraft.util.math.ChunkPos(host.pos());
        if (enabled) {
            chunkLoading = sonar.fluxnetworks.common.data.FluxChunkManager.forceChunk(host.world(), chunk);
        } else {
            sonar.fluxnetworks.common.data.FluxChunkManager.releaseChunk(host.world(), chunk);
            chunkLoading = false;
        }
    }

    @Override
    public boolean handleGuiAction(HatchContext ctx, EntityPlayerMP player, HatchGuiAction action) {
        if (!(ctx instanceof FluxHatchTile tile)
                || player == null
                || action.type() != HatchGuiAction.Type.SET_TEXT
                || !tile.canAccess(player)) return false;
        String value = action.text();
        try {
            switch (action.index()) {
                case 0 -> {
                    int id = Integer.parseInt(value);
                    IFluxNetwork next = FluxNetworkCache.instance.getNetwork(id);
                    if (id == networkId
                            || next == null
                            || next.isInvalid()
                            || !next.getMemberPermission(player).canAccess()) return true;
                    detach(false);
                    loaded = true;
                    connect(next);
                    next.queueConnectionAddition(port());
                    return true;
                }
                case 1 -> name = normalizeName(value);
                case 2 -> setPriority(Integer.parseInt(value), surge);
                case 3 -> limit = Math.max(0, Long.parseLong(value));
                case 4 -> setPriority(priority, Boolean.parseBoolean(value));
                case 5 -> unlimited = Boolean.parseBoolean(value);
                case 6 -> setChunkLoading(Boolean.parseBoolean(value));
                case 7 -> buffer.resize(Math.max(0, Math.min(ceiling(), Long.parseLong(value))));
                default -> {
                    return false;
                }
            }
            sync();
        } catch (NumberFormatException ignored) {
            return false;
        }
        return true;
    }

    @Override
    public void onCycleStart() {}

    @Override
    public void onCycleEnd() {
        // The storage listener already dirties the chunk. Only open panels need live telemetry.
        last = delta;
        delta = 0;
    }

    @Override
    public long getBuffer() {
        return buffer.getEnergyLong();
    }

    @Override
    public long getChange() {
        return last;
    }

    @Override
    public long getRequest() {
        if (host.spec().role() != HatchRole.INPUT) return 0;
        long space = buffer.getCapacityLong() - getBuffer();
        return unlimited ? space : Math.min(space, Math.max(0, limit + delta));
    }

    @Override
    public void addToBuffer(long amount) {
        if (amount > 0) delta -= buffer.receiveEnergyLong(Math.min(amount, getRequest()), false);
    }

    @Override
    public long removeFromBuffer(long amount) {
        if (host.spec().role() != HatchRole.OUTPUT) return 0;
        long moved = buffer.extractEnergyLong(unlimited ? amount : Math.min(amount, Math.max(0, limit - delta)), false);
        delta += moved;
        return moved;
    }

    @Override
    public long receiveFromSupplier(long amount, EnumFacing side, boolean simulate) {
        return 0;
    }

    @Override
    public void updateTransfers(EnumFacing... faces) {}

    @Override
    public void reset() {
        last = delta = 0;
    }

    @Override
    public void writeCustomNBT(NBTTagCompound tag, NBTType type) {
        tag.setLong("buffer", getBuffer());
        tag.setLong("fnChange", last);
    }

    @Override
    public void readCustomNBT(NBTTagCompound tag, NBTType type) {
        buffer.setEnergyLong(Math.max(0, Math.min(buffer.getCapacityLong(), tag.getLong("buffer"))));
        last = tag.getLong("fnChange");
    }

    @Override
    public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
        tag.setLong("Amount", getBuffer());
        tag.setLong("Capacity", buffer.getCapacityLong());
        tag.setString("Unit", "FE");
        tag.setLong("fnChange", last);
    }

    void receiveGuiStatus(NBTTagCompound tag) {
        if (!tag.hasKey("fnChange")) return;
        buffer.setEnergyLong(Math.max(0, Math.min(buffer.getCapacityLong(), tag.getLong("Amount"))));
        last = tag.getLong("fnChange");
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        writeCustomNBT(tag, null);
        tag.setInteger("networkID", networkId);
        tag.setInteger("priority", priority);
        tag.setInteger("folderID", folder);
        tag.setLong("limit", limit);
        tag.setLong("bufferCapacity", buffer.getCapacityLong());
        tag.setBoolean("disableLimit", unlimited);
        tag.setBoolean("surgeMode", surge);
        tag.setBoolean("chunkLoading", chunkLoading);
        tag.setBoolean("serverChunkLoadingAllowed", allowed);
        tag.setString("customName", name);
        if (owner != null) tag.setUniqueId("owner", owner);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        int id = tag.hasKey("networkID") ? tag.getInteger("networkID") : -1;
        if (networkId != id) network = null;
        networkId = id;
        priority = tag.getInteger("priority");
        folder = tag.hasKey("folderID") ? tag.getInteger("folderID") : -1;
        limit = tag.hasKey("limit") ? Math.max(0, tag.getLong("limit")) : 800000;
        long capacity = tag.hasKey("bufferCapacity") ? tag.getLong("bufferCapacity") : DEFAULT_BUFFER;
        buffer.resize(Math.max(0, Math.min(ceiling(), capacity)));
        unlimited = !tag.hasKey("disableLimit") || tag.getBoolean("disableLimit");
        surge = tag.getBoolean("surgeMode");
        chunkLoading = tag.getBoolean("chunkLoading");
        allowed = !tag.hasKey("serverChunkLoadingAllowed") || tag.getBoolean("serverChunkLoadingAllowed");
        name = normalizeName(tag.getString("customName"));
        owner = tag.hasUniqueId("owner") ? tag.getUniqueId("owner") : null;
        readCustomNBT(tag, null);
        if (port != null) port.refresh();
    }
}
