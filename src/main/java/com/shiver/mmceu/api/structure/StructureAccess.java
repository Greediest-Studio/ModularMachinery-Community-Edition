package com.shiver.mmceu.api.structure;

import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;

import javax.annotation.Nullable;

/** Implementations must never request a chunk load. Check availability before any read. */
public interface StructureAccess {
    boolean isChunkLoaded(int chunkX, int chunkZ);
    IBlockState getBlockState(int x, int y, int z);
    /** Server-side component visual changes only. Read-only views can ignore them. */
    default void setComponentState(int x, int y, int z, IBlockState state) {}
    /** Only for matchers requesting tile data. */
    @Nullable NBTTagCompound getTileNbt(int x, int y, int z);
    /** Only for functional slots. */
    @Nullable Object getTileEntity(int x, int y, int z);
}
