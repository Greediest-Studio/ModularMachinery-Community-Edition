package com.shiver.mmceu.recipe.condition;

import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeCondition;

public final class TimeOfDayCondition implements RecipeCondition {
    private final int start;
    private final int end;

    public TimeOfDayCondition(int start, int end) {
        if (start < 0 || start >= 24000 || end < 0 || end >= 24000) throw new IllegalArgumentException("Invalid time");
        this.start = start;
        this.end = end;
    }

    @Override public boolean test(ConditionContext c) {
        int t = (int) Math.floorMod(c.worldTime(), 24000L);
        return start <= end ? t >= start && t <= end : t >= start || t <= end;
    }

    @Override public String parameters() { return start + ".." + end; }
    @Override public String failureKey() { return "mmceu.condition.time_of_day"; }
}
