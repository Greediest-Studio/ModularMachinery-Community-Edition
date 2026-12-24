package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineTickEvent")
public class MachineTickEvent extends MachineEvent {
    public final Phase phase;

    public MachineTickEvent(IMachineController controller, Phase phase) {
        super(controller);
        this.phase = phase;
    }
}
