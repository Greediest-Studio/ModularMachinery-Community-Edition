package com.shiver.mmceu.client.renderer;

import net.minecraftforge.fml.common.Loader;

/**
 * Zero-GeckoLib-dependency availability guard.
 * Callers on clients or dedicated servers must check {@link #available()} before touching
 * {@link GeoModelRegistry}, {@link GeckoControllerPipeline}, or {@code GeckoModelEventBridge}
 * so environments without GeckoLib never trigger class loading or verification of those types.
 */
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
