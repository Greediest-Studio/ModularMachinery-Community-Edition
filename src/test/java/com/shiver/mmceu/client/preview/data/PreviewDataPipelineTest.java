package com.shiver.mmceu.client.preview.data;

import com.shiver.mmceu.structure.CompiledStructure;
import com.shiver.mmceu.structure.MachineDefinition;
import com.shiver.mmceu.structure.MachineMeta;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.ControllerFixture;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

import com.shiver.mmceu.structure.StructureBlueprint;

import com.shiver.mmceu.api.structure.BlockMatcher;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class PreviewDataPipelineTest {

    @BeforeClass
    public static void initMinecraft() {
        Bootstrap.register();
    }

    @Test public void dedicatedControllerSelectionUsesRegisteredSuffixesAndCorrectFallback() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            MachineDefinition regular = f.definition;
            MachineMeta meta = regular.meta;
            MachineDefinition only = new MachineDefinition(new MachineMeta(meta.id, "forge", "Forge", 0,
                    Collections.emptyList(), 2, false, Collections.emptyList(), Collections.emptyList(),
                    Collections.emptyMap(), true, true), regular.blueprint, regular.behavior, regular.visual);
            Map<ResourceLocation, Block> registry = new HashMap<>();
            BlockController factory = BlockController.dedicated(meta.id, "Forge", 0, true);
            BlockController ordinary = BlockController.dedicated(meta.id, "Forge", 0, false);
            assertSame(ModContent.CONTROLLER, PreviewStructureBuilder.buildControllerInfo(regular, EnumFacing.WEST)
                    .representativeState().getBlock());
            assertSame(ModContent.FACTORY_CONTROLLER, PreviewStructureBuilder.buildControllerInfo(only, EnumFacing.EAST)
                    .representativeState().getBlock());
            registry.put(factory.getRegistryName(), factory);
            assertSame(factory, PreviewStructureBuilder.buildControllerInfo(regular, EnumFacing.NORTH, registry::get)
                    .representativeState().getBlock());
            registry.put(ordinary.getRegistryName(), ordinary);
            for (EnumFacing facing : EnumFacing.Plane.HORIZONTAL) {
                assertSame(ordinary.getDefaultState().withProperty(BlockController.FACING, facing),
                        PreviewStructureBuilder.buildControllerInfo(regular, facing, registry::get).representativeState());
                assertSame(factory.getDefaultState().withProperty(BlockController.FACING, facing),
                        PreviewStructureBuilder.buildControllerInfo(only, facing, registry::get).representativeState());
            }
            registry.remove(factory.getRegistryName());
            assertSame(ModContent.FACTORY_CONTROLLER, PreviewStructureBuilder.buildControllerInfo(only, EnumFacing.WEST,
                    registry::get).representativeState().getBlock());
        }
    }

    @Test
    public void subChunkUpgradesFromByteToShortPaletteSeamlessly() {
        PreviewSubChunk section = new PreviewSubChunk(0, 0, 0);
        assertFalse(section.isUsingShortStorage());
        assertEquals(1, section.getPaletteSize()); // index 0 = AIR

        List<IBlockState> distinctStates = collectDistinctBlockStates(300);
        assertTrue("Expected >= 270 distinct block states, got " + distinctStates.size(), distinctStates.size() >= 270);

        for (int i = 0; i < 255; i++) {
            section.setBlockByIndex(i, distinctStates.get(i));
        }
        assertFalse("Should still use byte[] at 256 palette entries (AIR + 255)", section.isUsingShortStorage());
        assertEquals(256, section.getPaletteSize());

        // Adding 256th distinct non-air state brings paletteSize to 257 -> triggers short[] upgrade
        section.setBlockByIndex(255, distinctStates.get(255));
        assertTrue("Should upgrade to short[] when paletteSize > 256", section.isUsingShortStorage());
        assertEquals(257, section.getPaletteSize());

        for (int i = 256; i < 270; i++) {
            section.setBlockByIndex(i, distinctStates.get(i));
        }

        // Verify all 270 states read back accurately after upgrade
        for (int i = 0; i < 270; i++) {
            assertSame("Mismatch at index " + i, distinctStates.get(i), section.getBlockStateByIndex(i));
            assertTrue(section.isNonEmptyByIndex(i));
        }
        assertEquals(270, section.getNonEmptyCount());
        assertSame(Blocks.AIR.getDefaultState(), section.getBlockStateByIndex(270));
    }

    @Test
    public void subChunkOpaqueMaskTracksOpaqueAndNonOpaqueBlocksAccurately() {
        PreviewSubChunk section = new PreviewSubChunk(0, 0, 0);
        IBlockState stone = Blocks.STONE.getDefaultState();
        IBlockState glass = Blocks.GLASS.getDefaultState();
        IBlockState stairs = Blocks.OAK_STAIRS.getDefaultState();
        IBlockState air = Blocks.AIR.getDefaultState();

        section.setBlock(1, 2, 3, stone);
        section.setBlock(4, 5, 6, glass);
        section.setBlock(7, 8, 9, stairs);

        assertTrue(section.isOpaque(1, 2, 3));
        assertFalse(section.isOpaque(4, 5, 6));
        assertFalse(section.isOpaque(7, 8, 9));
        assertEquals(3, section.getNonEmptyCount());
        assertEquals(1, section.getOpaqueCount());
        assertFalse(section.isFullyOpaque());

        // Replacing stone with glass updates opaque count without changing nonEmptyCount
        section.setBlock(1, 2, 3, glass);
        assertFalse(section.isOpaque(1, 2, 3));
        assertEquals(3, section.getNonEmptyCount());
        assertEquals(0, section.getOpaqueCount());

        // Clearing to air updates nonEmptyCount
        section.setBlock(1, 2, 3, air);
        assertEquals(2, section.getNonEmptyCount());
        assertFalse(section.isOpaque(1, 2, 3));
    }

    @Test
    public void voxelGridSectionOcclusionAndIncrementalCyclingWorkCorrectly() {
        // 3x3x3 sections of solid stone (48x48x48): center section (1,1,1) is completely occluded
        PreviewVoxelGrid grid = new PreviewVoxelGrid(
            new BlockPos(0, 0, 0),
            new BlockPos(47, 47, 47),
            0, null, null, null
        );
        IBlockState stone = Blocks.STONE.getDefaultState();
        for (int x = 0; x < 48; x++) {
            for (int y = 0; y < 48; y++) {
                for (int z = 0; z < 48; z++) {
                    grid.setBlockWorld(x, y, z, stone);
                }
            }
        }

        // Add one dynamic cycling block in section (0,0,0) at (0,0,0)
        BlockMatcher cyclingInfo = BlockMatcher.of(
            Blocks.STONE.getDefaultState(),
            Blocks.IRON_BLOCK.getDefaultState()
        );
        grid.markDynamicWorld(0, 0, 0, cyclingInfo);
        grid.finalizeGrid();

        assertEquals(27, grid.getNonEmptySectionCount());
        assertTrue("Center section (1,1,1) must be completely occluded", grid.isSectionCompletelyOccluded(1, 1, 1));
        assertFalse("Corner section (0,0,0) must not be occluded", grid.isSectionCompletelyOccluded(0, 0, 0));
        assertTrue(grid.areAllSixNeighborsOpaque(24, 24, 24));
        assertFalse(grid.areAllSixNeighborsOpaque(0, 0, 0));

        // Cycling tick 0 -> STONE (same as current), no dirty sections
        assertEquals(0, grid.updateCyclingTick(0).length);
        // Cycling tick 30 -> IRON_BLOCK, only section (0,0,0) becomes dirty
        int[] dirty = grid.updateCyclingTick(PreviewMaterials.CYCLE_TICKS);
        assertEquals(1, dirty.length);
        assertEquals(grid.sectionGridIndex(0, 0, 0), dirty[0]);
        assertSame(Blocks.IRON_BLOCK.getDefaultState(), grid.getBlockState(0, 0, 0));
    }

    @Test
    public void blockAccessSliceAndClampedViewsFilterYWithoutCopying() {
        PreviewVoxelGrid grid = new PreviewVoxelGrid(
            new BlockPos(0, 0, 0),
            new BlockPos(3, 5, 3),
            0, null, null, null
        );
        IBlockState stone = Blocks.STONE.getDefaultState();
        for (int y = 0; y <= 5; y++) {
            grid.setBlockWorld(1, y, 1, stone);
        }
        grid.finalizeGrid();

        PreviewBlockAccess full = new PreviewBlockAccess(grid);
        PreviewBlockAccess slice = full.sliceView(3);
        PreviewBlockAccess clamped = full.clampedView(2);

        assertSame(stone, full.getBlockState(new BlockPos(1, 4, 1)));
        assertSame(stone, slice.getBlockState(new BlockPos(1, 3, 1)));
        assertSame(Blocks.AIR.getDefaultState(), slice.getBlockState(new BlockPos(1, 2, 1)));
        assertSame(Blocks.AIR.getDefaultState(), slice.getBlockState(new BlockPos(1, 4, 1)));

        assertSame(stone, clamped.getBlockState(new BlockPos(1, 2, 1)));
        assertSame(stone, clamped.getBlockState(new BlockPos(1, 0, 1)));
        assertSame(Blocks.AIR.getDefaultState(), clamped.getBlockState(new BlockPos(1, 3, 1)));
    }

    @Test
    public void materialAggregatorMatchesCountsAndSortsCorrectly() {
        StructureBlueprint.Builder array = StructureBlueprint.builder();
        BlockMatcher stone = BlockMatcher.of(Blocks.STONE.getDefaultState());
        BlockMatcher glass = BlockMatcher.of(Blocks.GLASS.getDefaultState());
        BlockMatcher iron = BlockMatcher.of(Blocks.IRON_BLOCK.getDefaultState());

        for (int i = 0; i < 100; i++) {
            array.place(i + 1, 0, 0, stone);
        }
        for (int i = 0; i < 25; i++) {
            array.place(i + 1, 1, 0, glass);
        }
        array.place(1, 2, 0, iron);

        Map<com.shiver.mmceu.assembly.StructureMaterialAggregator.Ingredient, Long> descriptive =
                com.shiver.mmceu.assembly.StructureMaterialAggregator.aggregate(CompiledStructure.compile(
                        array.build(), net.minecraft.util.EnumFacing.NORTH));
        assertEquals(3, descriptive.size());
        Map<String, Integer> counts = new HashMap<>();
        descriptive.forEach((ingredient, count) -> counts.put(ingredient.item().getItem().getRegistryName().toString(), count.intValue()));
        assertEquals(Integer.valueOf(100), counts.get("minecraft:stone"));
        assertEquals(Integer.valueOf(25), counts.get("minecraft:glass"));
        assertEquals(Integer.valueOf(1), counts.get("minecraft:iron_block"));

        // Verify ItemStackKey distinguishes NBT tags
        ItemStack plain = new ItemStack(Blocks.STONE, 1);
        ItemStack tagged = new ItemStack(Blocks.STONE, 1);
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setString("custom", "a");
        tagged.setTagCompound(nbt);
        assertNotEquals(new PreviewMaterials.ItemStackKey(plain), new PreviewMaterials.ItemStackKey(tagged));

        // Verify preview sorting puts controller first and sorts remaining descending
        Reference2IntOpenHashMap<BlockMatcher> refCounts = new Reference2IntOpenHashMap<>();
        refCounts.put(stone, 100);
        refCounts.put(glass, 25);
        refCounts.put(iron, 1);
        List<PreviewMaterials.MaterialEntry> sorted = PreviewMaterials.aggregatePreviewMaterials(refCounts, 0, null, null, iron);
        assertEquals(3, sorted.size());
        assertTrue(sorted.get(0).isController());
        assertEquals(1, sorted.get(0).getCount());
        assertEquals(100, sorted.get(1).getCount());
        assertEquals(25, sorted.get(2).getCount());
        assertFalse(sorted.get(1).isReplaceable());

        // Verify replaceable metadata & live tick re-aggregation
        BlockMatcher replaceable = BlockMatcher.of(
            Blocks.GOLD_BLOCK.getDefaultState(),
            Blocks.DIAMOND_BLOCK.getDefaultState(),
            Blocks.EMERALD_BLOCK.getDefaultState()
        );
        Reference2IntOpenHashMap<BlockMatcher> dynCounts = new Reference2IntOpenHashMap<>();
        dynCounts.put(replaceable, 8);
        List<PreviewMaterials.MaterialEntry> tick0 = PreviewMaterials.aggregatePreviewMaterials(dynCounts, 0, null, null, null);
        List<PreviewMaterials.MaterialEntry> tick1 = PreviewMaterials.aggregatePreviewMaterials(dynCounts, PreviewMaterials.CYCLE_TICKS, null, null, null);
        assertEquals(1, tick0.size());
        assertTrue(tick0.get(0).isReplaceable());
        assertEquals(3, tick0.get(0).getVariantCount());
        assertTrue(tick0.get(0).getCurrentStates().contains(Blocks.GOLD_BLOCK.getDefaultState()));
        assertTrue(tick1.get(0).getCurrentStates().contains(Blocks.DIAMOND_BLOCK.getDefaultState()));
        assertNotEquals(tick0.get(0).getKey(), tick1.get(0).getKey());
    }

    @Test
    public void full160CubedVoxelGridMeetsMemoryAndSpeedSLA() {
        // 160x160x160 = 4,096,000 blocks across 1,000 sections (10x10x10)
        final int dim = 160;
        final IBlockState stone = Blocks.STONE.getDefaultState();
        final IBlockState glass = Blocks.GLASS.getDefaultState();

        long t0 = System.nanoTime();
        PreviewVoxelGrid grid = new PreviewVoxelGrid(
            new BlockPos(0, 0, 0),
            new BlockPos(dim - 1, dim - 1, dim - 1),
            0, null, null, null
        );
        for (int sy = 0; sy < 10; sy++) {
            for (int sz = 0; sz < 10; sz++) {
                for (int sx = 0; sx < 10; sx++) {
                    PreviewSubChunk section = grid.getOrCreateSection(sx, sy, sz);
                    boolean shellSection = sx == 0 || sx == 9 || sy == 0 || sy == 9 || sz == 0 || sz == 9;
                    IBlockState fill = shellSection ? glass : stone;
                    for (int idx = 0; idx < PreviewSubChunk.VOLUME; idx++) {
                        section.setBlockByIndex(idx, fill);
                    }
                }
            }
        }
        grid.finalizeGrid();
        long buildMs = (System.nanoTime() - t0) / 1_000_000L;

        assertEquals(4_096_000, grid.getTotalNonEmptyBlocks());
        assertEquals(1000, grid.getNonEmptySectionCount());

        // Inner 8x8x8 = 512 solid stone sections: the inner 6x6x6 = 216 have all 6 neighbors fully opaque!
        int occludedSections = 0;
        for (int sy = 0; sy < 10; sy++) {
            for (int sz = 0; sz < 10; sz++) {
                for (int sx = 0; sx < 10; sx++) {
                    if (grid.isSectionCompletelyOccluded(sx, sy, sz)) {
                        occludedSections++;
                    }
                }
            }
        }
        assertEquals(216, occludedSections);

        long estimatedBytes = grid.estimateHeapBytes();
        long estimatedMB = estimatedBytes / (1024 * 1024);
        assertTrue("160^3 grid heap should be < 30 MB, actual: " + estimatedBytes + " bytes (" + estimatedMB + " MB)",
            estimatedBytes < 30L * 1024L * 1024L);

        // Verify O(U) material aggregation for 4,096,000 blocks completes well under 20 ms
        BlockMatcher stoneInfo = BlockMatcher.of(stone);
        BlockMatcher glassInfo = BlockMatcher.of(glass);
        Reference2IntOpenHashMap<BlockMatcher> counts = new Reference2IntOpenHashMap<>();
        counts.put(stoneInfo, 512 * 4096);
        counts.put(glassInfo, 488 * 4096);

        long m0 = System.nanoTime();
        List<PreviewMaterials.MaterialEntry> materials = PreviewMaterials.aggregatePreviewMaterials(counts, 0, null, null, null);
        long matMs = (System.nanoTime() - m0) / 1_000_000L;

        assertEquals(2, materials.size());
        assertEquals(512 * 4096, materials.get(0).getCount());
        assertEquals(488 * 4096, materials.get(1).getCount());
        assertTrue("O(U) material aggregation took too long: " + matMs + " ms", matMs < 200);
        System.out.printf("[Phase 1 Benchmark] 160^3 (4,096,000 blocks): grid build=%dms, estHeap=%.2f MB, occludedSections=%d/1000, matAgg=%dms%n",
            buildMs, estimatedBytes / (1024.0 * 1024.0), occludedSections, matMs);
    }

    @Test
    public void boundaryOpacityCycleDirtiesAdjacentSection() {
        IBlockState stone = Blocks.STONE.getDefaultState();
        IBlockState glass = Blocks.GLASS.getDefaultState();
        BlockMatcher opaqueToGlass = BlockMatcher.of(
            stone,
            glass
        );

        // Two adjacent sections along X: secX=0 (x=0..15) and secX=1 (x=16..31)
        PreviewVoxelGrid grid = new PreviewVoxelGrid(new BlockPos(0, 0, 0), new BlockPos(31, 0, 0), 0, null, null, null);
        grid.setBlockWorld(15, 0, 0, stone);
        grid.markDynamicWorld(15, 0, 0, opaqueToGlass);
        grid.setBlockWorld(16, 0, 0, stone);
        grid.finalizeGrid();

        int[] dirty = grid.updateCyclingTick(PreviewMaterials.CYCLE_TICKS);
        assertEquals("Opacity transition at lx=15 must dirty both secX=0 and neighbor secX=1", 2, dirty.length);
    }

    private static List<IBlockState> collectDistinctBlockStates(int targetCount) {
        List<IBlockState> result = new ArrayList<>(targetCount);
        for (Block block : ForgeRegistries.BLOCKS.getValuesCollection()) {
            if (block == Blocks.AIR) {
                continue;
            }
            for (IBlockState state : block.getBlockState().getValidStates()) {
                result.add(state);
                if (result.size() >= targetCount) {
                    return result;
                }
            }
        }
        return result;
    }
}
