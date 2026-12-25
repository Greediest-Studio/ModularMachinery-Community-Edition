package com.shiver.mmceu.api.structure;

import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;

public interface StructureAccess {
    boolean isChunkLoaded(int chunkX, int chunkZ);

    IBlockState getBlockState(int x, int y, int z);

    default void setComponentState(int x, int y, int z, IBlockState state) {}

    @Nullable
    NBTTagCompound getTileNbt(int x, int y, int z);

    @Nullable
    Object getTileEntity(int x, int y, int z);
}
