package com.shiver.mmceu.recipe.condition;

import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeCondition;

public final class AltitudeCondition implements RecipeCondition {
    private final int min;
    private final int max;

    public AltitudeCondition(int min, int max) {
        if (max < min) throw new IllegalArgumentException("Invalid height range");
        this.min = min;
        this.max = max;
    }

    @Override public boolean test(ConditionContext c) {
        return c.altitude() >= min && c.altitude() <= max;
    }

    @Override public String parameters() { return min + ".." + max; }
    @Override public String failureKey() { return "mmceu.condition.altitude"; }
}
