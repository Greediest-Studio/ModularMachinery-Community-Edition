package com.shiver.mmceu.recipe.condition;

import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeCondition;

public final class WeatherCondition implements RecipeCondition {
    public enum Weather { CLEAR, RAIN, THUNDER }
    private final Weather weather;

    public WeatherCondition(Weather weather) {
        this.weather = java.util.Objects.requireNonNull(weather);
    }

    @Override public boolean test(ConditionContext c) {
        return weather == (c.thundering() ? Weather.THUNDER : c.raining() ? Weather.RAIN : Weather.CLEAR);
    }

    @Override public String parameters() { return weather.name(); }
    @Override public String failureKey() { return "mmceu.condition.weather"; }
}
