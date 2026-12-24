package github.kasuminova.mmce.common.helper;


import crafttweaker.api.block.IBlockState;
import stanhebben.zenscript.annotations.ZenClass;

import java.util.function.Predicate;

@ZenClass("mods.modularmachinery.IBlockStatePredicate")
@FunctionalInterface
public interface IBlockStatePredicate extends Predicate<IBlockState> {

    @Override
    boolean test(IBlockState t);

}
