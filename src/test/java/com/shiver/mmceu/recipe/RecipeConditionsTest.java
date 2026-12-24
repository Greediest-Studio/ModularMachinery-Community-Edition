package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.recipe.condition.*;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;

import static org.junit.Assert.*;

public class RecipeConditionsTest {
    private final ConditionContext context = new ConditionContext() {
        @Override public int dimension() { return -1; }
        @Override public ResourceLocation biome() { return new ResourceLocation("minecraft:hell"); }
        @Override public long worldTime() { return 47000; }
        @Override public int altitude() { return 60; }
        @Override public boolean thundering() { return true; }
        @Override public String customData(String key) { return "stage".equals(key) ? "hot" : null; }
    };

    @Test public void conditionsReportDistinctFailuresAndWrapAtMidnight() {
        RecipeCondition[] conditions = {new DimensionCondition(-1), new BiomeCondition(new ResourceLocation("minecraft:hell")),
                new TimeOfDayCondition(22000, 500), new AltitudeCondition(60, 70),
                new WeatherCondition(WeatherCondition.Weather.THUNDER), new CustomDataCondition("stage", "hot")};
        String[] keys = {"dimension", "biome", "time_of_day", "altitude", "weather", "custom_data"};
        ConditionContext miss = new ConditionContext() {
            @Override public long worldTime() { return 12000; }
        };
        for (int i = 0; i < conditions.length; i++) {
            assertTrue(conditions[i].test(context));
            assertFalse(conditions[i].test(miss));
            assertEquals("mmceu.condition." + keys[i], conditions[i].failureKey());
        }
        assertTrue(conditions[2].test(ConditionContext.EMPTY));
        assertTrue(new WeatherCondition(WeatherCondition.Weather.RAIN).test(new ConditionContext() {
            @Override public boolean raining() { return true; }
        }));
    }
}
