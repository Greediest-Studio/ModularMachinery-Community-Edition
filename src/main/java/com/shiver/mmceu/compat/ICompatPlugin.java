package com.shiver.mmceu.compat;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;

public interface ICompatPlugin {
    String modId();

    void registerResources(ResourceTypeRegistry resources);

    void registerHatches(HatchRegistry hatches);

    default void init() {}

    default void registerTiles(HatchRegistry hatches) {}

    /**
     * Client-only hook invoked exclusively from {@code MMCEUClientProxy}. Implementations must keep
     * client-only class references inside a separate or nested helper class to avoid loading client
     * classes on dedicated servers.
     */
    default void registerClient() {}
}
