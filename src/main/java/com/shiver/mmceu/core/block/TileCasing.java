package com.shiver.mmceu.core.block;

import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * Lightweight, non-ticking TileEntity for {@link BlockCasing} storing machine-assigned and
 * player-dyed RGB colors with zero tick overhead.
 */
public final class TileCasing extends TileEntity {
    public static final int UNDYED = 0xFFFFFF;

    private int manualColor = UNDYED;
    private int machineColor = UNDYED;

    public int color() {
        return manualColor != UNDYED ? manualColor : machineColor;
    }

    public int manualColor() { return manualColor; }
    public int machineColor() { return machineColor; }
    public boolean isManuallyDyed() { return manualColor != UNDYED; }

    public boolean setManualColor(int rgb) {
        if ((rgb & 0xFF000000) != 0) throw new IllegalArgumentException("Invalid RGB color");
        int prev = color();
        if (manualColor == rgb) return false;
        manualColor = rgb;
        syncIfChanged(prev);
        return true;
    }

    public boolean clearManualColor() {
        return setManualColor(UNDYED);
    }

    public boolean applyMachineColor(int rgb) {
        if ((rgb & 0xFF000000) != 0) throw new IllegalArgumentException("Invalid RGB color");
        int prev = color();
        if (machineColor == rgb) return false;
        machineColor = rgb;
        syncIfChanged(prev);
        return true;
    }

    public boolean clearMachineColor() {
        return applyMachineColor(UNDYED);
    }

    private void syncIfChanged(int prevEffective) {
        markDirty();
        if (world != null && !world.isRemote && prevEffective != color()) {
            IBlockState state = world.getBlockState(pos);
            world.notifyBlockUpdate(pos, state, state, 3);
        }
    }

    @Override
    public boolean shouldRefresh(World world, BlockPos pos, IBlockState oldState, IBlockState newState) {
        return oldState.getBlock() != newState.getBlock();
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        if (getKey(getClass()) != null) super.writeToNBT(tag);
        else {
            tag.setInteger("x", pos.getX());
            tag.setInteger("y", pos.getY());
            tag.setInteger("z", pos.getZ());
        }
        tag.setInteger("ManualColor", manualColor);
        tag.setInteger("MachineColor", machineColor);
        tag.setInteger("Color", color());
        return tag;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        if (tag.hasKey("ManualColor")) {
            manualColor = tag.getInteger("ManualColor") & UNDYED;
            machineColor = tag.hasKey("MachineColor") ? (tag.getInteger("MachineColor") & UNDYED) : UNDYED;
        } else if (tag.hasKey("Color")) {
            manualColor = tag.getInteger("Color") & UNDYED;
            machineColor = UNDYED;
        } else {
            manualColor = UNDYED;
            machineColor = UNDYED;
        }
    }

    @Override
    public NBTTagCompound getUpdateTag() {
        NBTTagCompound tag = writeToNBT(new NBTTagCompound());
        return tag;
    }

    @Override
    public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(pos, 0, getUpdateTag());
    }

    @Override
    public void handleUpdateTag(NBTTagCompound tag) {
        int prev = color();
        readFromNBT(tag);
        if (world != null && world.isRemote && prev != color()) {
            world.markBlockRangeForRenderUpdate(pos, pos);
        }
    }

    @Override
    public void onDataPacket(NetworkManager net, SPacketUpdateTileEntity pkt) {
        handleUpdateTag(pkt.getNbtCompound());
    }
}
