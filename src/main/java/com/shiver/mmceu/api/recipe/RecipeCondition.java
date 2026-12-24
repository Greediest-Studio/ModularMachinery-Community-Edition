package com.shiver.mmceu.api.recipe;

public interface RecipeCondition {
    boolean test(ConditionContext context);
    String failureKey();
    /** Stable diagnostic value, independent of client localization. */
    default String parameters() { return ""; }
}
