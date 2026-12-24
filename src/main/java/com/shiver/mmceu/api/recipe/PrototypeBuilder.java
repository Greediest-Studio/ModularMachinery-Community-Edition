package com.shiver.mmceu.api.recipe;

import net.minecraft.util.ResourceLocation;

/** Energy is declared either as an exact batch cost or as a rate paid every tick. */
public interface PrototypeBuilder {
    PrototypeBuilder recipeId(ResourceLocation id);
    PrototypeBuilder sourceMod(String mod);
    PrototypeBuilder duration(int ticks);
    PrototypeBuilder energyTotal(long amount);
    PrototypeBuilder energyPerTick(long amount);
    PrototypeBuilder add(RecipeRequirement<?, ?, ?> requirement);
    void skip();
}
