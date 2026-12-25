package com.shiver.mmceu.compat.crafttweaker.controller;

import com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineRecipeThread")
public final class MachineRecipeThread extends RecipeThread {
    public MachineRecipeThread(Slot slot) {
        super(slot);
    }
}
