package com.shiver.mmceu.mixin.jei;

import com.shiver.mmceu.client.jei.StructurePreviewWrapper;
import java.util.List;
import mezz.jei.api.recipe.IRecipeWrapper;
import mezz.jei.gui.recipes.RecipeLayout;
import mezz.jei.gui.recipes.RecipesGui;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RecipesGui.class)
public class MixinRecipesGui extends GuiScreen {
    @Shadow(remap = false)
    @Final
    private List<RecipeLayout> recipeLayouts;

    @Inject(method = "handleMouseInput", at = @At("HEAD"), cancellable = true)
    private void mmceu$mouse(CallbackInfo ci) {
        int wheel = Mouse.getEventDWheel();
        boolean release = Mouse.getEventButton() >= 0 && !Mouse.getEventButtonState();
        if (mc == null || (!release && wheel == 0)) {
            return;
        }
        int x = Mouse.getEventX() * width / mc.displayWidth;
        int y = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        for (RecipeLayout layout : recipeLayouts) {
            if (((AccessorRecipeLayout) layout).getRecipeWrapper() instanceof StructurePreviewWrapper preview
                    && preview.input(x, y, wheel, release)) {
                ci.cancel();
                return;
            }
        }
    }

    @Inject(method = "keyTyped", at = @At("HEAD"), cancellable = true)
    private void mmceu$key(char ch, int code, CallbackInfo ci) {
        for (RecipeLayout layout : recipeLayouts) {
            if (((AccessorRecipeLayout) layout).getRecipeWrapper() instanceof StructurePreviewWrapper preview
                    && preview.key(ch, code)) {
                ci.cancel();
                return;
            }
        }
    }

    @Mixin(value = RecipeLayout.class, remap = false)
    public interface AccessorRecipeLayout {
        @Accessor
        IRecipeWrapper getRecipeWrapper();
    }
}
