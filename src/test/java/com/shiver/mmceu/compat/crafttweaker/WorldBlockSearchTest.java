package com.shiver.mmceu.compat.crafttweaker;

import static com.shiver.mmceu.compat.crafttweaker.WorldBlockSearch.findAllLoadedBlocks;
import static com.shiver.mmceu.compat.crafttweaker.WorldBlockSearch.findLoadedBlock;
import static org.junit.Assert.*;

import crafttweaker.api.world.IBlockPos;
import crafttweaker.api.world.IWorld;
import crafttweaker.mc1120.world.MCBlockPos;
import crafttweaker.mc1120.world.MCWorld;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.storage.WorldInfo;
import org.junit.BeforeClass;
import org.junit.Test;

public class WorldBlockSearchTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private static final class LoadedWorld extends World {
        final Map<Long, Chunk> chunks = new HashMap<>();
        int lookups;

        LoadedWorld() {
            super(null, new WorldInfo(new NBTTagCompound()), new WorldProviderSurface(), new Profiler(), false);
            chunkProvider = createChunkProvider();
        }

        void put(int x, int y, int z, IBlockState state) {
            Chunk chunk =
                    chunks.computeIfAbsent(ChunkPos.asLong(x >> 4, z >> 4), key -> new Chunk(this, x >> 4, z >> 4));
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

    private static IBlockPos pos(int x, int y, int z) {
        return new MCBlockPos(x, y, z);
    }

    private static BlockPos nativePos(IBlockPos pos) {
        return new BlockPos(pos.getX(), pos.getY(), pos.getZ());
    }

    @Test
    public void skipsMissingColumnsAndStopsAfterFirstMatchIncludingNegativeCoordinates() {
        LoadedWorld world = new LoadedWorld();
        IWorld source = new MCWorld(world);
        world.put(-1, 79, 0, Blocks.GOLD_BLOCK.getDefaultState());
        world.put(1, 65, 1, Blocks.GOLD_BLOCK.getDefaultState());
        IBlockPos a = pos(-16, 63, -16), b = pos(1, 79, 1);
        IBlockPos found = findLoadedBlock(source, b, a, "minecraft:gold_block");
        assertEquals(new BlockPos(-1, 79, 0), nativePos(found));
        assertEquals(2, world.lookups);
        assertNull(findLoadedBlock(source, a, pos(-1, 79, -1), "minecraft:air"));
        assertNull(findLoadedBlock(source, a, b, "missing:unregistered"));
        assertNull(findLoadedBlock(source, pos(-1, 63, 0), pos(-1, 78, 0), "minecraft:gold_block"));
    }

    @Test
    public void distinguishesEmptySectionsFromMissingChunksAndClipsHeight() {
        LoadedWorld world = new LoadedWorld();
        IWorld source = new MCWorld(world);
        world.put(0, 255, 0, Blocks.IRON_BLOCK.getDefaultState());
        IBlockPos a = pos(0, Integer.MIN_VALUE, 0), b = pos(0, Integer.MAX_VALUE, 0);
        assertEquals(BlockPos.ORIGIN, nativePos(findLoadedBlock(source, a, b, "minecraft:air")));
        assertEquals(255, findLoadedBlock(source, a, b, "minecraft:iron_block").getY());
        assertNull(findLoadedBlock(source, a, pos(0, -1, 0), "minecraft:air"));
        assertNull(findLoadedBlock(source, pos(0, 256, 0), b, "minecraft:air"));
    }

    @Test
    public void recognizesDifferentStatesOfOneBlockAndRefreshesAfterSameTickChanges() {
        LoadedWorld world = new LoadedWorld();
        IWorld source = new MCWorld(world);
        IBlockPos a = pos(0, 60, 0), b = pos(15, 79, 15);
        world.put(1, 63, 0, Blocks.WOOL.getStateFromMeta(2));
        world.put(0, 65, 0, Blocks.WOOL.getStateFromMeta(2));
        world.put(15, 79, 15, Blocks.WOOL.getStateFromMeta(5));
        AtomicInteger calls = new AtomicInteger();
        IBlockPos found = findLoadedBlock(source, a, b, state -> {
            calls.incrementAndGet();
            return state.getMeta() == 5;
        });
        assertEquals(new BlockPos(15, 79, 15), nativePos(found));
        assertEquals(3, calls.get());
        assertEquals(1, world.lookups);
        world.put(15, 79, 15, Blocks.AIR.getDefaultState());
        assertNull(findLoadedBlock(source, a, b, state -> state.getMeta() == 5));
        world.put(0, 60, 0, Blocks.WOOL.getStateFromMeta(5));
        assertEquals(
                60, findLoadedBlock(source, a, b, state -> state.getMeta() == 5).getY());
    }

    @Test
    public void collectsEveryMatchInFirstHitOrderAcrossLoadedChunks() {
        LoadedWorld world = new LoadedWorld();
        IWorld source = new MCWorld(world);
        IBlockPos a = pos(-2, 64, -1), b = pos(1, 65, 0);
        world.put(-2, 65, 0, Blocks.WOOL.getStateFromMeta(5));
        world.put(-1, 65, 0, Blocks.WOOL.getStateFromMeta(5));
        world.put(0, 64, -1, Blocks.WOOL.getStateFromMeta(2));
        world.put(1, 64, 0, Blocks.WOOL.getStateFromMeta(5));
        world.put(2, 64, 0, Blocks.WOOL.getStateFromMeta(5));

        IBlockPos[] all = findAllLoadedBlocks(source, b, a, "minecraft:wool");
        assertEquals(4, world.lookups);
        assertArrayEquals(
                new BlockPos[] {
                    new BlockPos(-2, 65, 0), new BlockPos(-1, 65, 0), new BlockPos(0, 64, -1), new BlockPos(1, 64, 0)
                },
                nativePositions(all));
        assertEquals(nativePos(findLoadedBlock(source, a, b, "minecraft:wool")), nativePos(all[0]));

        AtomicInteger calls = new AtomicInteger();
        IBlockPos[] green = findAllLoadedBlocks(source, a, b, state -> {
            calls.incrementAndGet();
            return state.getMeta() == 5;
        });
        assertEquals(3, calls.get());
        assertArrayEquals(
                new BlockPos[] {new BlockPos(-2, 65, 0), new BlockPos(-1, 65, 0), new BlockPos(1, 64, 0)},
                nativePositions(green));
        world.put(-1, 65, 0, Blocks.AIR.getDefaultState());
        assertEquals(2, findAllLoadedBlocks(source, a, b, state -> state.getMeta() == 5).length);
        assertEquals(3, green.length);
    }

    private static BlockPos[] nativePositions(IBlockPos[] positions) {
        return Arrays.stream(positions).map(WorldBlockSearchTest::nativePos).toArray(BlockPos[]::new);
    }

    @Test
    public void collectsAirFromClippedEmptySectionsButNeverFromMissingChunks() {
        LoadedWorld world = new LoadedWorld();
        IWorld source = new MCWorld(world);
        world.put(15, 32, 1, Blocks.WOOL.getStateFromMeta(5));
        IBlockPos a = pos(14, -1, 0), b = pos(16, 32, 1);
        AtomicInteger calls = new AtomicInteger();
        IBlockPos[] air = findAllLoadedBlocks(source, a, b, state -> {
            calls.incrementAndGet();
            return state.getMeta() == 0;
        });
        assertEquals(2, world.lookups);
        assertEquals(2, calls.get());
        assertEquals(2 * 33 * 2 - 1, air.length);
        int index = 0;
        for (int y = 0; y <= 32; y++) {
            for (int z = 0; z <= 1; z++) {
                for (int x = 14; x <= 15; x++) {
                    if (y != 32 || x != 15 || z != 1) {
                        assertEquals(new BlockPos(x, y, z), nativePos(air[index++]));
                    }
                }
            }
        }
        assertArrayEquals(nativePositions(air), nativePositions(findAllLoadedBlocks(source, b, a, "minecraft:air")));
        assertEquals(0, findAllLoadedBlocks(source, a, b, "missing:unregistered").length);
        assertEquals(0, findAllLoadedBlocks(source, a, b, state -> false).length);
        assertEquals(0, findAllLoadedBlocks(source, a, pos(16, -1, 1), "minecraft:air").length);
    }

    @Test
    public void rejectsOversizedBoxesBeforeConsultingTheChunkProvider() {
        LoadedWorld world = new LoadedWorld();
        IWorld source = new MCWorld(world);
        IBlockPos a = pos(Integer.MIN_VALUE, 0, Integer.MIN_VALUE);
        IBlockPos b = pos(Integer.MAX_VALUE, 255, Integer.MAX_VALUE);
        assertThrows(IllegalArgumentException.class, () -> findLoadedBlock(source, a, b, "minecraft:air"));
        assertThrows(IllegalArgumentException.class, () -> findAllLoadedBlocks(source, a, b, "minecraft:air"));
        assertEquals(0, world.lookups);
    }
}
