package com.shiver.mmceu.compat.magic.tile;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.magic.MagicBuffer;
import com.shiver.mmceu.hatch.TileHatchTickable;
import hellfirepvp.astralsorcery.common.auxiliary.link.ILinkableTile;
import hellfirepvp.astralsorcery.common.constellation.ConstellationRegistry;
import hellfirepvp.astralsorcery.common.constellation.IWeakConstellation;
import hellfirepvp.astralsorcery.common.starlight.IIndependentStarlightSource;
import hellfirepvp.astralsorcery.common.starlight.IStarlightSource;
import hellfirepvp.astralsorcery.common.starlight.transmission.TransmissionNetworkHelper;
import hellfirepvp.astralsorcery.common.starlight.transmission.base.SimpleIndependentSource;
import hellfirepvp.astralsorcery.common.starlight.transmission.base.SimpleTransmissionSourceNode;
import hellfirepvp.astralsorcery.common.starlight.transmission.registry.SourceClassRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;

public final class TileStarlightOutput extends TileHatchTickable implements IStarlightSource, ILinkableTile {
    private final List<BlockPos> linked = new ArrayList<>();
    private boolean needsUpdate;

    public TileStarlightOutput() {}

    public TileStarlightOutput(HatchSpec spec) {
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
        return "tile.mmceu.starlight_output.name";
    }

    @Override
    public boolean doesAcceptLinks() {
        return false;
    }

    @Override
    public boolean tryLink(EntityPlayer player, BlockPos other) {
        return world != null
                && !world.isRemote
                && !pos.equals(other)
                && TransmissionNetworkHelper.canCreateTransmissionLink(this, other);
    }

    @Override
    public void onLinkCreate(EntityPlayer player, BlockPos other) {
        if (tryLink(player, other) && TransmissionNetworkHelper.createTransmissionLink(this, other)) {
            if (!linked.contains(other)) {
                linked.add(other.toImmutable());
            }
            linksChanged();
        }
    }

    @Override
    public boolean tryUnlink(EntityPlayer player, BlockPos other) {
        if (world == null
                || world.isRemote
                || pos.equals(other)
                || !TransmissionNetworkHelper.hasTransmissionLink(this, other)) {
            return false;
        }
        TransmissionNetworkHelper.removeTransmissionLink(this, other);
        linked.remove(other);
        linksChanged();
        return true;
    }

    @Override
    public boolean onSelect(EntityPlayer player) {
        if (!player.isSneaking()) {
            return true;
        }
        if (world != null && !world.isRemote) {
            for (BlockPos target : linked) {
                TransmissionNetworkHelper.removeTransmissionLink(this, target);
            }
            linked.clear();
            linksChanged();
            var message = new TextComponentTranslation("misc.link.unlink.all");
            message.getStyle().setColor(TextFormatting.GREEN);
            player.sendMessage(message);
        }
        return false;
    }

    @Override
    public List<BlockPos> getLinkedPositions() {
        return Collections.unmodifiableList(linked);
    }

    public void restoreLinks() {
        for (BlockPos target : linked) {
            if (tryLink(null, target)) {
                TransmissionNetworkHelper.createTransmissionLink(this, target);
            }
        }
    }

    private void linksChanged() {
        needsUpdate = true;
        markDirty();
        var state = world.getBlockState(pos);
        world.notifyBlockUpdate(pos, state, state, 2);
    }

    @Override
    public boolean needToUpdateStarlightSource() {
        return needsUpdate;
    }

    @Override
    public void markUpdated() {
        needsUpdate = false;
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        NBTTagList positions = new NBTTagList();
        for (BlockPos target : linked) {
            positions.appendTag(NBTUtil.createPosTag(target));
        }
        tag.setTag("linked", positions);
        return tag;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        linked.clear();
        NBTTagList positions = tag.getTagList("linked", 10);
        for (int i = 0; i < positions.tagCount(); ++i) {
            BlockPos target = NBTUtil.getPosFromTag(positions.getCompoundTagAt(i));
            if (!pos.equals(target) && !linked.contains(target)) {
                linked.add(target);
            }
        }
    }

    @Override
    public IndependentStarlightProviderSource provideNewSourceNode() {
        var stars = ConstellationRegistry.getWeakConstellations();
        return new IndependentStarlightProviderSource(stars.isEmpty() ? null : stars.get(0));
    }

    @Override
    public SimpleTransmissionSourceNode provideSourceNode(BlockPos at) {
        return new SimpleTransmissionSourceNode(at);
    }

    public static final class IndependentStarlightProviderSource extends SimpleIndependentSource {
        public IndependentStarlightProviderSource(IWeakConstellation type) {
            super(type);
        }

        @Override
        public float produceStarlightTick(World world, BlockPos at) {
            // Independent sources survive chunk unload. Never retain the old tile or force its chunk to load.
            if (world == null
                    || world.isRemote
                    || at == null
                    || !world.isBlockLoaded(at)
                    || !(world.getTileEntity(at) instanceof TileStarlightOutput output)
                    || output.isInvalid()) {
                return 0F;
            }
            MagicBuffer buffer = output.findStorageHandler(MagicBuffer.class);
            if (buffer == null || buffer.amount() == 0) {
                return 0F;
            }
            long spent = buffer.drain("", buffer.amount(), false);
            return (float) (spent / (TileStarlightInput.BEAM_FACTOR * buffer.type.scale));
        }

        @Override
        public void informTileStateChange(IStarlightSource tile) {}

        @Override
        public void threadedUpdateProximity(BlockPos at, Map<BlockPos, IIndependentStarlightSource> others) {}

        @Override
        public Provider getProvider() {
            return new Provider();
        }
    }

    public static final class Provider implements SourceClassRegistry.SourceProvider {
        @Override
        public IndependentStarlightProviderSource provideEmptySource() {
            return new IndependentStarlightProviderSource(null);
        }

        @Override
        public String getIdentifier() {
            return "mmceu:IndependentStarlightProviderSource";
        }
    }
}
