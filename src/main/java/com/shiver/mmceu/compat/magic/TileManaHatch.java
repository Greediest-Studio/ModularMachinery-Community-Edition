package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.TileHatchTickable;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.AxisAlignedBB;
import vazkii.botania.api.mana.spark.ISparkAttachable;
import vazkii.botania.api.mana.spark.ISparkEntity;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Botania Mana Hatch tile implementing {@link ISparkAttachable} so Botania sparks and mana bursts
 * can directly transfer mana into/from the hatch's {@link MagicBuffer}.
 */
public final class TileManaHatch extends TileHatchTickable implements ISparkAttachable {
    private ISparkEntity attachedSpark;

    public TileManaHatch() {}
    public TileManaHatch(HatchSpec spec) { super(spec); }

    @Nullable
    private MagicBuffer manaBuffer() {
        return findStorageHandler(MagicBuffer.class);
    }

    @Override
    public boolean canAttachSpark(ItemStack stack) {
        return true;
    }

    @Override
    public void attachSpark(ISparkEntity entity) {
        this.attachedSpark = entity;
    }

    @Override
    public int getAvailableSpaceForMana() {
        MagicBuffer buf = manaBuffer();
        if (buf == null || ioRole() == HatchRole.OUTPUT) return 0;
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, buf.space()));
    }

    @Override
    @Nullable
    public ISparkEntity getAttachedSpark() {
        if (world != null && pos != null) {
            List<Entity> sparks = world.getEntitiesWithinAABB(Entity.class,
                    new AxisAlignedBB(pos.up(), pos.up().add(1, 1, 1)),
                    e -> e instanceof ISparkEntity);
            if (sparks.size() == 1) {
                return (ISparkEntity) sparks.get(0);
            }
            return null;
        }
        return attachedSpark;
    }

    @Override
    public boolean areIncomingTranfersDone() {
        return ioRole() == HatchRole.OUTPUT || isFull();
    }

    @Override
    public boolean isFull() {
        MagicBuffer buf = manaBuffer();
        return buf == null || buf.space() <= 0L;
    }

    @Override
    public void recieveMana(int mana) {
        MagicBuffer buf = manaBuffer();
        if (buf == null || mana == 0) return;
        if (mana > 0) {
            buf.fill("", mana, false);
        } else {
            buf.drain("", -(long) mana, false);
        }
    }

    @Override
    public boolean canRecieveManaFromBursts() {
        return ioRole() == HatchRole.INPUT && !isFull();
    }

    @Override
    public int getCurrentMana() {
        MagicBuffer buf = manaBuffer();
        return buf == null ? 0 : (int) Math.min(Integer.MAX_VALUE, Math.max(0L, buf.stored("")));
    }
}
