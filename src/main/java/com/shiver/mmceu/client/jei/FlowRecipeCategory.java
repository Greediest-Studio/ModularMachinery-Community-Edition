package com.shiver.mmceu.client.jei;

import mezz.jei.api.gui.IDrawable;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.recipe.IRecipeCategory;

public final class FlowRecipeCategory implements IRecipeCategory<FlowRecipeWrapper> {
    static final String UID = "mmceu.flow";
    private final IDrawable background;

    FlowRecipeCategory(IDrawable background) { this.background = background; }
    @Override public String getUid() { return UID; }
    @Override public String getTitle() { return "MMCEU 机器配方"; }
    @Override public String getModName() { return "MMCEU"; }
    @Override public IDrawable getBackground() { return background; }
    @Override public void setRecipe(IRecipeLayout layout, FlowRecipeWrapper wrapper, IIngredients ingredients) {
        // The wrapper owns paging. JEI indexes the complete ingredient lists across all pages.
        wrapper.reset();
    }
}
