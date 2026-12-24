package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.compat.crafttweaker.event.MachineEvent;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;

@Desugar
@ZenRegister
@ZenClass("mods.modularmachinery.UpgradeEventHandlerWrapper")
public record UpgradeEventHandlerWrapper(@ZenGetter("event") MachineEvent event,
                                         @ZenGetter("upgrade") MachineUpgrade upgrade) {
}
