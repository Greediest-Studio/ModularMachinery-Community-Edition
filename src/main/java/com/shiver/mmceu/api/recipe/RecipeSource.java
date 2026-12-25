package com.shiver.mmceu.api.recipe;

import java.util.Collection;
import net.minecraft.util.ResourceLocation;

public interface RecipeSource<RAW> {
    ResourceLocation id();

    Collection<RAW> rawRecipes();

    void extract(RAW raw, PrototypeBuilder out);
}
