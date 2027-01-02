package com.shiver.mmceu.compat.iceandfire;

import java.util.Locale;
import net.minecraft.util.IStringSerializable;

public enum DragonBreathType implements IStringSerializable {
    EMPTY,
    ICE,
    FIRE,
    LIGHTNING;

    @Override
    public String getName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static DragonBreathType parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return EMPTY;
        }
        try {
            return DragonBreathType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return EMPTY;
        }
    }
}
