package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;

public final class BuiltinResources {
    public static final ItemResourceType ITEM = new ItemResourceType();
    public static final FluidResourceType FLUID = new FluidResourceType();
    public static final EnergyResourceType ENERGY = new EnergyResourceType();

    private BuiltinResources() {}

    public static void registerAll(ResourceTypeRegistry registry) {
        registry.register(ITEM);
        registry.register(FLUID);
        registry.register(ENERGY);
    }
}
