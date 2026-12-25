package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenSetter;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineEvent")
public class MachineEvent {
    protected final IMachineController controller;
    private boolean canceled;

    public MachineEvent(IMachineController controller) {
        this.controller = controller;
    }

    @ZenGetter("controller")
    public IMachineController getIMachineController() {
        return controller;
    }

    @ZenSetter("canceled")
    public void setCanceled(boolean cancel) {
        canceled = cancel;
    }

    public boolean isCanceled() {
        return canceled;
    }
}
