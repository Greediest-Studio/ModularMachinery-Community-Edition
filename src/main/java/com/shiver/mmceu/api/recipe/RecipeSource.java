package com.shiver.mmceu.api.recipe;

import net.minecraft.util.ResourceLocation;

import java.util.Collection;

/** Read only during registry construction. Never retain the output builder. */
public interface RecipeSource<RAW> {
    ResourceLocation id();
    Collection<RAW> rawRecipes();
    void extract(RAW raw, PrototypeBuilder out);
}
