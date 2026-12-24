package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import com.shiver.mmceu.compat.crafttweaker.controller.RecipeThread;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipeStartEvent")
public class RecipeStartEvent extends RecipeEvent {
    public RecipeStartEvent(IMachineController controller, RecipeThread thread) {
        super(controller, thread);
    }

}
