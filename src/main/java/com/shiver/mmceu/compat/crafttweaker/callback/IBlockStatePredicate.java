package com.shiver.mmceu.compat.crafttweaker.callback;

import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.block.IBlockState;
import java.util.function.Predicate;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.IBlockStatePredicate")
@FunctionalInterface
public interface IBlockStatePredicate extends Predicate<IBlockState> {

    @Override
    boolean test(IBlockState t);

}
