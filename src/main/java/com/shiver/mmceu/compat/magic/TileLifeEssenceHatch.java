package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemStack;

/** Blood Magic Life Essence Hatch tile exposing its Blood Orb stack for TESR rendering with live client sync. */
public final class TileLifeEssenceHatch extends TileHatchTickable {
    private ItemStack lastSyncedOrb = ItemStack.EMPTY;

    public TileLifeEssenceHatch() {}
    public TileLifeEssenceHatch(HatchSpec spec) { super(spec); }

    public ItemStack orbStack() {
        UpgradeBehavior orbSlot = behavior(UpgradeBehavior.class);
        return orbSlot == null ? ItemStack.EMPTY : orbSlot.handler().getStackInSlot(0);
    }

    @Override
    public void notifyContentChanged(int mask) {
        super.notifyContentChanged(mask);
        if (world == null || world.isRemote || pos == null) return;
        ItemStack current = orbStack();
        if (!ItemStack.areItemStacksEqual(lastSyncedOrb, current)) {
            lastSyncedOrb = current.copy();
            IBlockState state = world.getBlockState(pos);
            world.notifyBlockUpdate(pos, state, state, 2);
        }
    }
}
