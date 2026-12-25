package com.shiver.mmceu.api.structure;

import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;

@FunctionalInterface
public interface BlockPredicate {
    boolean test(IBlockState state, @Nullable NBTTagCompound tileNbt);

    default boolean test(
            StructureAccess access, int x, int y, int z, IBlockState state, @Nullable NBTTagCompound tileNbt) {
        return test(state, tileNbt);
    }

    default boolean requiresTileNbt() {
        return false;
    }
}
