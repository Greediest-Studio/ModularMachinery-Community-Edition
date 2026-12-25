package com.shiver.mmceu.api.recipe;

public interface RecipeCondition {
    boolean test(ConditionContext context);

    String failureKey();

    default String parameters() {
        return "";
    }
}
