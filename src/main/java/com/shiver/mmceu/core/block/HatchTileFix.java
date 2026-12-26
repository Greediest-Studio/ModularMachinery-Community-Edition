package com.shiver.mmceu.core.block;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.datafix.IFixableData;

/** Upgrade the tile ID before Forge instantiates old hatches. Behavior indices and balances stay intact. */
public final class HatchTileFix implements IFixableData {
    @Override
    public int getFixVersion() {
        return 1;
    }

    @Override
    public NBTTagCompound fixTagCompound(NBTTagCompound tag) {
        String id = tag.getString("id");
        String hatch = tag.getString("Hatch");
        if ("mmceu:hatch_static".equals(id) && "mmceu:impetus_input".equals(hatch)) {
            tag.setString("id", "mmceu:hatch_tickable");
        } else if ("mmceu:hatch_tickable".equals(id)
                && ("mmceu:starlight_input".equals(hatch) || "mmceu:starlight_output".equals(hatch))) {
            tag.setString("id", hatch);
        }
        return tag;
    }
}
