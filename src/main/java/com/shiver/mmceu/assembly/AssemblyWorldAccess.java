package com.shiver.mmceu.assembly;

import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;

public interface AssemblyWorldAccess {
    boolean isChunkLoaded(int cx, int cz);

    IBlockState getBlockState(int x, int y, int z);

    @Nullable
    default NBTTagCompound getTileNbt(int x, int y, int z) {
        return null;
    }

    boolean isReplaceable(int x, int y, int z);

    boolean canPlayerEdit(UUID playerId, int x, int y, int z);

    boolean placeBlock(int x, int y, int z, IBlockState state, @Nullable NBTTagCompound tileNbt);

    boolean removeBlock(int x, int y, int z);

    default boolean placeFor(UUID player, int x, int y, int z, IBlockState state, @Nullable NBTTagCompound nbt) {
        return placeBlock(x, y, z, state, nbt);
    }

    default boolean removeFor(UUID player, int x, int y, int z) {
        return removeBlock(x, y, z);
    }

    default void skipped(UUID player, int x, int y, int z, boolean missing) {}
}
