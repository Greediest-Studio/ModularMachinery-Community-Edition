package com.shiver.mmceu.compat.crafttweaker.callback;

import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.item.IItemStack;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.DynamicOutputAdder")
@FunctionalInterface
public interface DynamicOutputAdder {
    IItemStack[] getAdditionalOutputs(IMachineController controller);
}
