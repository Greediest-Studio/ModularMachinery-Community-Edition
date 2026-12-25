package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.ActiveMachineRecipe;
import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import com.shiver.mmceu.compat.crafttweaker.controller.RecipeThread;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipeEvent")
public class RecipeEvent extends MachineEvent {
    private final ActiveMachineRecipe activeRecipe;
    private final RecipeThread thread;

    public RecipeEvent(IMachineController controller, RecipeThread thread, ActiveMachineRecipe recipe) {
        super(controller);
        this.thread = thread;
        activeRecipe = recipe;
    }

    public RecipeEvent(IMachineController controller, RecipeThread thread) {
        this(controller, thread, thread.getActiveRecipe());
    }

    @ZenGetter("activeRecipe")
    public ActiveMachineRecipe getActiveRecipe() {
        return activeRecipe;
    }

    public RecipeThread getRecipeThread() {
        return thread;
    }
}
