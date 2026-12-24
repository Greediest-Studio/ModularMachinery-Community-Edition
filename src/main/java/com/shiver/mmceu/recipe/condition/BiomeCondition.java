package com.shiver.mmceu.recipe.condition;

import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import net.minecraft.util.ResourceLocation;

public final class BiomeCondition implements RecipeCondition {
    private final ResourceLocation biome;

    public BiomeCondition(ResourceLocation biome) {
        this.biome = java.util.Objects.requireNonNull(biome);
    }

    @Override public boolean test(ConditionContext c) {
        return biome.equals(c.biome());
    }

    @Override public String parameters() { return biome.toString(); }
    @Override public String failureKey() { return "mmceu.condition.biome"; }
}
