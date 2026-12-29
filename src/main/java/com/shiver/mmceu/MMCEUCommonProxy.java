package com.shiver.mmceu;

import com.shiver.mmceu.compat.CompatPluginManager;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public class MMCEUCommonProxy {
    public void preInit() {}

    public void preInit(@Nullable CompatPluginManager plugins) {
        preInit();
    }

    public void postInit() {}

    public int projectedSize(ResourceLocation machine, int dimension) {
        return -1;
    }
}
