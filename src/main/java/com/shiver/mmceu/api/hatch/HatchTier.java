package com.shiver.mmceu.api.hatch;

import java.util.Locale;

public enum HatchTier {
    TINY(0xA49B91), SMALL(0xB78B54), NORMAL(0xD5D5D5), REINFORCED(0x7D8C9C),
    BIG(0xE4BD4C), HUGE(0x70CCAE), LUDICROUS(0x67ACDC), ULTIMATE(0xBB81F3),
    INSANE(0xE06976), CUSTOM(0xFFFFFF);

    private final int color;

    HatchTier(int color) { this.color = color; }

    public String getName() { return name().toLowerCase(Locale.ROOT); }
    public int level() { return ordinal(); }
    public int defaultColor() { return color; }
}
