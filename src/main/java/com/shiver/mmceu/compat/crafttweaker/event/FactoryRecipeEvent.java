package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.FactoryRecipeThread;
import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;

@ZenRegister
@ZenClass("mods.modularmachinery.FactoryRecipeEvent")
public class FactoryRecipeEvent extends RecipeEvent {
    protected final FactoryRecipeThread recipeThread;

    public FactoryRecipeEvent(FactoryRecipeThread recipeThread, IMachineController controller) {
        super(controller, recipeThread);
        this.recipeThread = recipeThread;
    }

    @ZenGetter("factoryRecipeThread")
    public FactoryRecipeThread getFactoryRecipeThread() {
        return recipeThread;
    }
}
