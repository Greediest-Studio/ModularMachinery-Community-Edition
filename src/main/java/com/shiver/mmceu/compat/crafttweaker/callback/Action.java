package com.shiver.mmceu.compat.crafttweaker.callback;

import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.Action")
@FunctionalInterface
public interface Action {
    void doAction();
}
