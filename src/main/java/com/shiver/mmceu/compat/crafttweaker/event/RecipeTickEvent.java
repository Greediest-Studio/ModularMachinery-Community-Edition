package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import com.shiver.mmceu.compat.crafttweaker.controller.RecipeThread;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipeTickEvent")
public class RecipeTickEvent extends RecipeEvent {
    public final  Phase        phase;
    private       boolean      isFailure          = false;
    private       boolean      destructRecipe     = false;
    private       boolean      preventProgressing = false;
    private       String       failureReason      = null;

    public RecipeTickEvent(IMachineController controller, RecipeThread recipeThread, Phase phase) {
        super(controller, recipeThread);
        this.phase = phase;
    }


    @ZenMethod
    public void preventProgressing(String reason) {
        this.preventProgressing = true;
        this.failureReason = reason;
        setCanceled(true);
    }

    @ZenMethod
    public void setFailed(boolean destructRecipe, String reason) {
        this.isFailure = true;
        this.destructRecipe = destructRecipe;
        this.failureReason = reason;
        setCanceled(true);
    }

    public boolean isFailure() {
        return isFailure;
    }

    public boolean isPreventProgressing() {
        return preventProgressing;
    }

    public boolean isDestructRecipe() {
        return destructRecipe;
    }

    public String getFailureReason() {
        return failureReason;
    }
}
