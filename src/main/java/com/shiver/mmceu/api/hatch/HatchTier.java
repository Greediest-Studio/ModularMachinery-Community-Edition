package com.shiver.mmceu.api.hatch;

import java.util.Locale;

public enum HatchTier {
    TINY(0xFFFFFF),
    SMALL(0xFFFFFF),
    NORMAL(0xFFFFFF),
    REINFORCED(0xFFFFFF),
    BIG(0xFFFFFF),
    HUGE(0xFFFFFF),
    LUDICROUS(0xFFFFFF),
    VACUUM(0xFFFFFF),
    ULTIMATE(0xFFFFFF),
    CUSTOM(0xFFFFFF);

    private final int color;

    HatchTier(int color) {
        this.color = color;
    }

    public String getName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public int level() {
        return ordinal();
    }

    public int defaultColor() {
        return color;
    }
}
