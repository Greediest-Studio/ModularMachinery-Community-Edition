package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import javax.annotation.Nullable;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;

public interface JeiResourceAdapter<T> {
    /** ResourceType.id() handled by this adapter (e.g. mmceu:mana). */
    ResourceLocation resourceId();

    /** Returns null for self-drawn non-JEI-ingredient slots (e.g. Energy). */
    @Nullable
    Class<T> ingredientClass();

    SlotLayout layout();

    @Nullable
    RecipeJeiEntry<T> createEntry(RecipeRequirement<?, ?, ?> req);

    default void registerIngredient(IModIngredientRegistration registry) {}

    @Nullable
    @SuppressWarnings("deprecation")
    default IIngredientRenderer<T> rendererFor(@Nullable RecipeJeiEntry<T> entry) {
        Class<T> clazz = ingredientClass();
        if (clazz == null || FlowJeiPlugin.ingredientRegistry == null) {
            return null;
        }
        return FlowJeiPlugin.ingredientRegistry.getIngredientRenderer(clazz);
    }

    /** Per-frame dynamic drawing hook (e.g. Energy bar foreground). */
    default void drawDynamic(Minecraft mc, SlotLayout.Placed slot, CompiledRecipe recipe, HatchRole role) {}
}
