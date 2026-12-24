package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import crafttweaker.annotations.ZenRegister;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenSetter;

@ZenRegister
@ZenClass("mods.modularmachinery.ControllerGUIRenderEvent")
public class ControllerGUIRenderEvent extends MachineEvent {
    private final List<String> extraInfo = new ArrayList<>();

    public ControllerGUIRenderEvent(IMachineController controller) {
        super(controller);
    }

    @ZenGetter("extraInfo")
    public String[] getExtraInfo() {
        return extraInfo.toArray(new String[0]);
    }

    @ZenSetter("extraInfo")
    public void setExtraInfo(String... info) {
        this.extraInfo.addAll(Arrays.asList(info));
    }
}
