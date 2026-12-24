package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineStructureUpdateEvent")
public class MachineStructureUpdateEvent extends MachineEvent {
    public MachineStructureUpdateEvent(IMachineController controller) {
        super(controller);
    }
}
