package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.api.recipe.ResultChance;
import com.shiver.mmceu.compat.crafttweaker.controller.ActiveMachineRecipe;
import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import com.shiver.mmceu.compat.crafttweaker.controller.RecipeThread;
import java.util.Objects;

public final class ResultChanceCreateEvent extends RecipeEvent {
    public final Phase phase;
    private ResultChance chance;

    public ResultChanceCreateEvent(
            IMachineController controller,
            RecipeThread thread,
            ActiveMachineRecipe recipe,
            ResultChance chance,
            Phase phase) {
        super(controller, thread, recipe);
        this.phase = phase;
        this.chance = chance;
    }

    public ResultChance getResultChance() {
        return chance;
    }

    public ResultChanceCreateEvent setResultChance(ResultChance value) {
        chance = Objects.requireNonNull(value);
        return this;
    }
}
