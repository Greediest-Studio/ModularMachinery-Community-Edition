package com.shiver.mmceu.core.registry;

@FunctionalInterface
public interface ReloadListener {
    void onRegistryReloaded(RegistrySnapshot next);
}
