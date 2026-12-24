package com.shiver.mmceu.recipe.condition;

import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeCondition;

public final class DimensionCondition implements RecipeCondition {
    private final int dimension;

    public DimensionCondition(int dimension) {
        this.dimension = dimension;
    }

    @Override public boolean test(ConditionContext c) {
        return c.dimension() == dimension;
    }

    @Override public String parameters() { return Integer.toString(dimension); }
    @Override public String failureKey() { return "mmceu.condition.dimension"; }
}
