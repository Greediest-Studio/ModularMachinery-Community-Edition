package com.shiver.mmceu;

import com.shiver.mmceu.machine.TileController;
import net.minecraft.util.ResourceLocation;

public class MMCEUCommonProxy {
    public void preInit() {}

    public void postInit() {}

    public void inspect(ResourceLocation id) {}

    public void project(TileController controller) {}

    public int projectedSize(ResourceLocation machine, int dimension) {
        return -1;
    }
}
