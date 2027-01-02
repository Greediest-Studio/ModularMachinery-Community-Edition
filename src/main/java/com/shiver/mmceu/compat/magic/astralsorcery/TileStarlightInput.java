package com.shiver.mmceu.compat.magic.astralsorcery;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.TileHatchTickable;
import hellfirepvp.astralsorcery.common.auxiliary.link.ILinkableTile;
import hellfirepvp.astralsorcery.common.constellation.IWeakConstellation;
import hellfirepvp.astralsorcery.common.starlight.IStarlightReceiver;
import hellfirepvp.astralsorcery.common.starlight.transmission.base.SimpleTransmissionReceiver;
import hellfirepvp.astralsorcery.common.starlight.transmission.registry.TransmissionClassRegistry;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class TileStarlightInput extends TileHatchTickable implements IStarlightReceiver, ILinkableTile {
    public TileStarlightInput() {}

    public TileStarlightInput(HatchSpec spec) {
        super(spec);
    }

    @Nullable
    public AstralSorceryPlugin.StarlightBehavior starlightBehavior() {
        return behavior(AstralSorceryPlugin.StarlightBehavior.class);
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
        return "tile.mmceu." + spec().id().getPath() + ".name";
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
        if (isInvalid() || (world != null && world.isRemote)) {
            return;
        }
        AstralSorceryPlugin.StarlightBehavior behavior = starlightBehavior();
        if (behavior != null) {
            behavior.receiveStarlight(type, amount);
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
