package com.shiver.mmceu.api.recipe;

import net.minecraft.util.ResourceLocation;

public interface ConditionContext {
    ConditionContext EMPTY = new ConditionContext() {};

    default int dimension() {
        return 0;
    }

    default ResourceLocation biome() {
        return null;
    }

    default long worldTime() {
        return 0;
    }

    default int altitude() {
        return 0;
    }

    default boolean raining() {
        return false;
    }

    default boolean thundering() {
        return false;
    }

    default String customData(String key) {
        return null;
    }
}
