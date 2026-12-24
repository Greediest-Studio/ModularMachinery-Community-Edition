package com.shiver.mmceu.api.structure;

import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;

import javax.annotation.Nullable;

/** Read only. Implementations must never request a chunk load. Check availability before any read. */
public interface StructureAccess {
    boolean isChunkLoaded(int chunkX, int chunkZ);
    IBlockState getBlockState(int x, int y, int z);
    /** Only for matchers requesting tile data. */
    @Nullable NBTTagCompound getTileNbt(int x, int y, int z);
    /** Only for functional slots. */
    @Nullable Object getTileEntity(int x, int y, int z);
}
