package com.shiver.mmceu.api.recipe;

import java.util.Objects;

public final class SmartInterfaceRequirement {
    public static final String DEFAULT_FAILURE = "craftcheck.failure.interface.number.notequal";
    public final String type;
    public final float minValue, maxValue;

    public SmartInterfaceRequirement(String type, float minValue, float maxValue) {
        this.type = Objects.requireNonNull(type);
        if (type.isEmpty() || !(minValue <= maxValue)) {
            throw new IllegalArgumentException("Invalid smart interface range");
        }
        this.minValue = minValue;
        this.maxValue = maxValue;
    }

    public boolean accepts(float value) {
        return value >= minValue && value <= maxValue;
    }
}
