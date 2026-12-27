package com.shiver.mmceu.compat.crafttweaker;

import static com.shiver.mmceu.compat.crafttweaker.WorldBlockSearch.findAllLoadedBlocks;
import static com.shiver.mmceu.compat.crafttweaker.WorldBlockSearch.findLoadedBlock;
import static org.junit.Assert.*;

import com.shiver.mmceu.LoadedChunkWorld;
import crafttweaker.api.world.IBlockPos;
import crafttweaker.api.world.IWorld;
import crafttweaker.mc1120.world.MCBlockPos;
import crafttweaker.mc1120.world.MCWorld;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import org.junit.BeforeClass;
import org.junit.Test;

public class WorldBlockSearchTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private static IBlockPos pos(int x, int y, int z) {
        return new MCBlockPos(x, y, z);
    }

    private static BlockPos nativePos(IBlockPos pos) {
        return new BlockPos(pos.getX(), pos.getY(), pos.getZ());
    }

    @Test
    public void skipsMissingColumnsAndStopsAfterFirstMatchIncludingNegativeCoordinates() {
        LoadedChunkWorld world = new LoadedChunkWorld();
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
        LoadedChunkWorld world = new LoadedChunkWorld();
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
        LoadedChunkWorld world = new LoadedChunkWorld();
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
        LoadedChunkWorld world = new LoadedChunkWorld();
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
        LoadedChunkWorld world = new LoadedChunkWorld();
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
    public void scriptOnlySeesCurrentInRangeStatesUpToFirstHit() {
        LoadedChunkWorld world = new LoadedChunkWorld();
        IWorld source = new MCWorld(world);
        world.put(-15, 64, 0, Blocks.WOOL.getStateFromMeta(12));
        world.put(-14, 64, 0, Blocks.WOOL.getStateFromMeta(10));
        world.put(-14, 64, 0, Blocks.WOOL.getStateFromMeta(7));
        world.put(-13, 64, 0, Blocks.WOOL.getStateFromMeta(2));
        world.put(-12, 64, 0, Blocks.WOOL.getStateFromMeta(7));
        world.put(-11, 64, 0, Blocks.WOOL.getStateFromMeta(8));
        List<Integer> calls = new ArrayList<>();
        IBlockPos a = pos(-14, 64, 0), b = pos(-11, 64, 0);
        assertEquals(
                -13,
                findLoadedBlock(source, a, b, state -> {
                            calls.add(state.getMeta());
                            return state.getMeta() == 2;
                        })
                        .getX());
        assertEquals(Arrays.asList(7, 2), calls);
        calls.clear();
        assertEquals(
                4,
                findAllLoadedBlocks(source, a, b, state -> {
                            calls.add(state.getMeta());
                            return true;
                        })
                        .length);
        assertEquals(Arrays.asList(7, 2, 8), calls);
    }

    @Test
    public void growingPaletteAndWordBoundariesAgreeWithChunkReads() {
        LoadedChunkWorld world = new LoadedChunkWorld();
        IWorld source = new MCWorld(world);
        List<IBlockState> states = new ArrayList<>();
        for (Block block : Block.REGISTRY) {
            if (block != Blocks.AIR && block != Blocks.WOOL) states.add(block.getDefaultState());
            if (states.size() == 128) break;
        }
        Chunk chunk = new Chunk(world, -1, -1);
        world.chunks.put(ChunkPos.asLong(-1, -1), chunk);
        IBlockPos a = pos(-15, 32, -16), b = pos(-1, 47, -1);
        for (int distinct : new int[] {14, 15, 31, 63, 127}) {
            for (int i = 0; i < distinct; i++) {
                world.put(-16 + (i & 15), 32, -16 + (i >>> 4), states.get(i));
            }
            for (int i = 256; i < 4096; i++) {
                world.put(
                        -16 + (i & 15),
                        32 + (i >>> 8),
                        -16 + ((i >>> 4) & 15),
                        i % 3 == 0 ? Blocks.WOOL.getStateFromMeta(3) : states.get(i % distinct));
            }
            List<BlockPos> expected = new ArrayList<>();
            List<BlockPos> metaThree = new ArrayList<>();
            for (int y = 32; y <= 47; y++) {
                for (int z = -16; z < 0; z++) {
                    for (int x = -15; x < 0; x++) {
                        IBlockState stored = chunk.getBlockState(x, y, z);
                        if (stored.getBlock().getMetaFromState(stored) == 3) {
                            metaThree.add(new BlockPos(x, y, z));
                        }
                        if (stored.getBlock() == Blocks.WOOL) {
                            expected.add(new BlockPos(x, y, z));
                        }
                    }
                }
            }
            assertArrayEquals(expected.toArray(), nativePositions(findAllLoadedBlocks(source, a, b, "minecraft:wool")));
            assertArrayEquals(
                    metaThree.toArray(),
                    nativePositions(findAllLoadedBlocks(source, a, b, state -> state.getMeta() == 3)));
            assertEquals(expected.get(0), nativePos(findLoadedBlock(source, b, a, "minecraft:wool")));
        }
    }

    @Test
    public void syntheticChunkAndDebugWorldUseTheirPublicStates() {
        LoadedChunkWorld world = new LoadedChunkWorld();
        IWorld source = new MCWorld(world);
        world.chunks.put(0L, new Chunk(world, 0, 0) {
            @Override
            public IBlockState getBlockState(int x, int y, int z) {
                return Blocks.GOLD_BLOCK.getDefaultState();
            }
        });
        IBlockPos p = pos(1, 60, 2);
        assertEquals(1, findAllLoadedBlocks(source, p, p, "minecraft:gold_block").length);
        world.chunks.put(0L, new Chunk(world, 0, 0));
        world.getWorldInfo().setTerrainType(WorldType.DEBUG_ALL_BLOCK_STATES);
        world.put(1, 60, 2, Blocks.GOLD_BLOCK.getDefaultState());
        assertNotNull(findLoadedBlock(source, p, p, "minecraft:barrier"));
        assertNull(findLoadedBlock(source, p, p, "minecraft:gold_block"));
    }

    @Test
    public void rejectsOversizedBoxesBeforeConsultingTheChunkProvider() {
        LoadedChunkWorld world = new LoadedChunkWorld();
        IWorld source = new MCWorld(world);
        IBlockPos a = pos(Integer.MIN_VALUE, 0, Integer.MIN_VALUE);
        IBlockPos b = pos(Integer.MAX_VALUE, 255, Integer.MAX_VALUE);
        assertThrows(IllegalArgumentException.class, () -> findLoadedBlock(source, a, b, "minecraft:air"));
        assertThrows(IllegalArgumentException.class, () -> findAllLoadedBlocks(source, a, b, "minecraft:air"));
        assertEquals(0, world.lookups);
    }
}
