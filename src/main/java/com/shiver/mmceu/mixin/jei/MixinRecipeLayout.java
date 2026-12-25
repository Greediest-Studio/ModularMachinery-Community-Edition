package com.shiver.mmceu.mixin.jei;

import com.shiver.mmceu.client.jei.StructurePreviewWrapper;
import mezz.jei.api.recipe.IRecipeWrapper;
import mezz.jei.gui.recipes.RecipeLayout;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RecipeLayout.class, remap = false)
public abstract class MixinRecipeLayout {
    @Shadow
    @Final
    private IRecipeWrapper recipeWrapper;

    @Shadow
    private int posX;

    @Shadow
    private int posY;

    @Inject(method = "drawRecipe", at = @At("HEAD"))
    private void mmceu$position(Minecraft mc, int x, int y, CallbackInfo ci) {
        if (recipeWrapper instanceof StructurePreviewWrapper preview) {
            preview.position(posX, posY);
        }
    }
}
