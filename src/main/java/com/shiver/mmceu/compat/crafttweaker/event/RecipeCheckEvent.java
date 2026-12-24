package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.ActiveMachineRecipe;
import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import com.shiver.mmceu.compat.crafttweaker.controller.RecipeThread;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;
import stanhebben.zenscript.annotations.ZenSetter;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipeCheckEvent")
public class RecipeCheckEvent extends RecipeEvent {
    public final Phase   phase;
    private      boolean isFailure     = false;
    private      String  failureReason = null;

    public RecipeCheckEvent(IMachineController controller, RecipeThread thread, ActiveMachineRecipe recipe, Phase phase) {
        super(controller, thread, recipe);
        this.phase = phase;
    }

    @ZenMethod
    public void setFailed(String reason) {
        this.isFailure = true;
        this.failureReason = reason;
        setCanceled(true);
    }

    @ZenMethod
    @ZenSetter("parallelism")
    public void setParallelism(int parallelism) {
        getActiveRecipe().setParallelism(Math.min(getActiveRecipe().getParallelism(), parallelism));
    }

    public void addModifier(String key, RecipeModifier modifier) {
        getIMachineController().addModifier(key, modifier);
    }

    public boolean isFailure() {
        return isFailure;
    }

    public String getFailureReason() {
        return failureReason;
    }
}
