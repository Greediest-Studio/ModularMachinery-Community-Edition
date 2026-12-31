package com.shiver.mmceu.client.preview.world;

import static org.junit.Assert.*;

import com.shiver.mmceu.LoadedChunkWorld;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.client.preview.data.PreviewStructureBuilder;
import com.shiver.mmceu.client.preview.data.PreviewSubChunk;
import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.client.preview.render.SectionMeshData;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.item.ItemConstructTool;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.HorizontalRotation;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class WorldPreviewPipelineTest {

    @BeforeClass
    public static void initMinecraft() {
        Bootstrap.register();
    }

    @Test
    public void onlyDedicatedControllerItemsControlWorldProjection() {
        var dedicated = BlockController.dedicated(new ResourceLocation("mmceu:column"), "Column", 0, false);
        assertTrue(WorldPreviewInputHandler.isPreviewToolStack(new ItemStack(new ItemBlock(dedicated))));
        assertFalse(WorldPreviewInputHandler.isPreviewToolStack(new ItemStack(new ItemBlock(ModContent.CONTROLLER))));
        assertFalse(WorldPreviewInputHandler.isPreviewToolStack(new ItemStack(ModContent.FACTORY_CONTROLLER)));
        assertFalse(WorldPreviewInputHandler.isPreviewToolStack(new ItemStack(new ItemConstructTool())));
    }

    @Test
    public void projectionSizeOnlyAppliesToTheSameMachineAndDimension() {
        MachineDefinition machine = machine(
                "column",
                StructureBlueprint.builder()
                        .place(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE))
                        .build(),
                1);
        WorldPreviewPlacement placement = new WorldPreviewPlacement(
                machine, WorldPreviewPlacement.State.PLACED, BlockPos.ORIGIN, EnumFacing.EAST, 3, 0, -1);
        assertEquals(3, placement.projectedSize(machine.meta.id, -1));
        placement.setDynamicPatternSize(7);
        assertEquals(7, placement.projectedSize(machine.meta.id, -1));
        assertEquals(-1, placement.projectedSize(machine.meta.id, 0));
        assertEquals(-1, placement.projectedSize(new net.minecraft.util.ResourceLocation("mmceu:other"), -1));
    }

    @Test
    public void rotationEquivalenceAcrossAllHorizontalFacings() {
        IBlockState north = Blocks.OAK_STAIRS.getDefaultState().withProperty(BlockStairs.FACING, EnumFacing.NORTH);
        StructureBlueprint core = StructureBlueprint.builder()
                .slot(
                        2,
                        1,
                        -3,
                        BlockMatcher.of(north).or(BlockMatcher.wildcard(Blocks.IRON_BLOCK)),
                        FunctionalSlotKind.MODIFIER)
                .place(-1, 0, 4, BlockMatcher.wildcard(Blocks.IRON_BLOCK))
                .build();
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

        assertEquals(0, WorldPreviewPlacement.clockwiseQuarterTurns(EnumFacing.NORTH, EnumFacing.NORTH));
        assertEquals(1, WorldPreviewPlacement.clockwiseQuarterTurns(EnumFacing.NORTH, EnumFacing.EAST));
        assertEquals(2, WorldPreviewPlacement.clockwiseQuarterTurns(EnumFacing.NORTH, EnumFacing.SOUTH));
        assertEquals(3, WorldPreviewPlacement.clockwiseQuarterTurns(EnumFacing.NORTH, EnumFacing.WEST));
    }

    @Test
    public void fiveStateBlockClassificationCoversAllCasesAndModifiers() {
        IBlockState northStairs =
                Blocks.OAK_STAIRS.getDefaultState().withProperty(BlockStairs.FACING, EnumFacing.NORTH);
        IBlockState southStairs =
                Blocks.OAK_STAIRS.getDefaultState().withProperty(BlockStairs.FACING, EnumFacing.SOUTH);
        IBlockState stone = Blocks.STONE.getDefaultState();
        IBlockState gold = Blocks.GOLD_BLOCK.getDefaultState();
        IBlockState air = Blocks.AIR.getDefaultState();
        IBlockState water = Blocks.WATER.getDefaultState();

        BlockMatcher stairInfo = BlockMatcher.of(northStairs);
        BlockMatcher goldModifier = BlockMatcher.of(gold);
        List<BlockMatcher> modifiers = Collections.singletonList(goldModifier);

        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.UNLOADED,
                WorldSectionCompiler.classifyBlock(stairInfo, null, null, null, null, false, null, EnumFacing.NORTH));

        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.CORRECT,
                WorldSectionCompiler.classifyBlock(
                        stairInfo, modifiers, northStairs, null, null, false, null, EnumFacing.NORTH));

        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.CORRECT,
                WorldSectionCompiler.classifyBlock(
                        stairInfo, modifiers, gold, null, null, false, null, EnumFacing.NORTH));

        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.MISSING,
                WorldSectionCompiler.classifyBlock(
                        stairInfo, modifiers, air, null, null, false, null, EnumFacing.NORTH));
        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.MISSING,
                WorldSectionCompiler.classifyBlock(
                        stairInfo, modifiers, water, null, null, false, null, EnumFacing.NORTH));

        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.WRONG_BLOCK,
                WorldSectionCompiler.classifyBlock(
                        stairInfo, modifiers, stone, null, null, false, null, EnumFacing.NORTH));

        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.WRONG_STATE,
                WorldSectionCompiler.classifyBlock(
                        stairInfo, modifiers, southStairs, null, null, false, null, EnumFacing.NORTH));

        BlockMatcher nbtInfo = BlockMatcher.of(Blocks.CHEST.getDefaultState());
        NBTTagCompound required = new NBTTagCompound();
        required.setString("Lock", "MMCE");
        nbtInfo = nbtInfo.withNbt(required);

        NBTTagCompound wrongTag = new NBTTagCompound();
        wrongTag.setString("Lock", "OTHER");
        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.WRONG_NBT,
                WorldSectionCompiler.classifyBlock(
                        nbtInfo, null, Blocks.CHEST.getDefaultState(), wrongTag, null, false, null, EnumFacing.NORTH));
        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.WRONG_NBT,
                WorldSectionCompiler.classifyBlock(
                        nbtInfo, null, Blocks.CHEST.getDefaultState(), null, null, false, null, EnumFacing.NORTH));

        BlockMatcher lockedStairs = stairInfo.withNbt(required);
        BlockMatcher facingMismatch = BlockMatcher.of(southStairs);
        for (var alternatives : java.util.Arrays.asList(
                java.util.Arrays.asList(lockedStairs, facingMismatch),
                java.util.Arrays.asList(facingMismatch, lockedStairs))) {
            assertEquals(
                    WorldSectionCompiler.BlockMatchStatus.WRONG_NBT,
                    WorldSectionCompiler.classifyBlock(
                            goldModifier, alternatives, northStairs, wrongTag, null, false, null, EnumFacing.NORTH));
        }

        NBTTagCompound goodTag = new NBTTagCompound();
        goodTag.setString("Lock", "MMCE");
        goodTag.setInteger("Extra", 42);
        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.CORRECT,
                WorldSectionCompiler.classifyBlock(
                        nbtInfo, null, Blocks.CHEST.getDefaultState(), goodTag, null, false, null, EnumFacing.NORTH));
    }

    @Test
    public void overlayCompilerCullsSharedInteriorFacesForSameStatusOnly() {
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
        assertEquals(
                "3x3x3 same-status cube must emit exactly 54 quads (216 verts)", 54 * 4, cubeMesh.getVertexCount());
        assertTrue("Outer wireframe edges must be emitted", cubeMesh.getLineVertexCount() > 0);
        assertFalse(cubeMesh.isTruncated());

        byte[] mixed = new byte[PreviewSubChunk.VOLUME];
        mixed[PreviewSubChunk.localIndex(5, 5, 5)] = WorldSectionCompiler.OVERLAY_WRONG_BLOCK;
        mixed[PreviewSubChunk.localIndex(6, 5, 5)] = WorldSectionCompiler.OVERLAY_WRONG_STATE;
        SectionMeshData.HighlightMeshData mixedMesh =
                WorldSectionCompiler.compileErrorOverlayFromStatusGrid(mixed, 0, 0, 0, 1);
        assertEquals(2, mixedMesh.getHighlightedBlockCount());
        assertEquals(
                "Different-status neighbors must keep boundary faces (12 quads = 48 verts)",
                12 * 4,
                mixedMesh.getVertexCount());

        byte[] fullSection = new byte[PreviewSubChunk.VOLUME];
        java.util.Arrays.fill(fullSection, WorldSectionCompiler.OVERLAY_WRONG_BLOCK);
        SectionMeshData.HighlightMeshData fullMesh =
                WorldSectionCompiler.compileErrorOverlayFromStatusGrid(fullSection, 0, 0, 0, 1);
        assertEquals(4096, fullMesh.getHighlightedBlockCount());
        assertEquals(
                "Full 16^3 buried section must cull 93.75% of faces down to 1,536 quads",
                1536 * 4, fullMesh.getVertexCount());
    }

    @Test
    public void lookDominantAxisAndBottomCenterPlacementWorkAccurately() {
        assertEquals(EnumFacing.SOUTH, WorldPreviewPlacement.getLookDominantAxis(0.0f, 0.0f));
        assertEquals(EnumFacing.WEST, WorldPreviewPlacement.getLookDominantAxis(90.0f, 0.0f));
        assertEquals(EnumFacing.NORTH, WorldPreviewPlacement.getLookDominantAxis(180.0f, 0.0f));
        assertEquals(EnumFacing.EAST, WorldPreviewPlacement.getLookDominantAxis(-90.0f, 0.0f));
        assertEquals(EnumFacing.UP, WorldPreviewPlacement.getLookDominantAxis(35.0f, -70.0f));
        assertEquals(EnumFacing.DOWN, WorldPreviewPlacement.getLookDominantAxis(35.0f, 70.0f));

        PreviewVoxelGrid grid = new PreviewVoxelGrid(new BlockPos(-2, -3, -4), new BlockPos(2, 5, 4), 3, null, null);
        BlockPos origin = WorldPreviewPlacement.computeBottomCenterOrigin(new BlockPos(10, 64, 20), grid);
        assertEquals(new BlockPos(10, 67, 20), origin);
        assertEquals(64, origin.getY() + grid.getPatternMin().getY());
    }

    @Test
    public void dirtySectionMappingAndLowestIncompleteLayerOn160CubedMeetSLA() {
        PreviewVoxelGrid grid =
                new PreviewVoxelGrid(new BlockPos(0, -16, 0), new BlockPos(159, 143, 159), 16, null, null);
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

        BlockPos origin = new BlockPos(100, 64, 200);
        IntOpenHashSet dirty = new IntOpenHashSet();

        assertFalse(WorldPreviewManager.markDirtyWorldRange(grid, origin, 0, 64, 0, 50, 80, 50, dirty));
        assertTrue(dirty.isEmpty());

        dirty.clear();
        assertTrue(WorldPreviewManager.markDirtyWorldRange(grid, origin, 108, 56, 208, 108, 56, 208, dirty));
        assertEquals(1, dirty.size());
        assertTrue(dirty.contains(grid.sectionGridIndex(0, 0, 0)));

        dirty.clear();
        assertTrue(WorldPreviewManager.markDirtyWorldRange(grid, origin, 115, 63, 215, 115, 63, 215, dirty));
        assertEquals(8, dirty.size());

        int[] masks = new int[grid.getSectionSlotCount()];
        assertEquals(Integer.MAX_VALUE, WorldPreviewManager.computeLowestIncompletePatternY(grid, masks));

        masks[grid.sectionGridIndex(3, 2, 4)] = (1 << 5) | (1 << 12);
        masks[grid.sectionGridIndex(7, 1, 2)] = (1 << 11);

        long t0 = System.nanoTime();
        int lowest = 0;
        for (int i = 0; i < 1000; i++) {
            lowest = WorldPreviewManager.computeLowestIncompletePatternY(grid, masks);
        }
        double avgMicros = (System.nanoTime() - t0) / 1000.0 / 1000.0;
        assertEquals(11, lowest);
        assertTrue("O(S) lowest incomplete Y scan should be < 50 us, actual=" + avgMicros, avgMicros < 50.0);
        System.out.printf(
                "[WorldPreview Benchmark] 160^3 (1,000 sections) O(S) lowest incomplete Y scan avg = %.2f us%n",
                avgMicros);
    }

    @Test
    public void clampedTopAndBottomViewsExposeCutPlaneFaces() {
        PreviewVoxelGrid grid = new PreviewVoxelGrid(new BlockPos(0, 0, 0), new BlockPos(2, 4, 2), 0, null, null);
        IBlockState stone = Blocks.STONE.getDefaultState();
        for (int y = 0; y <= 4; y++) {
            grid.setBlockWorld(1, y, 1, stone);
        }
        grid.finalizeGrid();

        com.shiver.mmceu.client.preview.data.PreviewBlockAccess base =
                new com.shiver.mmceu.client.preview.data.PreviewBlockAccess(grid);

        com.shiver.mmceu.client.preview.data.PreviewBlockAccess topCap = base.clampedView(2);
        assertSame(stone, topCap.getBlockState(new BlockPos(1, 2, 1)));
        assertSame(stone, topCap.getBlockState(new BlockPos(1, 1, 1)));
        assertSame(Blocks.AIR.getDefaultState(), topCap.getBlockState(new BlockPos(1, 3, 1)));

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

        SectionMeshData.HighlightMeshData singleMesh =
                WorldSectionCompiler.compileLayerSliceOverlay(slice, null, null, 0, 5, 0, 1);
        assertEquals(6 * 4, singleMesh.getVertexCount());

        SectionMeshData.HighlightMeshData topCapMesh =
                WorldSectionCompiler.compileLayerSliceOverlay(slice, below, null, 0, 5, 0, 1);
        assertEquals(5 * 4, topCapMesh.getVertexCount());

        SectionMeshData.HighlightMeshData bottomCapMesh =
                WorldSectionCompiler.compileLayerSliceOverlay(slice, null, below, 0, 5, 0, 1);
        assertEquals(5 * 4, bottomCapMesh.getVertexCount());

        byte[] diffBelow = new byte[256];
        diffBelow[(4 << 4) | 3] = WorldSectionCompiler.OVERLAY_WRONG_STATE;
        SectionMeshData.HighlightMeshData diffMesh =
                WorldSectionCompiler.compileLayerSliceOverlay(slice, diffBelow, null, 0, 5, 0, 1);
        assertEquals(6 * 4, diffMesh.getVertexCount());
    }

    @Test
    public void translucentVertexAlphaScalingPreservesZeroAndScalesOpaque() {
        int vertSize = 28;
        byte[] raw = new byte[vertSize * 2];
        raw[15] = (byte) 200;
        raw[vertSize + 15] = (byte) 0;

        byte[][] layers = new byte[BlockRenderLayer.values().length][];
        int[] counts = new int[BlockRenderLayer.values().length];
        int trIdx = BlockRenderLayer.TRANSLUCENT.ordinal();
        layers[trIdx] = raw;
        counts[trIdx] = 2;

        SectionMeshData mesh =
                new SectionMeshData(0, 1, layers, counts, Collections.emptyList(), Collections.emptyList());
        WorldSectionCompiler.scaleTranslucentVertexAlpha(mesh, 0.5F);

        assertEquals(100, raw[15] & 0xFF);
        assertEquals(0, raw[vertSize + 15] & 0xFF);
    }

    @Test
    public void rotatedBottomCenterOriginMatchesRotatedGridForNonSquareStructures() {
        BlockPos pMin = new BlockPos(-1, -2, -4);
        BlockPos pMax = new BlockPos(5, 3, 1);
        PreviewVoxelGrid northGrid = new PreviewVoxelGrid(pMin, pMax, 2, null, null, EnumFacing.NORTH);
        BlockPos targetBase = new BlockPos(100, 64, 200);

        for (EnumFacing target : EnumFacing.HORIZONTALS) {
            BlockPos c1 = pMin.rotate(HorizontalRotation.of(target).rotation);
            BlockPos c2 = pMax.rotate(HorizontalRotation.of(target).rotation);
            BlockPos rotMin = new BlockPos(
                    Math.min(c1.getX(), c2.getX()), Math.min(c1.getY(), c2.getY()), Math.min(c1.getZ(), c2.getZ()));
            BlockPos rotMax = new BlockPos(
                    Math.max(c1.getX(), c2.getX()), Math.max(c1.getY(), c2.getY()), Math.max(c1.getZ(), c2.getZ()));
            PreviewVoxelGrid actualRotatedGrid = new PreviewVoxelGrid(rotMin, rotMax, 2, null, null, target);

            BlockPos predicted = WorldPreviewPlacement.computeBottomCenterOrigin(targetBase, northGrid, target);
            BlockPos expected = WorldPreviewPlacement.computeBottomCenterOrigin(targetBase, actualRotatedGrid);
            assertEquals("Rotated bottom-center mismatch for facing " + target, expected, predicted);
        }
    }

    @Test
    public void compactSingleLayerSnapshotAndSectionNbtFlagsWorkAccurately() {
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

        Map<BlockPos, BlockMatcher> pattern = new HashMap<>();
        BlockMatcher plainStone = BlockMatcher.of(Blocks.STONE.getDefaultState());
        BlockMatcher nbtChest = BlockMatcher.of(Blocks.CHEST.getDefaultState());
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Lock", "KEY");
        nbtChest = nbtChest.withNbt(tag);

        pattern.put(new BlockPos(1, 0, 1), plainStone);
        pattern.put(new BlockPos(20, 0, 1), nbtChest);

        PreviewVoxelGrid grid =
                PreviewStructureBuilder.buildFromBlockMap(pattern, new BlockPos(1, 0, 1), new BlockPos(20, 0, 1), 0L);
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
    public void projectionRejectsWrongControllerIdentityKindAndFacing() {
        StructureBlueprint core = StructureBlueprint.builder()
                .place(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE))
                .build();
        MachineDefinition regular = machine("test_regular", core, 1);
        MachineDefinition other = machine("other", core, 1);
        BlockController normal = BlockController.dedicated(regular.meta.id, "Test", 0, false);
        BlockController factory = BlockController.dedicated(regular.meta.id, "Test", 0, true);
        IBlockState north = normal.getDefaultState().withProperty(BlockController.FACING, EnumFacing.NORTH);
        BlockMatcher info = BlockMatcher.of(north);
        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.CORRECT,
                WorldSectionCompiler.classifyBlock(info, null, north, null, null, true, regular, EnumFacing.NORTH));
        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.WRONG_BLOCK,
                WorldSectionCompiler.classifyBlock(info, null, north, null, null, true, other, EnumFacing.NORTH));
        for (IBlockState wrong : List.of(factory.getDefaultState(), ModContent.CONTROLLER.getDefaultState())) {
            assertEquals(
                    WorldSectionCompiler.BlockMatchStatus.WRONG_BLOCK,
                    WorldSectionCompiler.classifyBlock(info, null, wrong, null, null, true, regular, EnumFacing.NORTH));
        }
        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.WRONG_STATE,
                WorldSectionCompiler.classifyBlock(info, null, north, null, null, true, regular, EnumFacing.SOUTH));
        assertEquals(
                WorldSectionCompiler.BlockMatchStatus.MISSING,
                WorldSectionCompiler.classifyBlock(
                        info, null, Blocks.AIR.getDefaultState(), null, null, true, regular, EnumFacing.NORTH));
    }

    @Test
    public void snappingBetweenDedicatedVariantsRebuildsTheControllerAndKeepsItsActualType() {
        var machine = machine(
                "snap_dual",
                StructureBlueprint.builder()
                        .place(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE))
                        .build(),
                4);
        var blocks = ModContent.registerDedicatedController(machine.meta.id, "Dual", 0, true, false);
        var placement = new WorldPreviewPlacement(
                machine, WorldPreviewPlacement.State.PLACING, BlockPos.ORIGIN, EnumFacing.NORTH, 0, 0, 0);
        for (int type : new int[] {1, 0}) {
            var block = blocks.get(type);
            assertTrue(placement.snapTo(block, EnumFacing.NORTH, BlockPos.ORIGIN));
            assertFalse(placement.snapTo(block, EnumFacing.NORTH, BlockPos.ORIGIN.up()));
            assertEquals(BlockPos.ORIGIN.up(), placement.getOriginPos());
            assertEquals(type == 1, placement.isFactory());
            var request = new PreviewStructureBuilder.BuildRequest(
                    machine, 0, false, 0, 1, placement.getFacing(), placement.isFactory());
            var grid = PreviewStructureBuilder.build(request, new java.util.concurrent.atomic.AtomicInteger(1))
                    .getGrid();
            assertSame(block, grid.getBlockState(0, 0, 0).getBlock());
            var tile = (com.shiver.mmceu.machine.TileController) grid.getTileEntity(0, 0, 0);
            assertEquals(placement.isFactory(), tile.isFactoryMachine());
            assertEquals(type == 1 ? 4 : 1, tile.baseExecutionSlots());
        }
    }

    @Test
    public void rightClickConfirmsWorldPreviewPlacementOnClientOnly() throws Exception {
        for (Class<?> eventType : new Class<?>[] {
            net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock.class,
            net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickItem.class,
            net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickEmpty.class
        }) {
            String methodName = "on" + eventType.getSimpleName();
            net.minecraftforge.fml.common.eventhandler.SubscribeEvent ann = WorldPreviewInputHandler.class
                    .getMethod(methodName, eventType)
                    .getAnnotation(net.minecraftforge.fml.common.eventhandler.SubscribeEvent.class);
            assertNotNull(methodName + " must be @SubscribeEvent", ann);
            assertEquals(net.minecraftforge.fml.common.eventhandler.EventPriority.HIGH, ann.priority());
        }

        net.minecraft.world.World clientWorld =
                new net.minecraft.world.World(
                        null,
                        new net.minecraft.world.storage.WorldInfo(new NBTTagCompound()),
                        new net.minecraft.world.WorldProviderSurface(),
                        new net.minecraft.profiler.Profiler(),
                        true) {
                    @Override
                    protected net.minecraft.world.chunk.IChunkProvider createChunkProvider() {
                        return null;
                    }

                    @Override
                    protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
                        return true;
                    }

                    @Override
                    public BlockPos getSpawnPoint() {
                        return BlockPos.ORIGIN;
                    }
                };
        net.minecraft.world.World serverWorld =
                new net.minecraft.world.World(
                        null,
                        new net.minecraft.world.storage.WorldInfo(new NBTTagCompound()),
                        new net.minecraft.world.WorldProviderSurface(),
                        new net.minecraft.profiler.Profiler(),
                        false) {
                    @Override
                    protected net.minecraft.world.chunk.IChunkProvider createChunkProvider() {
                        return null;
                    }

                    @Override
                    protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
                        return true;
                    }

                    @Override
                    public BlockPos getSpawnPoint() {
                        return BlockPos.ORIGIN;
                    }
                };
        com.mojang.authlib.GameProfile profile =
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "preview_tester");
        net.minecraft.entity.player.EntityPlayer clientPlayer =
                new net.minecraft.entity.player.EntityPlayer(clientWorld, profile) {
                    @Override
                    public boolean isSpectator() {
                        return false;
                    }

                    @Override
                    public boolean isCreative() {
                        return false;
                    }
                };
        net.minecraft.entity.player.EntityPlayer serverPlayer =
                new net.minecraft.entity.player.EntityPlayer(serverWorld, profile) {
                    @Override
                    public boolean isSpectator() {
                        return false;
                    }

                    @Override
                    public boolean isCreative() {
                        return false;
                    }
                };

        java.util.concurrent.atomic.AtomicInteger confirms = new java.util.concurrent.atomic.AtomicInteger();
        var blockEvent =
                new net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock(
                        clientPlayer, net.minecraft.util.EnumHand.MAIN_HAND, BlockPos.ORIGIN, EnumFacing.UP, null) {
                    @Override
                    public boolean isCancelable() {
                        return true;
                    }
                };
        assertTrue(WorldPreviewInputHandler.handlePlacingConfirmRightClick(
                blockEvent, clientPlayer, () -> confirms.incrementAndGet() > 0));
        assertTrue(blockEvent.isCanceled());
        assertEquals(net.minecraft.util.EnumActionResult.SUCCESS, blockEvent.getCancellationResult());
        assertEquals(1, confirms.get());

        var itemEvent =
                new net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickItem(
                        clientPlayer, net.minecraft.util.EnumHand.MAIN_HAND) {
                    @Override
                    public boolean isCancelable() {
                        return true;
                    }
                };
        assertTrue(WorldPreviewInputHandler.handlePlacingConfirmRightClick(
                itemEvent, clientPlayer, () -> confirms.incrementAndGet() > 0));
        assertTrue(itemEvent.isCanceled());
        assertEquals(net.minecraft.util.EnumActionResult.SUCCESS, itemEvent.getCancellationResult());
        assertEquals(2, confirms.get());

        var emptyEvent = new net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickEmpty(
                clientPlayer, net.minecraft.util.EnumHand.MAIN_HAND);
        assertTrue(WorldPreviewInputHandler.handlePlacingConfirmRightClick(
                emptyEvent, clientPlayer, () -> confirms.incrementAndGet() > 0));
        assertFalse(emptyEvent.isCanceled());
        assertEquals(net.minecraft.util.EnumActionResult.SUCCESS, emptyEvent.getCancellationResult());
        assertEquals(3, confirms.get());

        var idleEvent =
                new net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock(
                        clientPlayer, net.minecraft.util.EnumHand.MAIN_HAND, BlockPos.ORIGIN, EnumFacing.UP, null) {
                    @Override
                    public boolean isCancelable() {
                        return true;
                    }
                };
        assertFalse(WorldPreviewInputHandler.handlePlacingConfirmRightClick(idleEvent, clientPlayer, () -> false));
        assertFalse(idleEvent.isCanceled());

        var serverEvent =
                new net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock(
                        serverPlayer, net.minecraft.util.EnumHand.MAIN_HAND, BlockPos.ORIGIN, EnumFacing.UP, null) {
                    @Override
                    public boolean isCancelable() {
                        return true;
                    }
                };
        assertFalse(WorldPreviewInputHandler.handlePlacingConfirmRightClick(
                serverEvent, serverPlayer, () -> confirms.incrementAndGet() > 0));
        assertFalse(serverEvent.isCanceled());
        assertEquals(3, confirms.get());
    }

    private static MachineDefinition machine(String id, StructureBlueprint core, int slots) {
        return new MachineDefinition(
                new MachineMeta(
                        new net.minecraft.util.ResourceLocation("mmceu", id),
                        id,
                        id,
                        0,
                        Collections.singletonList("normal"),
                        slots),
                core,
                new MachineBehaviorSpec(16, MachineBehaviorSpec.FailurePolicy.STILL, Collections.emptyList(), false),
                new MachineVisualSpec(null, false, null, 0));
    }

    @Test
    public void snapshotsUseSectionIndicesForPrimaryAndColumnKeysForNeighbors() {
        var world = new LoadedChunkWorld();
        var chest = Blocks.CHEST.getDefaultState();
        Map<BlockPos, BlockMatcher> pattern = new HashMap<>();
        for (int y = 15; y <= 16; y++) {
            BlockPos pos = new BlockPos(3, y, 7);
            pattern.put(
                    pos,
                    BlockMatcher.of(chest)
                            .withPredicate("lower", (state, tag) -> tag != null && tag.getInteger("y") == 47));
            world.put(3, y + 32, 7, chest);
            world.getChunkProvider()
                    .getLoadedChunk(0, 0)
                    .addTileEntity(pos.up(32), new net.minecraft.tileentity.TileEntityChest());
        }
        var grid =
                PreviewStructureBuilder.buildFromBlockMap(pattern, new BlockPos(3, 15, 7), new BlockPos(3, 16, 7), 0L);
        for (int sy = 0; sy <= 1; sy++) {
            var section = grid.getSection(0, sy, 0);
            int ly = sy == 0 ? 15 : 0;
            int idx = PreviewSubChunk.localIndex(3, ly, 7);
            var full = WorldChunkSnapshot.capture(world, grid, section, 0, 32, 0);
            var slice = WorldChunkSnapshot.captureSingleLayer(world, grid, section, ly, sy == 1, sy == 0, 0, 32, 0);
            assertEquals(47 + sy, full.getTileNbt(idx).getInteger("y"));
            assertEquals(Boolean.valueOf(sy == 0), full.getAdvancedCheckResult(idx));
            assertEquals(full.getTileNbt(idx), slice.getTileNbt(idx));
            assertEquals(full.getAdvancedCheckResult(idx), slice.getAdvancedCheckResult(idx));
            assertEquals(48 - sy, slice.getNeighborTileNbt(3, 7).getInteger("y"));
            assertEquals(Boolean.valueOf(sy == 1), slice.getNeighborAdvancedCheckResult(3, 7));
            assertNull(slice.getNeighborTileNbt(7, 3));
            assertNull(full.getNeighborTileNbt(3, 7));
            assertNull(full.getState(-1, ly, 7));
            assertFalse(full.hasUnloadedInnerBlocks());
        }
    }

    @Test
    public void outOfHeightAndEmptyStorageAreAirButMissingChunksStayUnknown() {
        var world = new LoadedChunkWorld();
        var stone = Blocks.STONE.getDefaultState();
        world.put(1, 0, 1, stone);
        world.put(1, 255, 1, stone);
        var grid = PreviewStructureBuilder.buildFromBlockMap(
                Collections.singletonMap(new BlockPos(1, 0, 1), BlockMatcher.of(stone)),
                BlockPos.ORIGIN,
                new BlockPos(15, 15, 15),
                0);
        var section = grid.getSection(0, 0, 0);
        var lower = WorldChunkSnapshot.capture(world, grid, section, 0, 0, 0);
        var upper = WorldChunkSnapshot.capture(world, grid, section, 0, 240, 0);
        assertSame(stone, lower.getState(1, 0, 1));
        assertSame(stone, upper.getState(1, 15, 1));
        assertSame(Blocks.AIR, lower.getState(1, -1, 1).getBlock());
        assertSame(Blocks.AIR, lower.getState(1, 16, 1).getBlock());
        assertSame(Blocks.AIR, upper.getState(1, 16, 1).getBlock());
        assertNull(upper.getState(16, 16, 1));
        assertTrue(WorldChunkSnapshot.capture(world, grid, section, 16, 0, 0).hasUnloadedInnerBlocks());
    }
}
