package com.shiver.mmceu.compat.magic.astralsorcery;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.magic.MagicBuffer;
import com.shiver.mmceu.hatch.TileHatchTickable;
import hellfirepvp.astralsorcery.common.auxiliary.link.ILinkableTile;
import hellfirepvp.astralsorcery.common.constellation.IWeakConstellation;
import hellfirepvp.astralsorcery.common.constellation.distribution.ConstellationSkyHandler;
import hellfirepvp.astralsorcery.common.starlight.IStarlightReceiver;
import hellfirepvp.astralsorcery.common.starlight.transmission.base.SimpleTransmissionReceiver;
import hellfirepvp.astralsorcery.common.starlight.transmission.registry.TransmissionClassRegistry;
import hellfirepvp.astralsorcery.common.util.SkyCollectionHelper;
import java.util.Collections;
import java.util.List;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class TileStarlightInput extends TileHatchTickable implements IStarlightReceiver, ILinkableTile {
    static final double BEAM_FACTOR = 200.0D;

    public TileStarlightInput() {}

    public TileStarlightInput(HatchSpec spec) {
        super(spec);
    }

    @Override
    public BlockPos getTrPos() {
        return pos;
    }

    @Override
    public BlockPos getLinkPos() {
        return pos;
    }

    @Override
    public World getTrWorld() {
        return world;
    }

    @Override
    public World getLinkWorld() {
        return world;
    }

    @Override
    public String getUnLocalizedDisplayName() {
        return "tile.mmceu.starlight_input.name";
    }

    @Override
    public boolean tryLink(EntityPlayer player, BlockPos other) {
        return false;
    }

    @Override
    public boolean tryUnlink(EntityPlayer player, BlockPos other) {
        return false;
    }

    @Override
    public void onLinkCreate(EntityPlayer player, BlockPos other) {}

    @Override
    public List<BlockPos> getLinkedPositions() {
        return Collections.emptyList();
    }

    @Override
    public TransmissionReceiverStarlightProvider provideEndpoint(BlockPos at) {
        return new TransmissionReceiverStarlightProvider(at);
    }

    public void receiveStarlight(IWeakConstellation type, double amount) {
        if (amount > 0.001D && Double.isFinite(amount) && !isInvalid() && (world == null || !world.isRemote)) {
            MagicBuffer buffer = findStorageHandler(MagicBuffer.class);
            if (buffer != null) {
                buffer.fill("", (long) (int) (amount * BEAM_FACTOR) * buffer.type.scale, false);
            }
        }
    }

    public void collectPassive(MagicBuffer buffer) {
        long stored = buffer.amount();
        long next = Math.round((stored / buffer.type.scale) * 0.95F);
        int y = pos.getY();
        if (y > 40 && world.canSeeSky(pos.up())) {
            var sky = ConstellationSkyHandler.getInstance();
            if (sky.getWorldHandler(world) != null) {
                float dstr = y > 120 ? 1F + (y - 120) / 272F : (y - 20) / 100F;
                float collect = 160F * dstr;
                collect *= 0.6F + 0.4F * SkyCollectionHelper.getSkyNoiseDistribution(world, pos);
                collect *= 0.2F + 0.8F * sky.getCurrentDaytimeDistribution(world);
                next = Math.round(Math.min(10000F, next + collect));
            }
        }
        next *= buffer.type.scale;
        if (next > stored) {
            buffer.fill("", next - stored, false);
        } else if (next < stored) {
            buffer.drain("", stored - next, false);
        }
    }

    public static final class TransmissionReceiverStarlightProvider extends SimpleTransmissionReceiver {
        public TransmissionReceiverStarlightProvider(BlockPos at) {
            super(at);
        }

        @Override
        public void onStarlightReceive(World world, boolean loaded, IWeakConstellation type, double amount) {
            if (loaded
                    && world != null
                    && !world.isRemote
                    && getLocationPos() != null
                    && world.getTileEntity(getLocationPos()) instanceof TileStarlightInput input) {
                input.receiveStarlight(type, amount);
            }
        }

        @Override
        public StarlightProviderReceiverProvider getProvider() {
            return new StarlightProviderReceiverProvider();
        }
    }

    public static final class StarlightProviderReceiverProvider
            implements TransmissionClassRegistry.TransmissionProvider {
        @Override
        public TransmissionReceiverStarlightProvider provideEmptyNode() {
            return new TransmissionReceiverStarlightProvider(null);
        }

        @Override
        public String getIdentifier() {
            return "mmceu:TransmissionReceiverStarlightProvider";
        }
    }
}
