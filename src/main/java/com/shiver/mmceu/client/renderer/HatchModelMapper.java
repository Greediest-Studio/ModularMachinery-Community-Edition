package com.shiver.mmceu.client.renderer;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;

public final class HatchModelMapper {
    public static final class ModelBinding {
        public final ModelResourceLocation blockState;
        public final ModelResourceLocation itemModel;

        public ModelBinding(String blockStatePath, String variant, String itemModelPath) {
            this.blockState = new ModelResourceLocation("mmceu:" + blockStatePath, variant);
            this.itemModel = new ModelResourceLocation("mmceu:" + itemModelPath, "inventory");
        }
    }

    private static final Map<String, ModelBinding> EXACT = new HashMap<>();

    static {
        EXACT.put(
                "parallel_controller",
                new ModelBinding("blockparallelcontroller", "type=normal", "blockparallelcontroller_normal"));
        EXACT.put(
                "parallel_controller_normal",
                new ModelBinding("blockparallelcontroller", "type=normal", "blockparallelcontroller_normal"));
        EXACT.put(
                "parallel_controller_reinforced",
                new ModelBinding("blockparallelcontroller", "type=reinforced", "blockparallelcontroller_reinforced"));
        EXACT.put(
                "parallel_controller_elite",
                new ModelBinding("blockparallelcontroller", "type=elite", "blockparallelcontroller_elite"));
        EXACT.put(
                "parallel_controller_super",
                new ModelBinding("blockparallelcontroller", "type=super", "blockparallelcontroller_super"));
        EXACT.put(
                "parallel_controller_ultimate",
                new ModelBinding("blockparallelcontroller", "type=ultimate", "blockparallelcontroller_ultimate"));
        EXACT.put(
                "parallel_equalizer_hatch",
                new ModelBinding("parallel_equalizer_hatch", "normal", "parallel_equalizer_hatch"));
        EXACT.put("upgrade_bus", new ModelBinding("blockupgradebus", "type=normal", "blockupgradebus_normal"));
        EXACT.put("upgrade_bus_normal", new ModelBinding("blockupgradebus", "type=normal", "blockupgradebus_normal"));
        EXACT.put(
                "upgrade_bus_reinforced",
                new ModelBinding("blockupgradebus", "type=reinforced", "blockupgradebus_reinforced"));
        EXACT.put("upgrade_bus_elite", new ModelBinding("blockupgradebus", "type=elite", "blockupgradebus_elite"));
        EXACT.put("upgrade_bus_super", new ModelBinding("blockupgradebus", "type=super", "blockupgradebus_super"));
        EXACT.put(
                "upgrade_bus_ultimate",
                new ModelBinding("blockupgradebus", "type=ultimate", "blockupgradebus_ultimate"));
        EXACT.put(
                "smart_interface",
                new ModelBinding("blocksmartinterface", "type=number", "blocksmartinterface_number"));
        EXACT.put(
                "smart_interface_string",
                new ModelBinding("blocksmartinterface", "type=string", "blocksmartinterface_string"));
        EXACT.put("group_input", new ModelBinding("blockinputbus", "size=reinforced", "blockinputbus_reinforced"));

        EXACT.put("me_item_input", new ModelBinding("blockmeiteminputbus", "normal", "blockmeiteminputbus"));
        EXACT.put("me_item_output", new ModelBinding("blockmeitemoutputbus", "normal", "blockmeitemoutputbus"));
        EXACT.put("me_fluid_input", new ModelBinding("blockmefluidinputbus", "normal", "blockmefluidinputbus"));
        EXACT.put("me_fluid_output", new ModelBinding("blockmefluidoutputbus", "normal", "blockmefluidoutputbus"));
        EXACT.put("me_gas_input", new ModelBinding("blockmegasinputbus", "normal", "blockmegasinputbus"));
        EXACT.put("me_gas_output", new ModelBinding("blockmegasoutputbus", "normal", "blockmegasoutputbus"));
        EXACT.put(
                "me_pattern_provider", new ModelBinding("blockmepatternprovider", "normal", "blockmepatternprovider"));
        EXACT.put(
                "me_pattern_mirror_image",
                new ModelBinding("blockmepatternmirrorimage", "normal", "blockmepatternmirrorimage"));

        EXACT.put("aspect_input", new ModelBinding("blockaspectproviderinput", "normal", "blockaspectproviderinput"));
        EXACT.put(
                "aspect_output", new ModelBinding("blockaspectprovideroutput", "normal", "blockaspectprovideroutput"));
        EXACT.put("aura_input", new ModelBinding("blockauraproviderinput", "normal", "blockauraproviderinput"));
        EXACT.put("aura_output", new ModelBinding("blockauraprovideroutput", "normal", "blockauraprovideroutput"));
        EXACT.put(
                "constellation_input",
                new ModelBinding("blockconstellationprovider", "normal", "blockconstellationprovider"));
        EXACT.put("grid_power_input", new ModelBinding("blockgridproviderinput", "normal", "blockgridproviderinput"));
        EXACT.put(
                "grid_power_output", new ModelBinding("blockgridprovideroutput", "normal", "blockgridprovideroutput"));
        EXACT.put(
                "impetus_input", new ModelBinding("blockimpetusproviderinput", "normal", "blockimpetusproviderinput"));
        EXACT.put(
                "impetus_output",
                new ModelBinding("blockimpetusprovideroutput", "normal", "blockimpetusprovideroutput"));
        EXACT.put(
                "life_essence_input",
                new ModelBinding("blocklifeessenceproviderinput", "normal", "blocklifeessenceproviderinput"));
        EXACT.put(
                "life_essence_output",
                new ModelBinding("blocklifeessenceprovideroutput", "normal", "blocklifeessenceprovideroutput"));
        EXACT.put("mana_input", new ModelBinding("blockmanaproviderinput", "normal", "blockmanaproviderinput"));
        EXACT.put("mana_output", new ModelBinding("blockmanaprovideroutput", "normal", "blockmanaprovideroutput"));
        EXACT.put("rainbow_input", new ModelBinding("blockrainbowprovider", "normal", "blockrainbowprovider"));
        EXACT.put(
                "starlight_input",
                new ModelBinding("blockstarlightproviderinput", "normal", "blockstarlightproviderinput"));
        EXACT.put(
                "starlight_output",
                new ModelBinding("blockstarlightprovideroutput", "normal", "blockstarlightprovideroutput"));
        EXACT.put("will_input", new ModelBinding("blockwillproviderinput", "normal", "blockwillproviderinput"));
        EXACT.put("will_output", new ModelBinding("blockwillprovideroutput", "normal", "blockwillprovideroutput"));
    }

    private HatchModelMapper() {}

    public static ModelBinding resolve(HatchSpec spec) {
        String path = NamespaceAliases.normalize(spec.id()).getPath().toLowerCase(Locale.ROOT);
        ModelBinding exact = EXACT.get(path);
        if (exact != null) {
            return exact;
        }

        if (path.startsWith("item_input_")) {
            return itemBus(true, spec.tier());
        }
        if (path.startsWith("item_output_")) {
            return itemBus(false, spec.tier());
        }
        if (path.startsWith("fluid_input_") || path.startsWith("gas_input_")) {
            return fluidHatch(true, spec.tier());
        }
        if (path.startsWith("fluid_output_") || path.startsWith("gas_output_")) {
            return fluidHatch(false, spec.tier());
        }
        if (path.startsWith("energy_input_")) {
            return energyHatch(true, spec.tier());
        }
        if (path.startsWith("energy_output_")) {
            return energyHatch(false, spec.tier());
        }

        boolean input = spec.role() != HatchRole.OUTPUT;
        for (com.shiver.mmceu.api.resource.ResourceType<?, ?, ?> type : spec.resources()) {
            String res = type.id().getPath().toLowerCase(Locale.ROOT);
            if ("item".equals(res)) {
                return itemBus(input, spec.tier());
            }
            if ("fluid".equals(res) || "gas".equals(res)) {
                return fluidHatch(input, spec.tier());
            }
            if ("energy".equals(res)) {
                return energyHatch(input, spec.tier());
            }
        }
        return new ModelBinding("blockcasing", "casing=plain", "blockcasing_plain");
    }

    private static ModelBinding itemBus(boolean input, HatchTier tier) {
        String base = input ? "blockinputbus" : "blockoutputbus";
        String size = itemSizeName(tier);
        return new ModelBinding(base, "size=" + size, base + "_" + size);
    }

    private static ModelBinding fluidHatch(boolean input, HatchTier tier) {
        String base = input ? "blockfluidinputhatch" : "blockfluidoutputhatch";
        String size = fluidSizeName(tier);
        return new ModelBinding(base, "size=" + size, base + "_" + size);
    }

    private static ModelBinding energyHatch(boolean input, HatchTier tier) {
        String base = input ? "blockenergyinputhatch" : "blockenergyoutputhatch";
        String size = energySizeName(tier);
        return new ModelBinding(base, "size=" + size, base + "_" + size);
    }

    private static String itemSizeName(HatchTier tier) {
        return switch (tier) {
            case TINY -> "tiny";
            case SMALL -> "small";
            case NORMAL, CUSTOM -> "normal";
            case REINFORCED -> "reinforced";
            case BIG -> "big";
            case HUGE -> "huge";
            case LUDICROUS, ULTIMATE, INSANE -> "ludicrous";
        };
    }

    private static String fluidSizeName(HatchTier tier) {
        return switch (tier) {
            case TINY -> "tiny";
            case SMALL -> "small";
            case NORMAL, CUSTOM -> "normal";
            case REINFORCED -> "reinforced";
            case BIG -> "big";
            case HUGE -> "huge";
            case LUDICROUS -> "ludicrous";
            case ULTIMATE, INSANE -> "vacuum";
        };
    }

    private static String energySizeName(HatchTier tier) {
        return switch (tier) {
            case TINY -> "tiny";
            case SMALL -> "small";
            case NORMAL, CUSTOM -> "normal";
            case REINFORCED -> "reinforced";
            case BIG -> "big";
            case HUGE -> "huge";
            case LUDICROUS -> "ludicrous";
            case ULTIMATE, INSANE -> "ultimate";
        };
    }
}
