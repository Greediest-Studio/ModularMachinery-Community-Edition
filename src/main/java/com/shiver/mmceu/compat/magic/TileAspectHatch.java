package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.TileHatchTickable;
import net.minecraft.block.state.IBlockState;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

import javax.annotation.Nullable;

/** Thaumcraft Essentia/Aspect Hatch tile exposing its {@link AspectList} for TESR rendering with live client sync. */
public final class TileAspectHatch extends TileHatchTickable {
    private String lastSyncedPrimary = "";

    public TileAspectHatch() {}
    public TileAspectHatch(HatchSpec spec) { super(spec); }

    @Nullable
    public AspectList aspectList() {
        return findStorageHandler(AspectList.class);
    }

    private String primaryAspectKey() {
        AspectList list = aspectList();
        if (list == null || list.size() == 0) return "";
        Aspect[] sorted = list.getAspectsSortedByAmount();
        if (sorted == null || sorted.length == 0 || sorted[0] == null || list.getAmount(sorted[0]) <= 0) return "";
        return sorted[0].getTag();
    }

    @Override
    public void notifyContentChanged(int mask) {
        super.notifyContentChanged(mask);
        if (world == null || world.isRemote || pos == null) return;
        String current = primaryAspectKey();
        if (!current.equals(lastSyncedPrimary)) {
            lastSyncedPrimary = current;
            IBlockState state = world.getBlockState(pos);
            world.notifyBlockUpdate(pos, state, state, 2);
        }
    }
}
