package com.shiver.mmceu.compat.magic.botania;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.magic.MagicBuffer;
import com.shiver.mmceu.hatch.TileHatchTickable;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.entity.Entity;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import vazkii.botania.api.mana.IManaCollector;
import vazkii.botania.api.mana.IManaPool;
import vazkii.botania.api.mana.IManaReceiver;
import vazkii.botania.api.mana.ManaNetworkEvent;
import vazkii.botania.api.mana.spark.ISparkAttachable;
import vazkii.botania.api.mana.spark.ISparkEntity;
import vazkii.botania.common.core.handler.ManaNetworkHandler;

public class TileManaHatch extends TileHatchTickable implements ISparkAttachable, IManaReceiver {
    private ISparkEntity attachedSpark;

    public TileManaHatch() {}

    public TileManaHatch(HatchSpec spec) {
        super(spec);
    }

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
        if (buf == null || ioRole() == HatchRole.OUTPUT) {
            return 0;
        }
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, buf.space()));
    }

    @Override
    @Nullable
    public ISparkEntity getAttachedSpark() {
        if (world != null && pos != null) {
            List<Entity> sparks = world.getEntitiesWithinAABB(
                    Entity.class, new AxisAlignedBB(pos.up(), pos.up().add(1, 1, 1)), e -> e instanceof ISparkEntity);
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
        if (buf == null || mana == 0) {
            return;
        }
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

    public static final class Output extends TileManaHatch implements IManaPool {
        public Output() {}

        public Output(HatchSpec spec) {
            super(spec);
        }

        @Override
        public void update() {
            super.update();
            if (ioRole() != HatchRole.OUTPUT) {
                removePool();
                return;
            }
            if (world != null && !isInvalid() && !ManaNetworkHandler.instance.isPoolIn(this))
                ManaNetworkEvent.addPool(this);
            if (world != null && !world.isRemote && !isInvalid()) {
                int current = getCurrentMana();
                if (current > 0) {
                    for (EnumFacing side : EnumFacing.VALUES) {
                        if (neighbor(side) instanceof IManaCollector collector && !collector.isFull()) {
                            int space = Math.max(0, collector.getMaxMana() - collector.getCurrentMana());
                            int transfer = Math.min(current, space);
                            if (transfer > 0) {
                                collector.recieveMana(transfer);
                                recieveMana(-transfer);
                                current -= transfer;
                                if (current <= 0) {
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        }

        private void removePool() {
            if (world != null && ManaNetworkHandler.instance.isPoolIn(this)) ManaNetworkEvent.removePool(this);
        }

        @Override
        public void invalidate() {
            removePool();
            super.invalidate();
        }

        @Override
        public void onChunkUnload() {
            removePool();
            super.onChunkUnload();
        }

        @Override
        public boolean isOutputtingPower() {
            return true;
        }

        @Override
        public EnumDyeColor getColor() {
            return EnumDyeColor.WHITE;
        }

        @Override
        public void setColor(EnumDyeColor color) {}
    }
}
