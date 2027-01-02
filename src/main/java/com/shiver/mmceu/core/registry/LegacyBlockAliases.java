package com.shiver.mmceu.core.registry;

import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.BlockHatch;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.ResourceLocation;

public final class LegacyBlockAliases {
    private static final HatchTier[] ITEM_TIERS = MMCEUConfig.HatchConfig.ITEM_TIERS;
    private static final HatchTier[] FLUID_TIERS = MMCEUConfig.HatchConfig.FLUID_TIERS;
    private static final HatchTier[] ENERGY_TIERS = MMCEUConfig.HatchConfig.ENERGY_TIERS;
    private static final String[] CONTROL_TIERS = {"normal", "reinforced", "elite", "super", "ultimate"};
    private static final String[] PARALLEL_TIERS = {
        "normal", "reinforced", "elite", "super", "ultimate", "tier_8", "tier_32", "tier_128", "tier_512", "tier_2048"
    };
    private static final Map<String, String> GODULAR_HATCHES = new HashMap<>();
    private static final Map<String, String> ADDONS_HATCHES = new HashMap<>();
    private static final Map<String, String> WHIMCRAFT_HATCHES = new HashMap<>();
    private static final Map<String, String> COMPLEMENT_HATCHES = new HashMap<>();
    private static final Map<String, String> GUGU_SINGLE_HATCHES = new HashMap<>();
    private static final Map<String, String[]> GUGU_VARIANT_HATCHES = new HashMap<>();
    private static final Map<String, String[]> MMCEU_MULTI_ALIASES = new HashMap<>();
    private static final Map<String, TieredFamily> TIERED_FAMILIES = new HashMap<>();
    private static final Map<String, String> CONTROL_FAMILIES = new HashMap<>();
    private static final Map<String, String> SINGLE_BLOCKS = new HashMap<>();

    private static final class TieredFamily {
        final String prefix;
        final HatchTier[] tiers;

        TieredFamily(String prefix, HatchTier[] tiers) {
            this.prefix = prefix;
            this.tiers = tiers;
        }
    }

    static {
        TIERED_FAMILIES.put("blockinputbus", new TieredFamily("item_input_", ITEM_TIERS));
        TIERED_FAMILIES.put("blockoutputbus", new TieredFamily("item_output_", ITEM_TIERS));
        TIERED_FAMILIES.put("blockfluidinputhatch", new TieredFamily("fluid_input_", FLUID_TIERS));
        TIERED_FAMILIES.put("blockfluidoutputhatch", new TieredFamily("fluid_output_", FLUID_TIERS));
        TIERED_FAMILIES.put("blockgasinputhatch", new TieredFamily("fluid_input_", FLUID_TIERS));
        TIERED_FAMILIES.put("blockgasoutputhatch", new TieredFamily("fluid_output_", FLUID_TIERS));
        TIERED_FAMILIES.put("blockenergyinputhatch", new TieredFamily("energy_input_", ENERGY_TIERS));
        TIERED_FAMILIES.put("blockenergyoutputhatch", new TieredFamily("energy_output_", ENERGY_TIERS));

        CONTROL_FAMILIES.put("blockparallelcontroller", "parallel_controller_");
        CONTROL_FAMILIES.put("blockupgradebus", "upgrade_bus_");

        for (int i = 0; i < 5; i++) {
            SINGLE_BLOCKS.put("blockparallelcontroller_whimcraft_" + i, "parallel_controller_" + PARALLEL_TIERS[5 + i]);
        }
        GODULAR_HATCHES.put("maintenance_hatch", "maintenance_hatch");
        GODULAR_HATCHES.put("auto_maintenance_hatch", "auto_maintenance_hatch");
        GODULAR_HATCHES.put("muffler_hatch", "muffler_hatch_small");
        for (String tier : new String[] {"medium", "large", "huge", "me"}) {
            GODULAR_HATCHES.put(tier + "_muffler_hatch", "muffler_hatch_" + tier);
        }

        ADDONS_HATCHES.put("blockbiomeproviderinput", "biome_input");
        ADDONS_HATCHES.put("blockdimensionproviderinput", "dimension_input");
        ADDONS_HATCHES.put("blocklaserinput", "laser_input");
        ADDONS_HATCHES.put("blockpotentialenergyproviderinput", "potential_energy_input");
        ADDONS_HATCHES.put("blockpotentialenergyprovideroutput", "potential_energy_output");
        ADDONS_HATCHES.put("blockdragonbreathinput", "dragon_breath_input");
        ADDONS_HATCHES.put("blockmeteorprovideroutput", "meteor_output");
        ADDONS_HATCHES.put("blockradiationproviderinput", "radiation_input");
        ADDONS_HATCHES.put("blockradiationprovideroutput", "radiation_output");
        ADDONS_HATCHES.put("blockscrubberproviderinput", "scrubber_input");
        ADDONS_HATCHES.put("blockvisproviderinput", "vis_input");
        ADDONS_HATCHES.put("blockvisprovideroutput", "vis_output");
        ADDONS_HATCHES.put("blockfluxproviderinput", "flux_input");
        ADDONS_HATCHES.put("blockfluxprovideroutput", "flux_output");
        ADDONS_HATCHES.put("blockwillmultichunkproviderinput", "will_input");
        ADDONS_HATCHES.put("blockwillmultichunkprovideroutput", "will_output");
        ADDONS_HATCHES.put("blockmeessentiainputbus", "me_aspect_input");
        ADDONS_HATCHES.put("blockmeessentiaoutputbus", "me_aspect_output");

        WHIMCRAFT_HATCHES.put("blockmeaspectinputbus", "me_aspect_input");
        WHIMCRAFT_HATCHES.put("blockmeaspectinputbusmmce", "me_aspect_input");
        WHIMCRAFT_HATCHES.put("blockmeaspectoutputbus", "me_aspect_output");
        WHIMCRAFT_HATCHES.put("blockmeaspectoutputbusmmce", "me_aspect_output");

        COMPLEMENT_HATCHES.put("configurable_biome_provider", "configurable_biome_input");
        COMPLEMENT_HATCHES.put("configurable_dimension_provider", "configurable_dimension_input");
        COMPLEMENT_HATCHES.put("season_detector_hatch", "season_input");

        GUGU_SINGLE_HATCHES.put("environmenthatch", "environment_hatch");
        GUGU_SINGLE_HATCHES.put("aurainputhatch", "aura_input");
        GUGU_SINGLE_HATCHES.put("auraoutputhatch", "aura_output");
        GUGU_VARIANT_HATCHES.put("sparkmanahatch", new String[] {"mana_input", "mana_output"});
        GUGU_VARIANT_HATCHES.put("aspecthatch", new String[] {"aspect_input", "aspect_output"});
        GUGU_VARIANT_HATCHES.put(
                "starlightinputhatch",
                new String[] {"starlight_input_basic", "starlight_input_trait", "starlight_input_brilliant"});
        GUGU_VARIANT_HATCHES.put("emberinputhatch", new String[] {
            "ember_input_tiny",
            "ember_input_small",
            "ember_input_medium",
            "ember_input_reinforced",
            "ember_input_big",
            "ember_input_huge",
            "ember_input_ludicrous",
            "ember_input_extreme"
        });

        SINGLE_BLOCKS.put("blockparallelequalizerhatch", "parallel_equalizer_hatch");
        SINGLE_BLOCKS.put("blocksmartinterface", "smart_interface");
        SINGLE_BLOCKS.put("blockmeiteminputbus", "me_item_input");
        SINGLE_BLOCKS.put("blockmeitemoutputbus", "me_item_output");
        SINGLE_BLOCKS.put("blockmefluidinputbus", "me_fluid_input");
        SINGLE_BLOCKS.put("blockmefluidoutputbus", "me_fluid_output");
        SINGLE_BLOCKS.put("blockmegasinputbus", "me_gas_input");
        SINGLE_BLOCKS.put("blockmegasoutputbus", "me_gas_output");
        SINGLE_BLOCKS.put("blockmepatternprovider", "me_pattern_provider");
        SINGLE_BLOCKS.put("blockmepatternmirrorimage", "me_pattern_mirror_image");
        SINGLE_BLOCKS.put("blockaspectproviderinput", "aspect_input");
        SINGLE_BLOCKS.put("blockaspectprovideroutput", "aspect_output");
        SINGLE_BLOCKS.put("blockauraproviderinput", "aura_input");
        SINGLE_BLOCKS.put("blockauraprovideroutput", "aura_output");
        SINGLE_BLOCKS.put("blockimpetusproviderinput", "impetus_input");
        SINGLE_BLOCKS.put("blockimpetusprovideroutput", "impetus_output");
        SINGLE_BLOCKS.put("blocklifeessenceproviderinput", "life_essence_input");
        SINGLE_BLOCKS.put("blocklifeessenceprovideroutput", "life_essence_output");
        SINGLE_BLOCKS.put("blockmanaproviderinput", "mana_input");
        SINGLE_BLOCKS.put("blockmanaprovideroutput", "mana_output");
        SINGLE_BLOCKS.put("blockwillproviderinput", "will_input");
        SINGLE_BLOCKS.put("blockwillprovideroutput", "will_output");
        SINGLE_BLOCKS.putAll(ADDONS_HATCHES);
        SINGLE_BLOCKS.putAll(WHIMCRAFT_HATCHES);
        SINGLE_BLOCKS.putAll(COMPLEMENT_HATCHES);
        SINGLE_BLOCKS.putAll(GUGU_SINGLE_HATCHES);

        String[] starlightTiers =
                new String[] {"starlight_input_basic", "starlight_input_trait", "starlight_input_brilliant"};
        MMCEU_MULTI_ALIASES.put("blockstarlightproviderinput", starlightTiers);
        MMCEU_MULTI_ALIASES.put("starlight_input", starlightTiers);
        MMCEU_MULTI_ALIASES.put("blockconstellationprovider", starlightTiers);
        MMCEU_MULTI_ALIASES.put("constellation_input", starlightTiers);
    }

    private LegacyBlockAliases() {}

    public static List<ResourceLocation> resolveTargetIds(ResourceLocation id, int meta) {
        id = NamespaceAliases.normalize(id);
        String namespace = id.getNamespace().toLowerCase(Locale.ROOT);
        String rawPath = id.getPath().toLowerCase(Locale.ROOT);
        if ("godular_tachinery".equals(namespace) && GODULAR_HATCHES.containsKey(rawPath)) {
            return Collections.singletonList(new ResourceLocation("mmceu", GODULAR_HATCHES.get(rawPath)));
        }
        if ("modularmachineryaddons".equals(namespace) && ADDONS_HATCHES.containsKey(rawPath)) {
            return Collections.singletonList(new ResourceLocation("mmceu", ADDONS_HATCHES.get(rawPath)));
        }
        if ("whimcraft".equals(namespace) && WHIMCRAFT_HATCHES.containsKey(rawPath)) {
            return Collections.singletonList(new ResourceLocation("mmceu", WHIMCRAFT_HATCHES.get(rawPath)));
        }
        if ("mmce_complement".equals(namespace) && COMPLEMENT_HATCHES.containsKey(rawPath)) {
            return Collections.singletonList(new ResourceLocation("mmceu", COMPLEMENT_HATCHES.get(rawPath)));
        }
        if ("gugu-utils".equals(namespace)) {
            if (GUGU_SINGLE_HATCHES.containsKey(rawPath)) {
                return Collections.singletonList(new ResourceLocation("mmceu", GUGU_SINGLE_HATCHES.get(rawPath)));
            }
            if (GUGU_VARIANT_HATCHES.containsKey(rawPath)) {
                return resolveVariantIds(GUGU_VARIANT_HATCHES.get(rawPath), meta);
            }
        }
        if (!"mmceu".equals(namespace)) {
            return Collections.emptyList();
        }
        if (MMCEU_MULTI_ALIASES.containsKey(rawPath)) {
            return resolveVariantIds(MMCEU_MULTI_ALIASES.get(rawPath), meta);
        }
        if (GUGU_VARIANT_HATCHES.containsKey(rawPath)) {
            return resolveVariantIds(GUGU_VARIANT_HATCHES.get(rawPath), meta);
        }
        String controlPrefix = CONTROL_FAMILIES.get(rawPath);
        if (controlPrefix != null) {
            String[] tiers = "blockparallelcontroller".equals(rawPath) ? PARALLEL_TIERS : CONTROL_TIERS;
            if (meta >= 0) {
                int clamped = Math.min(meta, tiers.length - 1);
                return Collections.singletonList(new ResourceLocation("mmceu", controlPrefix + tiers[clamped]));
            }
            List<ResourceLocation> all = new ArrayList<>(tiers.length);
            for (String tier : tiers) {
                all.add(new ResourceLocation("mmceu", controlPrefix + tier));
            }
            return all;
        }
        String single = SINGLE_BLOCKS.get(rawPath);
        if (single != null) {
            return Collections.singletonList(new ResourceLocation("mmceu", single));
        }
        TieredFamily family = TIERED_FAMILIES.get(rawPath);
        if (family != null) {
            if (meta >= 0) {
                int clamped = Math.min(meta, family.tiers.length - 1);
                return Collections.singletonList(
                        new ResourceLocation("mmceu", family.prefix + family.tiers[clamped].getName()));
            }
            List<ResourceLocation> all = new ArrayList<>(family.tiers.length);
            for (HatchTier tier : family.tiers) {
                all.add(new ResourceLocation("mmceu", family.prefix + tier.getName()));
            }
            return all;
        }
        return Collections.emptyList();
    }

    private static List<ResourceLocation> resolveVariantIds(String[] targets, int meta) {
        if (meta >= 0) {
            int clamped = Math.min(meta, targets.length - 1);
            return Collections.singletonList(new ResourceLocation("mmceu", targets[clamped]));
        }
        List<ResourceLocation> all = new ArrayList<>(targets.length);
        for (String name : targets) {
            all.add(new ResourceLocation("mmceu", name));
        }
        return all;
    }

    public static List<Block> resolveBlocks(ResourceLocation id, int meta) {
        id = NamespaceAliases.normalize(id);
        String namespace = id.getNamespace().toLowerCase(Locale.ROOT);
        if (!"mmceu".equals(namespace)) {
            List<ResourceLocation> targets = resolveTargetIds(id, meta);
            if (!targets.isEmpty()) {
                return lookupBlocks(targets);
            }
            return Block.REGISTRY.containsKey(id)
                    ? Collections.singletonList(Block.REGISTRY.getObject(id))
                    : Collections.emptyList();
        }
        if (Block.REGISTRY.containsKey(id)) {
            return Collections.singletonList(Block.REGISTRY.getObject(id));
        }
        return lookupBlocks(resolveTargetIds(id, meta));
    }

    private static List<Block> lookupBlocks(List<ResourceLocation> targets) {
        if (targets.isEmpty()) {
            return Collections.emptyList();
        }
        if (targets.size() == 1) {
            ResourceLocation target = targets.get(0);
            return Block.REGISTRY.containsKey(target)
                    ? Collections.singletonList(Block.REGISTRY.getObject(target))
                    : Collections.emptyList();
        }
        List<Block> all = new ArrayList<>(targets.size());
        for (ResourceLocation target : targets) {
            if (Block.REGISTRY.containsKey(target)) {
                all.add(Block.REGISTRY.getObject(target));
            }
        }
        return all;
    }

    public static boolean isLegacyBlockId(ResourceLocation id) {
        id = NamespaceAliases.normalize(id);
        String namespace = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if ("godular_tachinery".equals(namespace)) {
            return GODULAR_HATCHES.containsKey(path);
        }
        if ("modularmachineryaddons".equals(namespace)) {
            return ADDONS_HATCHES.containsKey(path);
        }
        if ("whimcraft".equals(namespace)) {
            return WHIMCRAFT_HATCHES.containsKey(path);
        }
        if ("mmce_complement".equals(namespace)) {
            return COMPLEMENT_HATCHES.containsKey(path);
        }
        if ("gugu-utils".equals(namespace)) {
            return GUGU_SINGLE_HATCHES.containsKey(path) || GUGU_VARIANT_HATCHES.containsKey(path);
        }
        if (!"mmceu".equals(namespace)) {
            return false;
        }
        return TIERED_FAMILIES.containsKey(path)
                || CONTROL_FAMILIES.containsKey(path)
                || SINGLE_BLOCKS.containsKey(path)
                || MMCEU_MULTI_ALIASES.containsKey(path)
                || GUGU_VARIANT_HATCHES.containsKey(path);
    }

    public static boolean containsHatch(BlockMatcher matcher) {
        if (matcher == null) {
            return false;
        }
        for (IBlockState state : matcher.variants()) {
            if (state.getBlock() instanceof BlockHatch) {
                return true;
            }
        }
        return false;
    }
}
