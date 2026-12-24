package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.compat.crafttweaker.event.MachineEvent;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@FunctionalInterface
@ZenClass("mods.modularmachinery.UpgradeEventHandler")
public interface UpgradeEventHandlerCT {
    void handle(MachineEvent event, MachineUpgrade upgrade);
}
