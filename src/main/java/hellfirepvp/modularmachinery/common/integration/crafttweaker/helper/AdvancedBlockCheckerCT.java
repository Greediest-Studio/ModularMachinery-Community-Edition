package hellfirepvp.modularmachinery.common.integration.crafttweaker.helper;

import crafttweaker.api.block.IBlockState;
import crafttweaker.api.data.IData;
import crafttweaker.api.world.IBlockPos;
import crafttweaker.api.world.IWorld;
import stanhebben.zenscript.annotations.ZenClass;

@ZenClass("mods.modularmachinery.AdvancedBlockChecker")
@FunctionalInterface
public interface AdvancedBlockCheckerCT {
    boolean isMatch(IWorld world, IBlockPos pos, IBlockState blockState, IData nbt);
}
