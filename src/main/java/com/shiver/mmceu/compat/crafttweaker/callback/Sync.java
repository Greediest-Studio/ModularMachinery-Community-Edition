package com.shiver.mmceu.compat.crafttweaker.callback;

import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.Sync")
public final class Sync {
    private Sync() {}

    @ZenMethod
    public static void addSyncTask(Action action) {
        CraftTweakerIRBridge.GLOBAL.enqueue(action);
    }
}
