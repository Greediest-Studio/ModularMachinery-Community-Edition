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
import net.minecraft.util.math.ChunkPos;
import sonar.fluxnetworks.FluxConfig;
import sonar.fluxnetworks.api.network.IFluxNetwork;
import sonar.fluxnetworks.api.network.ITransferHandler;
import sonar.fluxnetworks.api.utils.NBTType;
import sonar.fluxnetworks.common.connection.FluxNetworkCache;
import sonar.fluxnetworks.common.connection.FluxNetworkServer;
import sonar.fluxnetworks.common.data.FluxChunkManager;

public final class FluxBehavior implements HatchBehavior, ITransferHandler {
    static final int ACTION_SELECT_NETWORK = 0;
    static final int ACTION_SET_NAME = 1;
    static final int ACTION_SET_PRIORITY = 2;
    static final int ACTION_SET_LIMIT = 3;
    static final int ACTION_SET_SURGE = 4;
    static final int ACTION_SET_UNLIMITED = 5;
    static final int ACTION_SET_CHUNK_LOADING = 6;
    static final int ACTION_SET_BUFFER_CAPACITY = 7;

    private static final long DEFAULT_BUFFER = 10_000L;
    private static final long DEFAULT_LIMIT = 800_000L;
    private static final int MAX_NAME_LENGTH = 24;

    final LongEnergyStorage buffer = new LongEnergyStorage(DEFAULT_BUFFER, Long.MAX_VALUE, Long.MAX_VALUE);

    private HatchContext host;
    private FluxNetworkPort port;
    private long delta;
    private long last;

    IFluxNetwork network;
    int networkId = -1;
    int priority;
    int folder = -1;
    UUID owner;
    String name = "";
    long limit = DEFAULT_LIMIT;
    boolean unlimited = true;
    boolean surge;
    boolean chunkLoading;
    boolean allowed = true;
    boolean loaded = true;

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
        if (type == BuiltinResources.ENERGY) {
            out.add(type.handlerClass().cast(buffer));
        }
    }

    @Override
    public void onPlaced(HatchContext ctx, EntityLivingBase placer) {
        owner = placer.getUniqueID();
        sync();
    }

    FluxNetworkPort port() {
        if (port == null) {
            port = FluxNetworkPort.create((FluxHatchTile) host);
        }
        return port;
    }

    private static String normalizeName(String value) {
        return value == null ? "" : value.substring(0, Math.min(MAX_NAME_LENGTH, value.length()));
    }

    void setPriority(int value, boolean boost) {
        if (value == priority && surge == boost) {
            return;
        }
        priority = value;
        surge = boost;
        if (network instanceof FluxNetworkServer server) {
            server.sortConnections = true;
        }
    }

    // Flux 4.1 mutates TileFluxCore's public fields and manages its chunk ticket
    // before calling sendPackets. Import those edits once, then refresh the mirror.
    void applyNetworkEdit(FluxNetworkPort source) {
        if (source != port) {
            return;
        }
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
        if (port != null) {
            port.refresh();
        }
        host.markDirty();
        if (host.world() != null && !host.world().isRemote) {
            var state = host.world().getBlockState(host.pos());
            host.world().notifyBlockUpdate(host.pos(), state, state, 2);
        }
    }

    void connect(IFluxNetwork next) {
        if (network != next) {
            reset();
        }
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
        if (!(ctx instanceof FluxHatchTile) || ctx.world() == null) {
            return;
        }
        if (allowed != FluxConfig.enableChunkLoading || (!FluxConfig.enableChunkLoading && chunkLoading)) {
            allowed = FluxConfig.enableChunkLoading;
            if (!allowed) {
                setChunkLoading(false);
            }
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
        if (network != null && port != null && host.world() != null && !host.world().isRemote) {
            network.queueConnectionRemoval(port, unload);
        }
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
        if (chunkLoading && ctx.world() != null && !ctx.world().isRemote) {
            setChunkLoading(false);
        }
        detach(false);
    }

    private void setChunkLoading(boolean requested) {
        boolean enabled = requested && FluxConfig.enableChunkLoading;
        if (enabled == chunkLoading) {
            return;
        }
        ChunkPos chunk = new ChunkPos(host.pos());
        if (enabled) {
            chunkLoading = FluxChunkManager.forceChunk(host.world(), chunk);
        } else {
            FluxChunkManager.releaseChunk(host.world(), chunk);
            chunkLoading = false;
        }
    }

    private void selectNetwork(EntityPlayerMP player, int id) {
        IFluxNetwork next = FluxNetworkCache.instance.getNetwork(id);
        if (id == networkId
                || next == null
                || next.isInvalid()
                || !next.getMemberPermission(player).canAccess()) {
            return;
        }
        detach(false);
        loaded = true;
        connect(next);
        next.queueConnectionAddition(port());
    }

    @Override
    public boolean handleGuiAction(HatchContext ctx, EntityPlayerMP player, HatchGuiAction action) {
        if (!(ctx instanceof FluxHatchTile tile)
                || player == null
                || action.type() != HatchGuiAction.Type.SET_TEXT
                || !tile.canAccess(player)) {
            return false;
        }
        String value = action.text();
        try {
            switch (action.index()) {
                case ACTION_SELECT_NETWORK -> {
                    selectNetwork(player, Integer.parseInt(value));
                    return true;
                }
                case ACTION_SET_NAME -> name = normalizeName(value);
                case ACTION_SET_PRIORITY -> setPriority(Integer.parseInt(value), surge);
                case ACTION_SET_LIMIT -> limit = Math.max(0, Long.parseLong(value));
                case ACTION_SET_SURGE -> setPriority(priority, Boolean.parseBoolean(value));
                case ACTION_SET_UNLIMITED -> unlimited = Boolean.parseBoolean(value);
                case ACTION_SET_CHUNK_LOADING -> setChunkLoading(Boolean.parseBoolean(value));
                case ACTION_SET_BUFFER_CAPACITY ->
                    buffer.resize(Math.max(0, Math.min(ceiling(), Long.parseLong(value))));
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
        if (host.spec().role() != HatchRole.INPUT) {
            return 0;
        }
        long space = buffer.getCapacityLong() - getBuffer();
        return unlimited ? space : Math.min(space, Math.max(0, limit + delta));
    }

    @Override
    public void addToBuffer(long amount) {
        if (amount > 0) {
            delta -= buffer.receiveEnergyLong(Math.min(amount, getRequest()), false);
        }
    }

    @Override
    public long removeFromBuffer(long amount) {
        if (host.spec().role() != HatchRole.OUTPUT) {
            return 0;
        }
        long maxExtract = unlimited ? amount : Math.min(amount, Math.max(0, limit - delta));
        long moved = buffer.extractEnergyLong(maxExtract, false);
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
        if (!tag.hasKey("fnChange")) {
            return;
        }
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
        if (owner != null) {
            tag.setUniqueId("owner", owner);
        }
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        int id = tag.hasKey("networkID") ? tag.getInteger("networkID") : -1;
        if (networkId != id) {
            network = null;
        }
        networkId = id;
        priority = tag.getInteger("priority");
        folder = tag.hasKey("folderID") ? tag.getInteger("folderID") : -1;
        limit = tag.hasKey("limit") ? Math.max(0, tag.getLong("limit")) : DEFAULT_LIMIT;
        long capacity = tag.hasKey("bufferCapacity") ? tag.getLong("bufferCapacity") : DEFAULT_BUFFER;
        buffer.resize(Math.max(0, Math.min(ceiling(), capacity)));
        unlimited = !tag.hasKey("disableLimit") || tag.getBoolean("disableLimit");
        surge = tag.getBoolean("surgeMode");
        chunkLoading = tag.getBoolean("chunkLoading");
        allowed = !tag.hasKey("serverChunkLoadingAllowed") || tag.getBoolean("serverChunkLoadingAllowed");
        name = normalizeName(tag.getString("customName"));
        owner = tag.hasUniqueId("owner") ? tag.getUniqueId("owner") : null;
        readCustomNBT(tag, null);
        if (port != null) {
            port.refresh();
        }
    }
}
