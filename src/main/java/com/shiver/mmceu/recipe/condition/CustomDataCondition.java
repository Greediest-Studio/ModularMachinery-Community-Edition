package com.shiver.mmceu.recipe.condition;

import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeCondition;

public final class CustomDataCondition implements RecipeCondition {
    private final String key;
    private final String value;

    public CustomDataCondition(String key, String value) {
        this.key = java.util.Objects.requireNonNull(key);
        this.value = java.util.Objects.requireNonNull(value);
    }

    @Override public boolean test(ConditionContext c) {
        return value.equals(c.customData(key));
    }

    @Override public String parameters() { return key + "=" + value; }
    @Override public String failureKey() { return "mmceu.condition.custom_data"; }
}
