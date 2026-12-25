package com.shiver.mmceu.compat;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;

public interface ICompatPlugin {
    String modId();

    void registerResources(ResourceTypeRegistry resources);

    void registerHatches(HatchRegistry hatches);

    default void init() {}
}
