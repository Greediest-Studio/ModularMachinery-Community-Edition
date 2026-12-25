package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.FactoryRecipeThread;
import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenSetter;

@ZenRegister
@ZenClass("mods.modularmachinery.FactoryRecipeFailureEvent")
public class FactoryRecipeFailureEvent extends FactoryRecipeEvent {
    private final String cause;
    private boolean destructRecipe;

    public FactoryRecipeFailureEvent(
            FactoryRecipeThread recipeThread, IMachineController controller, String cause, boolean destructRecipe) {
        super(recipeThread, controller);
        this.cause = cause;
        this.destructRecipe = destructRecipe;
    }

    @ZenGetter("cause")
    public String getCause() {
        return cause;
    }

    @ZenGetter("destructRecipe")
    public boolean isDestructRecipe() {
        return destructRecipe;
    }

    @ZenSetter("destructRecipe")
    public void setDestructRecipe(boolean destructRecipe) {
        this.destructRecipe = destructRecipe;
    }
}
