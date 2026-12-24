package com.shiver.mmceu.compat.crafttweaker.callback;

import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@FunctionalInterface
@ZenClass("mods.modularmachinery.IFunction")
public interface IFunction<T, R> {
    R apply(T param);
}
