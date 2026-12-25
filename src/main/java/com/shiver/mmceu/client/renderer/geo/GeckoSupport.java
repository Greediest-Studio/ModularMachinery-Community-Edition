package com.shiver.mmceu.client.renderer.geo;

import net.minecraftforge.fml.common.Loader;

public final class GeckoSupport {
    private GeckoSupport() {}

    public static boolean available() {
        try {
            return Loader.isModLoaded("geckolib3");
        } catch (NullPointerException uninitializedLoader) {
            return false;
        }
    }
}
