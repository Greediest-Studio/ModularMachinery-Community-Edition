package com.shiver.mmceu.compat;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import java.util.function.Predicate;

public interface ICompatPlugin {
    String modId();

    /**
     * Supplies the active mod-presence predicate used by {@link CompatPluginManager} so plugins
     * with secondary optional mod checks (such as AE2 + Thaumic Energistics) behave identically in
     * live Forge runs and isolated unit tests.
     */
    default void setModLoadedPredicate(Predicate<String> modLoaded) {}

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
