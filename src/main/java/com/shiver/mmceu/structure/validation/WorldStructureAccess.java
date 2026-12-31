package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.structure.compiled.StructureVisualUpdates;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

public final class WorldStructureAccess implements StructureAccess {
    private final World world;
    // CHECK only looks up a tile in the loaded chunk and never retains the key.
    private final BlockPos.MutableBlockPos tileLookup = new BlockPos.MutableBlockPos();

    public WorldStructureAccess(World world) {
        this.world = world;
    }

    public StructureVisualUpdates visuals() {
        return StructureEventHook.forWorld(world).index().visuals();
    }

    public World world() {
        return world;
    }

    @Nullable
    Chunk loadedChunk(int cx, int cz) {
        return world.getChunkProvider().getLoadedChunk(cx, cz);
    }

    @Override
    public boolean isChunkLoaded(int cx, int cz) {
        return loadedChunk(cx, cz) != null;
    }

    @Override
    public IBlockState getBlockState(int x, int y, int z) {
        Chunk chunk = loadedChunk(x >> 4, z >> 4);
        if (chunk == null) {
            throw new IllegalStateException("Read outside loaded columns");
        }
        return read(chunk, x, y, z);
    }

    static IBlockState read(Chunk chunk, int x, int y, int z) {
        return y < 0 || y >= 256 ? Blocks.AIR.getDefaultState() : chunk.getBlockState(x, y, z);
    }

    @Override
    public void setComponentState(int x, int y, int z, IBlockState state) {
        if (!world.isRemote) {
            world.setBlockState(new BlockPos(x, y, z), state, 2);
        }
    }

    @Override
    @Nullable
    public TileEntity getTileEntity(int x, int y, int z) {
        Chunk chunk = loadedChunk(x >> 4, z >> 4);
        return chunk == null ? null : chunk.getTileEntity(tileLookup.setPos(x, y, z), Chunk.EnumCreateEntityType.CHECK);
    }

    @Override
    @Nullable
    public NBTTagCompound getTileNbt(int x, int y, int z) {
        TileEntity tile = getTileEntity(x, y, z);
        return tile == null ? null : tile.writeToNBT(new NBTTagCompound());
    }
}
