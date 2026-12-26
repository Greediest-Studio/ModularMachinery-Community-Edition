package com.shiver.mmceu.api.recipe;

import net.minecraft.util.ResourceLocation;

public interface PrototypeBuilder {
    PrototypeBuilder recipeId(ResourceLocation id);

    PrototypeBuilder sourceMod(String mod);

    PrototypeBuilder duration(int ticks);

    PrototypeBuilder energyTotal(long amount);

    PrototypeBuilder energyPerTick(long amount);

    PrototypeBuilder add(RecipeRequirement<?, ?, ?> requirement);

    default void secondary(RecipeRequirement<?, ?, ?> requirement, double chance) {
        add(requirement);
    }

    void skip();
}
