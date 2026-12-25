package com.shiver.mmceu.client.preview.world;

import com.shiver.mmceu.structure.CompiledStructure;

import com.shiver.mmceu.structure.MachineMeta;

import com.shiver.mmceu.structure.MachineBehaviorSpec;

import com.shiver.mmceu.structure.MachineVisualSpec;

import com.shiver.mmceu.structure.MachineDefinition;

import com.shiver.mmceu.structure.StructureBlueprint;

import com.shiver.mmceu.structure.HorizontalRotation;

import com.shiver.mmceu.api.structure.FunctionalSlotKind;

import com.shiver.mmceu.api.structure.BlockMatcher;

import com.shiver.mmceu.machine.BlockController;

import com.shiver.mmceu.client.preview.data.PreviewStructureBuilder;
import com.shiver.mmceu.client.preview.data.PreviewSubChunk;
import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.client.preview.render.SectionMeshData;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class WorldPreviewPipelineTest {

    @BeforeClass
    public static void initMinecraft() {
        Bootstrap.register();
    }

    @Test public void projectionSizeOnlyAppliesToTheSameMachineAndDimension() {
        MachineDefinition machine = machine("column", StructureBlueprint.builder()
                .place(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE)).build(), 1);
        WorldPreviewPlacement placement = new WorldPreviewPlacement(machine, WorldPreviewPlacement.State.PLACED,
                BlockPos.ORIGIN, EnumFacing.EAST, 3, 0, -1);
        assertEquals(3, placement.projectedSize(machine.meta.id, -1));
        placement.setDynamicPatternSize(7);
        assertEquals(7, placement.projectedSize(machine.meta.id, -1));
        assertEquals(-1, placement.projectedSize(machine.meta.id, 0));
        assertEquals(-1, placement.projectedSize(new net.minecraft.util.ResourceLocation("mmceu:other"), -1));
    }

    @Test
    public void rotationEquivalenceAcrossAllHorizontalFacings() {
        IBlockState north = Blocks.OAK_STAIRS.getDefaultState().withProperty(BlockStairs.FACING, EnumFacing.NORTH);
        StructureBlueprint core = StructureBlueprint.builder().slot(2, 1, -3,
                BlockMatcher.of(north).or(BlockMatcher.wildcard(Blocks.IRON_BLOCK)), FunctionalSlotKind.MODIFIER)
                .place(-1, 0, 4, BlockMatcher.wildcard(Blocks.IRON_BLOCK)).build();
        MachineDefinition definition = machine("rotated", core, 1);
        for (EnumFacing target : EnumFacing.HORIZONTALS) {
            BlockPos expected = new BlockPos(2, 1, -3).rotate(HorizontalRotation.of(target).rotation);
            CompiledStructure compiled = definition.compiled.get(target);
            BlockMatcher rotated = compiled.matcherAt(expected.getX(), 1, expected.getZ());
            assertNotNull(rotated);
            assertNull(rotated.match(north.withProperty(BlockStairs.FACING, target), null));
            assertNull(rotated.match(Blocks.IRON_BLOCK.getDefaultState(), null));
            assertNotNull(compiled.functionalSlots.at(expected.getX(), 1, expected.getZ()));
            assertEquals(2, compiled.totalBlockCount);
        }

        // Verify clockwise quarter-turn deltas match rotateY()
        assertEquals(0, WorldPreviewPlacement.clockwiseQuarterTurns(EnumFacing.NORTH, EnumFacing.NORTH));
        assertEquals(1, WorldPreviewPlacement.clockwiseQuarterTurns(EnumFacing.NORTH, EnumFacing.EAST));
        assertEquals(2, WorldPreviewPlacement.clockwiseQuarterTurns(EnumFacing.NORTH, EnumFacing.SOUTH));
        assertEquals(3, WorldPreviewPlacement.clockwiseQuarterTurns(EnumFacing.NORTH, EnumFacing.WEST));
    }

    @Test
    public void fiveStateBlockClassificationCoversAllCasesAndModifiers() {
        IBlockState northStairs = Blocks.OAK_STAIRS.getDefaultState().withProperty(BlockStairs.FACING, EnumFacing.NORTH);
        IBlockState southStairs = Blocks.OAK_STAIRS.getDefaultState().withProperty(BlockStairs.FACING, EnumFacing.SOUTH);
        IBlockState stone = Blocks.STONE.getDefaultState();
        IBlockState gold = Blocks.GOLD_BLOCK.getDefaultState();
        IBlockState air = Blocks.AIR.getDefaultState();
        IBlockState water = Blocks.WATER.getDefaultState();

        BlockMatcher stairInfo = BlockMatcher.of(northStairs);
        BlockMatcher goldModifier = BlockMatcher.of(gold);
        List<BlockMatcher> modifiers = Collections.singletonList(goldModifier);

        // UNLOADED
        assertEquals(WorldSectionCompiler.BlockMatchStatus.UNLOADED,
            WorldSectionCompiler.classifyBlock(stairInfo, null, null, null, null, false, null, EnumFacing.NORTH));

        // CORRECT (exact primary match)
        assertEquals(WorldSectionCompiler.BlockMatchStatus.CORRECT,
            WorldSectionCompiler.classifyBlock(stairInfo, modifiers, northStairs, null, null, false, null, EnumFacing.NORTH));

        // CORRECT (modifier replacement match)
        assertEquals(WorldSectionCompiler.BlockMatchStatus.CORRECT,
            WorldSectionCompiler.classifyBlock(stairInfo, modifiers, gold, null, null, false, null, EnumFacing.NORTH));

        // MISSING (air and replaceable fluid)
        assertEquals(WorldSectionCompiler.BlockMatchStatus.MISSING,
            WorldSectionCompiler.classifyBlock(stairInfo, modifiers, air, null, null, false, null, EnumFacing.NORTH));
        assertEquals(WorldSectionCompiler.BlockMatchStatus.MISSING,
            WorldSectionCompiler.classifyBlock(stairInfo, modifiers, water, null, null, false, null, EnumFacing.NORTH));

        // WRONG_BLOCK (different block type)
        assertEquals(WorldSectionCompiler.BlockMatchStatus.WRONG_BLOCK,
            WorldSectionCompiler.classifyBlock(stairInfo, modifiers, stone, null, null, false, null, EnumFacing.NORTH));

        // WRONG_STATE (same block, wrong orientation/meta)
        assertEquals(WorldSectionCompiler.BlockMatchStatus.WRONG_STATE,
            WorldSectionCompiler.classifyBlock(stairInfo, modifiers, southStairs, null, null, false, null, EnumFacing.NORTH));

        // WRONG_NBT & CORRECT with matchingTag
        BlockMatcher nbtInfo = BlockMatcher.of(Blocks.CHEST.getDefaultState());
        NBTTagCompound required = new NBTTagCompound();
        required.setString("Lock", "MMCE");
        nbtInfo = nbtInfo.withNbt(required);

        NBTTagCompound wrongTag = new NBTTagCompound();
        wrongTag.setString("Lock", "OTHER");
        assertEquals(WorldSectionCompiler.BlockMatchStatus.WRONG_NBT,
            WorldSectionCompiler.classifyBlock(nbtInfo, null, Blocks.CHEST.getDefaultState(), wrongTag, null, false, null, EnumFacing.NORTH));
        assertEquals(WorldSectionCompiler.BlockMatchStatus.WRONG_NBT,
            WorldSectionCompiler.classifyBlock(nbtInfo, null, Blocks.CHEST.getDefaultState(), null, null, false, null, EnumFacing.NORTH));

        NBTTagCompound goodTag = new NBTTagCompound();
        goodTag.setString("Lock", "MMCE");
        goodTag.setInteger("Extra", 42);
        assertEquals(WorldSectionCompiler.BlockMatchStatus.CORRECT,
            WorldSectionCompiler.classifyBlock(nbtInfo, null, Blocks.CHEST.getDefaultState(), goodTag, null, false, null, EnumFacing.NORTH));
    }

    @Test
    public void overlayCompilerCullsSharedInteriorFacesForSameStatusOnly() {
        // 3x3x3 cube of WRONG_BLOCK -> 27 blocks, 6*9 = 54 exposed faces (216 vertices), center block contributes 0 faces
        byte[] cube = new byte[PreviewSubChunk.VOLUME];
        for (int x = 1; x <= 3; x++) {
            for (int y = 1; y <= 3; y++) {
                for (int z = 1; z <= 3; z++) {
                    cube[PreviewSubChunk.localIndex(x, y, z)] = WorldSectionCompiler.OVERLAY_WRONG_BLOCK;
                }
            }
        }
        SectionMeshData.HighlightMeshData cubeMesh =
            WorldSectionCompiler.compileErrorOverlayFromStatusGrid(cube, 0, 0, 0, 1);
        assertEquals(27, cubeMesh.getHighlightedBlockCount());
        assertEquals("3x3x3 same-status cube must emit exactly 54 quads (216 verts)", 54 * 4, cubeMesh.getVertexCount());
        assertTrue("Outer wireframe edges must be emitted", cubeMesh.getLineVertexCount() > 0);
        assertFalse(cubeMesh.isTruncated());

        // 2 adjacent blocks with DIFFERENT error statuses -> shared face NOT culled (12 quads = 48 verts)
        byte[] mixed = new byte[PreviewSubChunk.VOLUME];
        mixed[PreviewSubChunk.localIndex(5, 5, 5)] = WorldSectionCompiler.OVERLAY_WRONG_BLOCK;
        mixed[PreviewSubChunk.localIndex(6, 5, 5)] = WorldSectionCompiler.OVERLAY_WRONG_STATE;
        SectionMeshData.HighlightMeshData mixedMesh =
            WorldSectionCompiler.compileErrorOverlayFromStatusGrid(mixed, 0, 0, 0, 1);
        assertEquals(2, mixedMesh.getHighlightedBlockCount());
        assertEquals("Different-status neighbors must keep boundary faces (12 quads = 48 verts)", 12 * 4, mixedMesh.getVertexCount());

        // Full 16x16x16 buried error section -> 16*16*6 = 1,536 outer quads (instead of 4,096*6 = 24,576)
        byte[] fullSection = new byte[PreviewSubChunk.VOLUME];
        java.util.Arrays.fill(fullSection, WorldSectionCompiler.OVERLAY_WRONG_BLOCK);
        SectionMeshData.HighlightMeshData fullMesh =
            WorldSectionCompiler.compileErrorOverlayFromStatusGrid(fullSection, 0, 0, 0, 1);
        assertEquals(4096, fullMesh.getHighlightedBlockCount());
        assertEquals("Full 16^3 buried section must cull 93.75% of faces down to 1,536 quads", 1536 * 4, fullMesh.getVertexCount());
    }

    @Test
    public void lookDominantAxisAndBottomCenterPlacementWorkAccurately() {
        // Minecraft yaw: 0=+Z (SOUTH), 90=-X (WEST), 180=-Z (NORTH), -90=+X (EAST)
        assertEquals(EnumFacing.SOUTH, WorldPreviewPlacement.getLookDominantAxis(0.0f, 0.0f));
        assertEquals(EnumFacing.WEST,  WorldPreviewPlacement.getLookDominantAxis(90.0f, 0.0f));
        assertEquals(EnumFacing.NORTH, WorldPreviewPlacement.getLookDominantAxis(180.0f, 0.0f));
        assertEquals(EnumFacing.EAST,  WorldPreviewPlacement.getLookDominantAxis(-90.0f, 0.0f));
        assertEquals(EnumFacing.UP,    WorldPreviewPlacement.getLookDominantAxis(35.0f, -70.0f));
        assertEquals(EnumFacing.DOWN,  WorldPreviewPlacement.getLookDominantAxis(35.0f, 70.0f));

        // Bottom-center ground alignment: pattern [-2..2, -3..5, -4..4] placed on target (10, 64, 20)
        // centerX = 0, centerZ = 0, minY = -3 -> origin should be (10, 67, 20) so worldMinY == 64!
        PreviewVoxelGrid grid = new PreviewVoxelGrid(
            new BlockPos(-2, -3, -4),
            new BlockPos(2, 5, 4),
            3, null, null, null
        );
        BlockPos origin = WorldPreviewPlacement.computeBottomCenterOrigin(new BlockPos(10, 64, 20), grid);
        assertEquals(new BlockPos(10, 67, 20), origin);
        assertEquals(64, origin.getY() + grid.getPatternMin().getY());
    }

    @Test
    public void dirtySectionMappingAndLowestIncompleteLayerOn160CubedMeetSLA() {
        // Build 160x160x160 sparse-populated grid across all 10x10x10 = 1,000 sections
        PreviewVoxelGrid grid = new PreviewVoxelGrid(
            new BlockPos(0, -16, 0),
            new BlockPos(159, 143, 159),
            16, null, null, null
        );
        IBlockState stone = Blocks.STONE.getDefaultState();
        for (int sy = 0; sy < 10; sy++) {
            for (int sz = 0; sz < 10; sz++) {
                for (int sx = 0; sx < 10; sx++) {
                    PreviewSubChunk sec = grid.getOrCreateSection(sx, sy, sz);
                    sec.setBlock(0, 0, 0, stone);
                    sec.setBlock(15, 15, 15, stone);
                }
            }
        }
        grid.finalizeGrid();
        assertEquals(1000, grid.getNonEmptySectionCount());

        // Anchor controller at (100, 64, 200) -> renderOrigin = (100, 48, 200)
        // Structure real-world AABB: X=[100..259], Y=[48..207], Z=[200..359]
        BlockPos origin = new BlockPos(100, 64, 200);
        IntOpenHashSet dirty = new IntOpenHashSet();

        // 1. Far outside AABB -> 0 dirty sections
        assertFalse(WorldPreviewManager.markDirtyWorldRange(grid, origin, 0, 64, 0, 50, 80, 50, dirty));
        assertTrue(dirty.isEmpty());

        // 2. Interior block (not on section boundary) -> exactly 1 dirty section
        dirty.clear();
        assertTrue(WorldPreviewManager.markDirtyWorldRange(grid, origin, 108, 56, 208, 108, 56, 208, dirty));
        assertEquals(1, dirty.size());
        assertTrue(dirty.contains(grid.sectionGridIndex(0, 0, 0)));

        // 3. Corner boundary block at grid (15, 15, 15) -> real (115, 63, 215) -> expands ±1 into 2x2x2 = 8 sections!
        dirty.clear();
        assertTrue(WorldPreviewManager.markDirtyWorldRange(grid, origin, 115, 63, 215, 115, 63, 215, dirty));
        assertEquals(8, dirty.size());

        // 4. O(S) lowest incomplete layer aggregation across 1,000 sections
        int[] masks = new int[grid.getSectionSlotCount()];
        assertEquals(Integer.MAX_VALUE, WorldPreviewManager.computeLowestIncompletePatternY(grid, masks));

        // Mark localY = 5 incomplete in section (3, 2, 4) -> gridY = 32 + 5 = 37 -> patternY = 37 - 16 = 21
        masks[grid.sectionGridIndex(3, 2, 4)] = (1 << 5) | (1 << 12);
        // Mark localY = 11 incomplete in section (7, 1, 2) -> gridY = 16 + 11 = 27 -> patternY = 27 - 16 = 11 (lower!)
        masks[grid.sectionGridIndex(7, 1, 2)] = (1 << 11);

        long t0 = System.nanoTime();
        int lowest = 0;
        for (int i = 0; i < 1000; i++) {
            lowest = WorldPreviewManager.computeLowestIncompletePatternY(grid, masks);
        }
        double avgMicros = (System.nanoTime() - t0) / 1000.0 / 1000.0;
        assertEquals(11, lowest);
        assertTrue("O(S) lowest incomplete Y scan should be < 50 us, actual=" + avgMicros, avgMicros < 50.0);
        System.out.printf("[WorldPreview Benchmark] 160^3 (1,000 sections) O(S) lowest incomplete Y scan avg = %.2f us%n", avgMicros);
    }

    @Test
    public void clampedTopAndBottomViewsExposeCutPlaneFaces() {
        PreviewVoxelGrid grid = new PreviewVoxelGrid(new BlockPos(0, 0, 0), new BlockPos(2, 4, 2), 0, null, null, null);
        IBlockState stone = Blocks.STONE.getDefaultState();
        for (int y = 0; y <= 4; y++) {
            grid.setBlockWorld(1, y, 1, stone);
        }
        grid.finalizeGrid();

        com.shiver.mmceu.client.preview.data.PreviewBlockAccess base =
            new com.shiver.mmceu.client.preview.data.PreviewBlockAccess(grid);

        // Top cap at y=2: y<=2 visible, y=3 appears as AIR so top face at y=2 is emitted
        com.shiver.mmceu.client.preview.data.PreviewBlockAccess topCap = base.clampedView(2);
        assertSame(stone, topCap.getBlockState(new BlockPos(1, 2, 1)));
        assertSame(stone, topCap.getBlockState(new BlockPos(1, 1, 1)));
        assertSame(Blocks.AIR.getDefaultState(), topCap.getBlockState(new BlockPos(1, 3, 1)));

        // Bottom cap at y=2: y>=2 visible, y=1 appears as AIR so bottom face at y=2 is emitted
        com.shiver.mmceu.client.preview.data.PreviewBlockAccess bottomCap = base.clampedBottomView(2);
        assertSame(stone, bottomCap.getBlockState(new BlockPos(1, 2, 1)));
        assertSame(stone, bottomCap.getBlockState(new BlockPos(1, 3, 1)));
        assertSame(Blocks.AIR.getDefaultState(), bottomCap.getBlockState(new BlockPos(1, 1, 1)));
    }

    @Test
    public void capSliceOverlayCullsSharedVerticalFacesAgainstAdjacentLayer() {
        byte[] slice = new byte[256];
        byte[] below = new byte[256];
        slice[(4 << 4) | 3] = WorldSectionCompiler.OVERLAY_WRONG_BLOCK;
        below[(4 << 4) | 3] = WorldSectionCompiler.OVERLAY_WRONG_BLOCK;

        // Without adjacent match (SINGLE_LAYER): single block emits all 6 faces (24 verts)
        SectionMeshData.HighlightMeshData singleMesh =
            WorldSectionCompiler.compileLayerSliceOverlay(slice, null, null, 0, 5, 0, 1);
        assertEquals(6 * 4, singleMesh.getVertexCount());

        // With same-status neighbor directly below (TOP_CAP): bottom face is culled -> 5 faces (20 verts)
        SectionMeshData.HighlightMeshData topCapMesh =
            WorldSectionCompiler.compileLayerSliceOverlay(slice, below, null, 0, 5, 0, 1);
        assertEquals(5 * 4, topCapMesh.getVertexCount());

        // With same-status neighbor directly above (BOTTOM_CAP): top face is culled -> 5 faces (20 verts)
        SectionMeshData.HighlightMeshData bottomCapMesh =
            WorldSectionCompiler.compileLayerSliceOverlay(slice, null, below, 0, 5, 0, 1);
        assertEquals(5 * 4, bottomCapMesh.getVertexCount());

        // With DIFFERENT status below: bottom face must NOT be culled -> 6 faces (24 verts)
        byte[] diffBelow = new byte[256];
        diffBelow[(4 << 4) | 3] = WorldSectionCompiler.OVERLAY_WRONG_STATE;
        SectionMeshData.HighlightMeshData diffMesh =
            WorldSectionCompiler.compileLayerSliceOverlay(slice, diffBelow, null, 0, 5, 0, 1);
        assertEquals(6 * 4, diffMesh.getVertexCount());
    }

    @Test
    public void translucentVertexAlphaScalingPreservesZeroAndScalesOpaque() {
        int vertSize = 28; // DefaultVertexFormats.BLOCK
        byte[] raw = new byte[vertSize * 2];
        raw[15] = (byte) 200; // vertex 0 alpha = 200
        raw[vertSize + 15] = (byte) 0; // vertex 1 alpha = 0 (must remain 0)

        byte[][] layers = new byte[BlockRenderLayer.values().length][];
        int[] counts = new int[BlockRenderLayer.values().length];
        int trIdx = BlockRenderLayer.TRANSLUCENT.ordinal();
        layers[trIdx] = raw;
        counts[trIdx] = 2;

        SectionMeshData mesh = new SectionMeshData(0, 1, layers, counts, Collections.emptyList(), Collections.emptyList());
        WorldSectionCompiler.scaleTranslucentVertexAlpha(mesh, 0.5F);

        assertEquals(100, raw[15] & 0xFF);
        assertEquals(0, raw[vertSize + 15] & 0xFF);
    }

    @Test
    public void rotatedBottomCenterOriginMatchesRotatedGridForNonSquareStructures() {
        // Non-square asymmetric structure: X=[-1..5], Y=[-2..3], Z=[-4..1]
        BlockPos pMin = new BlockPos(-1, -2, -4);
        BlockPos pMax = new BlockPos(5, 3, 1);
        PreviewVoxelGrid northGrid = new PreviewVoxelGrid(pMin, pMax, 2, null, null, null, null, null, EnumFacing.NORTH);
        BlockPos targetBase = new BlockPos(100, 64, 200);

        for (EnumFacing target : EnumFacing.HORIZONTALS) {
            BlockPos c1 = pMin.rotate(HorizontalRotation.of(target).rotation);
            BlockPos c2 = pMax.rotate(HorizontalRotation.of(target).rotation);
            BlockPos rotMin = new BlockPos(Math.min(c1.getX(), c2.getX()), Math.min(c1.getY(), c2.getY()), Math.min(c1.getZ(), c2.getZ()));
            BlockPos rotMax = new BlockPos(Math.max(c1.getX(), c2.getX()), Math.max(c1.getY(), c2.getY()), Math.max(c1.getZ(), c2.getZ()));
            PreviewVoxelGrid actualRotatedGrid = new PreviewVoxelGrid(rotMin, rotMax, 2, null, null, null, null, null, target);

            BlockPos predicted = WorldPreviewPlacement.computeBottomCenterOrigin(targetBase, northGrid, target);
            BlockPos expected = WorldPreviewPlacement.computeBottomCenterOrigin(targetBase, actualRotatedGrid);
            assertEquals("Rotated bottom-center mismatch for facing " + target, expected, predicted);
        }
    }

    @Test
    public void compactSingleLayerSnapshotAndSectionNbtFlagsWorkAccurately() {
        // Compact 1-slice and 2-slice snapshots only store requested Y layers
        WorldChunkSnapshot single = WorldChunkSnapshot.createAllAirSingleLayer(0, 0, 0, 5, false, false);
        assertEquals(5, single.getMinLocalY());
        assertEquals(1, single.getYCount());
        assertNotNull(single.getState(0, 5, 0));
        assertNull(single.getState(0, 4, 0));
        assertNull(single.getState(0, 6, 0));

        WorldChunkSnapshot topCap = WorldChunkSnapshot.createAllAirSingleLayer(0, 0, 0, 5, true, false);
        assertEquals(4, topCap.getMinLocalY());
        assertEquals(2, topCap.getYCount());
        assertNotNull(topCap.getState(0, 4, 0));
        assertNotNull(topCap.getState(0, 5, 0));
        assertNull(topCap.getState(0, 6, 0));

        // PreviewSubChunk hasNbtOrAdvancedCheck flag + MutableBlockPos zero-alloc lookup
        Map<BlockPos, BlockMatcher> pattern = new HashMap<>();
        BlockMatcher plainStone = BlockMatcher.of(Blocks.STONE.getDefaultState());
        BlockMatcher nbtChest = BlockMatcher.of(Blocks.CHEST.getDefaultState());
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Lock", "KEY");
        nbtChest = nbtChest.withNbt(tag);

        pattern.put(new BlockPos(1, 0, 1), plainStone);    // section (0,0,0) -> NO NBT
        pattern.put(new BlockPos(20, 0, 1), nbtChest);     // section (1,0,0) -> HAS NBT

        PreviewVoxelGrid grid = PreviewStructureBuilder.buildFromBlockMap(pattern, new BlockPos(1, 0, 1), new BlockPos(20, 0, 1), 0L);
        PreviewSubChunk sec0 = grid.getSection(0, 0, 0);
        PreviewSubChunk sec1 = grid.getSection(1, 0, 0);
        assertNotNull(sec0);
        assertNotNull(sec1);
        assertFalse("Section without NBT rules should skip NBT scan", sec0.hasNbtOrAdvancedCheck());
        assertTrue("Section with NBT matchingTag must set hasNbtOrAdvancedCheck", sec1.hasNbtOrAdvancedCheck());

        BlockPos.MutableBlockPos reusable = new BlockPos.MutableBlockPos();
        assertSame(plainStone, grid.getPrimaryBlockInformationAtGridPos(1, 0, 1, reusable));
        assertSame(nbtChest, grid.getPrimaryBlockInformationAtGridPos(20, 0, 1, reusable));
    }

    @Test
    public void controllerClassificationValidatesMachineIdentityAndBlueprint() {
        StructureBlueprint core = StructureBlueprint.builder().place(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE)).build();
        MachineDefinition regularMachine = machine("test_regular", core, 1);
        MachineDefinition factoryOnlyMachine = machine("test_factory", core, 4);
        BlockController genericNormal = new BlockController(regularMachine, new com.shiver.mmceu.core.registry.ResourceTypeRegistry(), () -> null);
        BlockController genericFactory = new BlockController(factoryOnlyMachine, new com.shiver.mmceu.core.registry.ResourceTypeRegistry(), () -> null);
        IBlockState normalNorth = genericNormal.getDefaultState().withProperty(BlockController.FACING, EnumFacing.NORTH);
        IBlockState normalSouth = genericNormal.getDefaultState().withProperty(BlockController.FACING, EnumFacing.SOUTH);
        IBlockState factoryNorth = genericFactory.getDefaultState().withProperty(BlockController.FACING, EnumFacing.NORTH);

        BlockMatcher ctrlInfo = BlockMatcher.of(normalNorth);
            // Non-factory machine rejects BlockFactoryController
            assertEquals(WorldSectionCompiler.BlockMatchStatus.WRONG_BLOCK,
                WorldSectionCompiler.classifyBlock(ctrlInfo, null, factoryNorth, null, null, true, regularMachine, EnumFacing.NORTH, Boolean.TRUE));

            // Factory-only machine rejects regular BlockController
            assertEquals(WorldSectionCompiler.BlockMatchStatus.WRONG_BLOCK,
                WorldSectionCompiler.classifyBlock(ctrlInfo, null, normalNorth, null, null, true, factoryOnlyMachine, EnumFacing.NORTH, Boolean.TRUE));

            // Factory-only machine accepts BlockFactoryController with matching facing & blueprint
            assertEquals(WorldSectionCompiler.BlockMatchStatus.CORRECT,
                WorldSectionCompiler.classifyBlock(ctrlInfo, null, factoryNorth, null, null, true, factoryOnlyMachine, EnumFacing.NORTH, Boolean.TRUE));

            // Generic controller with wrong facing -> WRONG_STATE
            assertEquals(WorldSectionCompiler.BlockMatchStatus.WRONG_STATE,
                WorldSectionCompiler.classifyBlock(ctrlInfo, null, normalSouth, null, null, true, regularMachine, EnumFacing.NORTH, Boolean.TRUE));

            // Generic controller with wrong/missing blueprint -> WRONG_NBT
            assertEquals(WorldSectionCompiler.BlockMatchStatus.WRONG_NBT,
                WorldSectionCompiler.classifyBlock(ctrlInfo, null, normalNorth, null, null, true, regularMachine, EnumFacing.NORTH, Boolean.FALSE));
    }

    private static MachineDefinition machine(String id, StructureBlueprint core, int slots) {
        return new MachineDefinition(new MachineMeta(new net.minecraft.util.ResourceLocation("mmceu", id), id, id, 0,
                Collections.singletonList("normal"), slots, false), core,
                new MachineBehaviorSpec(16, MachineBehaviorSpec.FailurePolicy.STILL, Collections.emptyList(), false),
                new MachineVisualSpec(null, false, null, 0));
    }
}
