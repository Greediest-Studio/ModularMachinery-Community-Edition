package com.shiver.mmceu.compat.magic.astralsorcery;

import java.util.Locale;

public enum StarlightTier {
    BASIC(2_000, 1),
    TRAIT(8_000, 3),
    BRILLIANT(32_000, 3);

    public final int maxStorage;
    public final int tooltipAltarMeta;

    StarlightTier(int maxStorage, int tooltipAltarMeta) {
        this.maxStorage = maxStorage;
        this.tooltipAltarMeta = tooltipAltarMeta;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String hatchId() {
        return "starlight_input_" + key();
    }

    public String modelName() {
        return "starlightinputhatch_" + key();
    }

    public static StarlightTier fromHatchPath(String path) {
        if (path != null) {
            String lower = path.toLowerCase(Locale.ROOT);
            if (lower.endsWith("_brilliant")) {
                return BRILLIANT;
            }
            if (lower.endsWith("_trait")) {
                return TRAIT;
            }
        }
        return BASIC;
    }
}
