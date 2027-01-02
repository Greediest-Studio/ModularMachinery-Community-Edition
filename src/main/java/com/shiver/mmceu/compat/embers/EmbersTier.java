package com.shiver.mmceu.compat.embers;

import java.util.Locale;

public enum EmbersTier {
    TINY(400),
    SMALL(800),
    MEDIUM(1600),
    REINFORCED(3200),
    BIG(6400),
    HUGE(9600),
    LUDICROUS(12800),
    EXTREME(16000);

    public final int maxStorage;

    EmbersTier(int maxStorage) {
        this.maxStorage = maxStorage;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String hatchId() {
        return "ember_input_" + key();
    }

    public String modelName() {
        return "emberinputhatch_" + key();
    }

    public boolean acceptsVolatile() {
        return maxStorage >= 3200;
    }

    public static EmbersTier minimumFor(double ember) {
        for (EmbersTier tier : values()) {
            if (tier.maxStorage >= ember) {
                return tier;
            }
        }
        return EXTREME;
    }
}
