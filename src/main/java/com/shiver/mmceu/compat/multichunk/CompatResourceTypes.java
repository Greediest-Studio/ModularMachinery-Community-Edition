package com.shiver.mmceu.compat.multichunk;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.compat.magic.MagicResourceType;

/**
 * Pure Java / Minecraft-only declarations for Phase 3 compat resource types so CraftTweaker
 * builders and tests can reference them without eagerly loading optional mod API classes.
 */
public final class CompatResourceTypes {
    public static final double THAUMCRAFT_CHUNK_CAP = 32766.0D;

    public static final MultiChunkResourceType RADIATION = new MultiChunkResourceType(
            "radiation", Double.MAX_VALUE, MultiChunkResourceType.DistributionMode.LOWEST_FIRST, s -> "", s -> s);

    public static final MultiChunkResourceType VIS = new MultiChunkResourceType(
            "vis", THAUMCRAFT_CHUNK_CAP, MultiChunkResourceType.DistributionMode.LOWEST_FIRST, s -> "", s -> s);

    public static final MultiChunkResourceType FLUX = new MultiChunkResourceType(
            "flux", THAUMCRAFT_CHUNK_CAP, MultiChunkResourceType.DistributionMode.LOWEST_FIRST, s -> "", s -> s);

    public static final MultiChunkResourceType WILL = new MultiChunkResourceType(
            "will",
            Integer.MAX_VALUE,
            MultiChunkResourceType.DistributionMode.EQUALIZE,
            key -> key.equals("raw") ? "default" : key,
            key -> {
                switch (key) {
                    case "default":
                    case "corrosive":
                    case "destructive":
                    case "vengeful":
                    case "steadfast":
                        return loc("top.mmceu.will." + key);
                    default:
                        return key;
                }
            });

    public static final MagicResourceType POTENTIAL_ENERGY = MagicResourceType.create(
            MagicResourceType.Spec.builder("potential_energy")
                    .scale(1000)
                    .mode(MagicResourceType.Mode.STORED)
                    .build());

    public static final MagicResourceType DRAGON_BREATH = MagicResourceType.create(
            MagicResourceType.Spec.builder("dragon_breath")
                    .mode(MagicResourceType.Mode.STORED)
                    .variantLabeler(key -> loc("dragon.type." + key))
                    .build());

    public static final MagicResourceType SEASON = MagicResourceType.create(
            MagicResourceType.Spec.builder("season")
                    .mode(MagicResourceType.Mode.DETECTOR)
                    .defaultUnaffected(true)
                    .normalizer(com.shiver.mmceu.compat.sereneseasons.SeasonName::normalize)
                    .variantLabeler(key -> loc("season.mmceu." + key))
                    .build());

    private CompatResourceTypes() {}
}
