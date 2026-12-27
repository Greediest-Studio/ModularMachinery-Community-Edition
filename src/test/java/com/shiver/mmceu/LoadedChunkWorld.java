package com.shiver.mmceu;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.storage.WorldInfo;

/** Uses real section storage and fails if a reader tries to load a missing chunk. */
public final class LoadedChunkWorld extends World {
    public final Map<Long, Chunk> chunks = new HashMap<>();
    public int lookups;

    public LoadedChunkWorld() {
        super(null, new WorldInfo(new NBTTagCompound()), new WorldProviderSurface(), new Profiler(), false);
        chunkProvider = createChunkProvider();
    }

    public void put(int x, int y, int z, IBlockState state) {
        Chunk chunk = chunks.computeIfAbsent(ChunkPos.asLong(x >> 4, z >> 4), key -> new Chunk(this, x >> 4, z >> 4));
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        if (sections[y >> 4] == null) {
            sections[y >> 4] = new ExtendedBlockStorage(y & ~15, false);
        }
        sections[y >> 4].set(x & 15, y & 15, z & 15, state);
    }

    @Override
    protected IChunkProvider createChunkProvider() {
        return new IChunkProvider() {
            @Override
            public Chunk getLoadedChunk(int x, int z) {
                lookups++;
                return chunks.get(ChunkPos.asLong(x, z));
            }

            @Override
            public Chunk provideChunk(int x, int z) {
                throw new AssertionError("Must not load chunks");
            }

            @Override
            public boolean tick() {
                throw new AssertionError();
            }

            @Override
            public String makeString() {
                return "test";
            }

            @Override
            public boolean isChunkGeneratedAt(int x, int z) {
                throw new AssertionError();
            }
        };
    }

    @Override
    protected boolean isChunkLoaded(int x, int z, boolean empty) {
        return chunks.containsKey(ChunkPos.asLong(x, z));
    }
}
