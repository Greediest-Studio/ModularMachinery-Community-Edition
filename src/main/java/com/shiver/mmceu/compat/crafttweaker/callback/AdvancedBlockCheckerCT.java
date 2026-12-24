package com.shiver.mmceu.compat.crafttweaker.callback;

import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.block.IBlockState;
import crafttweaker.api.data.IData;
import crafttweaker.api.world.IBlockPos;
import crafttweaker.api.world.IWorld;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.AdvancedBlockChecker")
@FunctionalInterface
public interface AdvancedBlockCheckerCT {
    boolean isMatch(IWorld world, IBlockPos pos, IBlockState blockState, IData nbt);
}
