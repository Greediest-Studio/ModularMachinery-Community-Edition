package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.FactoryRecipeThread;
import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.FactoryRecipeTickEvent")
public class FactoryRecipeTickEvent extends FactoryRecipeEvent {
    public final Phase   phase;
    private      boolean preventProgressing = false;
    private      boolean isFailure          = false;
    private      boolean destructRecipe     = false;
    private      String  failureReason      = null;

    public FactoryRecipeTickEvent(FactoryRecipeThread recipeThread, IMachineController controller, Phase phase) {
        super(recipeThread, controller);
        this.phase = phase;
    }


    @ZenMethod
    public void setFailed(boolean destructRecipe, String reason) {
        this.isFailure = true;
        this.destructRecipe = destructRecipe;
        this.failureReason = reason;
        setCanceled(true);
    }

    @ZenMethod
    public void preventProgressing(String reason) {
        this.preventProgressing = true;
        this.failureReason = reason;
        setCanceled(true);
    }

    public boolean isFailure() {
        return isFailure;
    }

    public boolean isDestructRecipe() {
        return destructRecipe;
    }

    public boolean isPreventProgressing() {
        return preventProgressing;
    }

    public String getFailureReason() {
        return failureReason;
    }
}
