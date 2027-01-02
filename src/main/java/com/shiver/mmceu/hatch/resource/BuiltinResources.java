package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;

public final class BuiltinResources {
    public static final ItemResourceType ITEM = new ItemResourceType();
    public static final FluidResourceType FLUID = new FluidResourceType();
    public static final EnergyResourceType ENERGY = new EnergyResourceType();
    public static final BiomeResourceType BIOME = new BiomeResourceType();
    public static final DimensionResourceType DIMENSION = new DimensionResourceType();
    public static final EnvironmentResourceType ENVIRONMENT = new EnvironmentResourceType();

    private BuiltinResources() {}

    public static void registerAll(ResourceTypeRegistry registry) {
        registry.register(ITEM);
        registry.register(FLUID);
        registry.register(ENERGY);
        registry.register(BIOME);
        registry.register(DIMENSION);
        registry.register(ENVIRONMENT);
    }
}
