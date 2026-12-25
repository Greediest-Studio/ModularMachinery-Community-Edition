package com.shiver.mmceu.client.jei;

import mezz.jei.api.gui.IDrawable;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.recipe.IRecipeCategory;
import net.minecraft.client.resources.I18n;

final class StructurePreviewCategory implements IRecipeCategory<StructurePreviewWrapper> {
    static final String UID = "mmceu.structure";
    private final IDrawable background;
    StructurePreviewCategory(IDrawable background) { this.background = background; }
    @Override public String getUid() { return UID; }
    @Override public String getTitle() { return I18n.format("jei.category.mmceu.preview"); }
    @Override public String getModName() { return "MMCEU"; }
    @Override public IDrawable getBackground() { return background; }
    @Override public void setRecipe(IRecipeLayout layout, StructurePreviewWrapper wrapper, IIngredients ingredients) {
        // The interactive structure preview panel owns its slots, rotation, layer selection and tooltips.
    }
}
