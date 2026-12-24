package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import crafttweaker.annotations.ModOnly;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenSetter;

@ZenRegister
@ModOnly("geckolib3")
@ZenClass("mods.modularmachinery.ControllerModelGetEvent")
public class ControllerModelGetEvent extends MachineEvent {
    private String modelName = "";

    public ControllerModelGetEvent(final IMachineController controller) {
        super(controller);
    }

    @ZenGetter("modelName")
    public String getModelName() {
        return modelName;
    }

    @ZenSetter("modelName")
    public void setModelName(final String modelName) {
        this.modelName = modelName;
    }
}
