package com.shiver.mmceu.compat.abyssalcraft;

import com.shinoow.abyssalcraft.api.energy.IEnergyCollector;
import com.shinoow.abyssalcraft.api.energy.IEnergyTransporter;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.magic.MagicBuffer;
import com.shiver.mmceu.hatch.TileHatchStatic;
import javax.annotation.Nullable;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;

public final class TilePotentialEnergyHatch extends TileHatchStatic implements IEnergyCollector, IEnergyTransporter {
    public TilePotentialEnergyHatch() {}

    public TilePotentialEnergyHatch(HatchSpec spec) {
        super(spec);
    }

    @Nullable
    private MagicBuffer peBuffer() {
        return findStorageHandler(MagicBuffer.class);
    }

    @Override
    public float getContainedEnergy() {
        MagicBuffer buf = peBuffer();
        return buf == null ? 0.0F : (float) ((double) buf.stored("") / (double) buf.type.scale);
    }

    @Override
    public int getMaxEnergy() {
        MagicBuffer buf = peBuffer();
        return buf == null ? 0 : (int) Math.min(Integer.MAX_VALUE, buf.capacity() / buf.type.scale);
    }

    @Override
    public void addEnergy(float energy) {
        MagicBuffer buf = peBuffer();
        if (buf == null || !Float.isFinite(energy) || energy <= 0.0F) {
            return;
        }
        long units = Math.round((double) energy * buf.type.scale);
        if (units > 0L) {
            buf.fill("", units, false);
        }
    }

    @Override
    public float consumeEnergy(float energy) {
        MagicBuffer buf = peBuffer();
        if (buf == null || !Float.isFinite(energy) || energy <= 0.0F) {
            return 0.0F;
        }
        long units = Math.round((double) energy * buf.type.scale);
        if (units <= 0L) {
            return 0.0F;
        }
        long drained = buf.drain("", units, false);
        return (float) ((double) drained / (double) buf.type.scale);
    }

    @Override
    public TileEntity getContainerTile() {
        return this;
    }

    @Override
    public void transferPE(EnumFacing facing, float energy) {}

    @Override
    public boolean canAcceptPE() {
        MagicBuffer buf = peBuffer();
        return buf != null && ioRole() == HatchRole.INPUT && buf.space() > 0L;
    }

    @Override
    public boolean canTransferPE() {
        MagicBuffer buf = peBuffer();
        return buf != null && ioRole() == HatchRole.OUTPUT && buf.stored("") > 0L;
    }
}
