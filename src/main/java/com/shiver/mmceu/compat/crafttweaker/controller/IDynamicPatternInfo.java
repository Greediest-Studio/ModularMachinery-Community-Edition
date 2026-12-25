package com.shiver.mmceu.compat.crafttweaker.controller;

import crafttweaker.annotations.ZenRegister;
import net.minecraft.util.EnumFacing;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;

@ZenRegister
@ZenClass("mods.modularmachinery.IDynamicPatternInfo")
public interface IDynamicPatternInfo {

    com.shiver.mmceu.structure.compiled.CompiledDynamicPattern getPattern();

    EnumFacing getMatchFacing();

    @ZenGetter("facing")
    String getFacing();

    @ZenGetter("name")
    String getPatternName();

    @ZenGetter("size")
    int getSize();

    @ZenGetter("minSize")
    int getMinSize();

    @ZenGetter("maxSize")
    int getMaxSize();
}
