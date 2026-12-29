package com.shiver.mmceu.client.renderer;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import java.util.Locale;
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

    private HatchModelMapper() {}

    public static ModelBinding resolve(HatchSpec spec) {
        HatchSpec.ModelSpec custom = spec.modelSpec();
        if (custom != null) {
            return new ModelBinding(custom.blockStatePath, custom.variant, custom.itemModelPath);
        }

        String path = NamespaceAliases.normalize(spec.id()).getPath().toLowerCase(Locale.ROOT);
        if (path.startsWith("item_input_")) {
            return itemBus(true, spec.tier());
        }
        if (path.startsWith("item_output_")) {
            return itemBus(false, spec.tier());
        }
        if (path.startsWith("fluid_input_")) {
            return fluidHatch(true, spec.tier());
        }
        if (path.startsWith("fluid_output_")) {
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
            case LUDICROUS, VACUUM, ULTIMATE -> "ludicrous";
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
            case VACUUM, ULTIMATE -> "vacuum";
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
            case VACUUM, ULTIMATE -> "ultimate";
        };
    }
}
