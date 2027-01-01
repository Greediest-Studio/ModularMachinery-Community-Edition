package com.shiver.mmceu.compat.fluxnetworks;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.TileHatchTickable;
import java.util.UUID;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import sonar.fluxnetworks.api.network.ConnectionType;
import sonar.fluxnetworks.api.network.IFluxNetwork;
import sonar.fluxnetworks.api.network.ITransferHandler;
import sonar.fluxnetworks.api.tiles.IFluxConnector;
import sonar.fluxnetworks.api.tiles.IFluxPlug;
import sonar.fluxnetworks.api.tiles.IFluxPoint;
import sonar.fluxnetworks.api.utils.Coord4D;
import sonar.fluxnetworks.api.utils.NBTType;

/** Flux discovers physical connectors by their tile interface. Storage and lifecycle live in FluxBehavior. */
public abstract class FluxHatchTile extends TileHatchTickable implements IFluxConnector {
    protected FluxHatchTile() {}

    protected FluxHatchTile(HatchSpec spec) {
        super(spec);
    }

    public static final class Input extends FluxHatchTile implements IFluxPoint {
        public Input() {}

        public Input(HatchSpec spec) {
            super(spec);
        }

        @Override
        public ConnectionType getConnectionType() {
            return ConnectionType.POINT;
        }

        @Override
        String defaultName() {
            return "Wireless Flux Input Hatch";
        }
    }

    public static final class Output extends FluxHatchTile implements IFluxPlug {
        public Output() {}

        public Output(HatchSpec spec) {
            super(spec);
        }

        @Override
        public ConnectionType getConnectionType() {
            return ConnectionType.PLUG;
        }

        @Override
        String defaultName() {
            return "Wireless Flux Output Hatch";
        }
    }

    abstract String defaultName();

    FluxBehavior flux() {
        return behavior(FluxBehavior.class);
    }

    @Override
    public NBTTagCompound writeCustomNBT(NBTTagCompound tag, NBTType type) {
        flux().writeToNbt(this, tag);
        return tag;
    }

    @Override
    public void readCustomNBT(NBTTagCompound tag, NBTType type) {
        flux().readFromNbt(this, tag);
    }

    @Override
    public ItemStack getDisplayStack() {
        return new ItemStack(getBlockType());
    }

    @Override
    public ITransferHandler getTransferHandler() {
        return flux();
    }

    @Override
    public long getTransferBuffer() {
        return flux().getBuffer();
    }

    @Override
    public long getTransferChange() {
        return flux().getChange();
    }

    @Override
    public int getLogicPriority() {
        return getSurgeMode() ? Integer.MAX_VALUE : getRawPriority();
    }

    @Override
    public int getRawPriority() {
        return flux().priority;
    }

    @Override
    public long getRawLimit() {
        return flux().limit;
    }

    @Override
    public long getLogicLimit() {
        return getDisableLimit() ? Long.MAX_VALUE : getRawLimit();
    }

    @Override
    public long getMaxTransferLimit() {
        return Long.MAX_VALUE;
    }

    @Override
    public UUID getConnectionOwner() {
        return flux().owner;
    }

    @Override
    public boolean canAccess(EntityPlayer player) {
        return !isActive() || getNetwork().getMemberPermission(player).canAccess();
    }

    @Override
    public boolean isActive() {
        return getNetwork() != null && !getNetwork().isInvalid();
    }

    @Override
    public boolean isChunkLoaded() {
        return flux().loaded;
    }

    @Override
    public void setChunkLoaded(boolean loaded) {
        flux().loaded = loaded;
    }

    @Override
    public boolean isForcedLoading() {
        return isChunkLoadingRequested() && isChunkLoadingAllowed();
    }

    @Override
    public void connect(IFluxNetwork network) {
        flux().connect(network);
    }

    @Override
    public void disconnect(IFluxNetwork network) {
        if (network == flux().network) {
            flux().connect(null);
        }
    }

    @Override
    public World getFluxWorld() {
        return world;
    }

    @Override
    public Coord4D getCoords() {
        return new Coord4D(this);
    }

    @Override
    public int getFolderID() {
        return flux().folder;
    }

    @Override
    public String getCustomName() {
        return flux().name.isEmpty() ? defaultName() : flux().name;
    }

    @Override
    public boolean getDisableLimit() {
        return flux().unlimited;
    }

    @Override
    public boolean getSurgeMode() {
        return flux().surge;
    }

    @Override
    public int getNetworkID() {
        return flux().networkId;
    }

    @Override
    public IFluxNetwork getNetwork() {
        return flux().currentNetwork();
    }

    @Override
    public void open(EntityPlayer player) {}

    @Override
    public void close(EntityPlayer player) {}

    String getRawCustomName() {
        return flux().name;
    }

    long getBufferCapacityRaw() {
        return flux().buffer.getCapacityLong();
    }

    long getBufferCapacityCeiling() {
        return flux().ceiling();
    }

    boolean isChunkLoadingRequested() {
        return flux().chunkLoading;
    }

    boolean isChunkLoadingAllowed() {
        return flux().allowed;
    }
}
