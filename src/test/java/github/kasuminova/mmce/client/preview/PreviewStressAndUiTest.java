package github.kasuminova.mmce.client.preview;

import github.kasuminova.mmce.common.util.MaterialAggregator;
import github.kasuminova.mmce.client.preview.data.PreviewBlockAccess;
import github.kasuminova.mmce.client.preview.data.PreviewSubChunk;
import github.kasuminova.mmce.client.preview.data.PreviewVoxelGrid;
import github.kasuminova.mmce.client.preview.render.SectionMeshCompiler;
import github.kasuminova.mmce.client.preview.render.SectionMeshData;
import github.kasuminova.mmce.client.preview.render.VoxelRaycaster;
import github.kasuminova.mmce.client.preview.state.PreviewCamera;
import github.kasuminova.mmce.client.preview.state.PreviewViewMode;
import github.kasuminova.mmce.client.preview.ui.PreviewGuiTextures;
import hellfirepvp.modularmachinery.common.util.BlockArray.BlockInformation;
import hellfirepvp.modularmachinery.common.util.IBlockStateDescriptor;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Phase 5 stress tests and UI formatting verification covering all 4 extreme 160x160x160 (4,096,000-block) profiles:
 * 1. Solid Shell (4,096,000 opaque blocks -> maximum 2-level occlusion culling)
 * 2. Hollow Glass / Stairs / Mixed Non-Opaque (high polygon surface structure)
 * 3. High-Density TileEntity / Chest grid (sparse TE side-table + budgeting readiness)
 * 4. High-Density Dynamic Replaceable Cycling (incremental dirty section tracking)
 */
public class PreviewStressAndUiTest {

    @BeforeClass
    public static void initMinecraft() {
        Bootstrap.register();
    }

    @Test
    public void compactCountFormattingMatchesUiDesign() {
        assertEquals("1", PreviewGuiTextures.formatCompactCount(1));
        assertEquals("64", PreviewGuiTextures.formatCompactCount(64));
        assertEquals("950", PreviewGuiTextures.formatCompactCount(950));
        assertEquals("1k", PreviewGuiTextures.formatCompactCount(1000));
        assertEquals("4.8k", PreviewGuiTextures.formatCompactCount(4800));
        assertEquals("42.5k", PreviewGuiTextures.formatCompactCount(42500));
        assertEquals("64k", PreviewGuiTextures.formatCompactCount(64000));
        assertEquals("128k", PreviewGuiTextures.formatCompactCount(128000));
        assertEquals("1.2M", PreviewGuiTextures.formatCompactCount(1_200_000));
        assertEquals("4.1M", PreviewGuiTextures.formatCompactCount(4_096_000));
    }

    @Test
    public void viewModeCyclesCleanly() {
        assertEquals(PreviewViewMode.BUILD_UP, PreviewViewMode.FULL_3D.next());
        assertEquals(PreviewViewMode.SINGLE_SLICE, PreviewViewMode.BUILD_UP.next());
        assertEquals(PreviewViewMode.FULL_3D, PreviewViewMode.SINGLE_SLICE.next());
    }

    @Test
    public void stress160CubedProfile1SolidShellOcclusionAndHighlight() {
        IBlockState iron = Blocks.IRON_BLOCK.getDefaultState();
        long t0 = System.nanoTime();
        PreviewVoxelGrid grid = new PreviewVoxelGrid(new BlockPos(0, 0, 0), new BlockPos(159, 159, 159), 0, null, null, null);
        for (int sy = 0; sy < 10; sy++) {
            for (int sz = 0; sz < 10; sz++) {
                for (int sx = 0; sx < 10; sx++) {
                    PreviewSubChunk sec = grid.getOrCreateSection(sx, sy, sz);
                    for (int i = 0; i < PreviewSubChunk.VOLUME; i++) {
                        sec.setBlockByIndex(i, iron);
                    }
                }
            }
        }
        grid.finalizeGrid();
        long buildMs = (System.nanoTime() - t0) / 1_000_000L;

        // 8x8x8 = 512 interior sections completely occluded at Level 1!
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
        assertEquals(512, occludedSections);
        assertEquals(4_096_000, grid.getTotalNonEmptyBlocks());
        assertTrue(grid.estimateHeapBytes() < 15L * 1024L * 1024L);

        // Highlighting ALL 4,096,000 iron blocks must only emit exposed outer faces and stay bounded cleanly
        long h0 = System.nanoTime();
        SectionMeshData.HighlightMeshData hl = SectionMeshCompiler.compileMaterialHighlight(
            grid, new MaterialAggregator.ItemStackKey(new ItemStack(Blocks.IRON_BLOCK, 1)), 0, 159, 0.2f, 0.9f, 0.9f, 0.4f
        );
        long hlMs = (System.nanoTime() - h0) / 1_000_000L;
        assertEquals(4_096_000, hl.getHighlightedBlockCount());
        // Outer shell has 6 * 160 * 160 = 153,600 exposed faces (< MAX_HIGHLIGHT_QUADS = 200,000), zero interior waste!
        assertEquals(153_600 * 4, hl.getVertexCount());
        assertFalse(hl.isTruncated());

        System.out.printf("[Phase 5 Stress 1 - 160^3 Solid] build=%dms, heap=%.2f MB, L1-occluded=%d/1000, highlight4M=%dms (%d quads)%n",
            buildMs, grid.estimateHeapBytes() / (1024.0 * 1024.0), occludedSections, hlMs, hl.getVertexCount() / 4);
    }

    @Test
    public void stress160CubedProfile2HollowGlassStairsMixedRaycast() {
        IBlockState glass = Blocks.GLASS.getDefaultState();
        IBlockState stairs = Blocks.OAK_STAIRS.getDefaultState();
        IBlockState stone = Blocks.STONE.getDefaultState();

        long t0 = System.nanoTime();
        PreviewVoxelGrid grid = new PreviewVoxelGrid(new BlockPos(0, 0, 0), new BlockPos(159, 159, 159), 0, null, null, null);
        // Hollow architectural lattice: outer shell + every 16th rib plane made of glass, stairs, stone
        for (int y = 0; y < 160; y++) {
            boolean yRib = (y == 0 || y == 159 || y % 16 == 0);
            for (int z = 0; z < 160; z++) {
                boolean zRib = (z == 0 || z == 159 || z % 16 == 0);
                for (int x = 0; x < 160; x++) {
                    boolean xRib = (x == 0 || x == 159 || x % 16 == 0);
                    int ribCount = (xRib ? 1 : 0) + (yRib ? 1 : 0) + (zRib ? 1 : 0);
                    if (ribCount >= 2) {
                        IBlockState s = ((x + y + z) % 3 == 0) ? glass : (((x + y + z) % 3 == 1) ? stairs : stone);
                        grid.setBlockWorld(x, y, z, s);
                    }
                }
            }
        }
        grid.finalizeGrid();
        long buildMs = (System.nanoTime() - t0) / 1_000_000L;

        PreviewBlockAccess access = new PreviewBlockAccess(grid);
        PreviewCamera cam = new PreviewCamera();
        cam.fitToBounds(grid.getWorldMin(), grid.getWorldMax(), true);
        float[] proj = new float[16];
        float[] mv = new float[16];
        cam.computeMatrices(1280, 720, proj, mv);

        long r0 = System.nanoTime();
        int hits = 0;
        for (int i = 0; i < 200; i++) {
            VoxelRaycaster.Ray ray = VoxelRaycaster.screenToWorldRay(400 + (i % 40) * 12, 200 + (i / 40) * 60, 1280, 720, proj, mv);
            if (ray != null) {
                RayTraceResult res = VoxelRaycaster.raycast(grid, access, ray, 0, 159, false);
                if (res != null) {
                    hits++;
                }
            }
        }
        double avgUs = (System.nanoTime() - r0) / 200.0 / 1000.0;
        assertTrue("Expected lattice raycasts to hit blocks", hits > 0);
        assertTrue("Lattice raycast should be fast (< 250 us), actual=" + avgUs, avgUs < 250.0);

        System.out.printf("[Phase 5 Stress 2 - 160^3 Mixed Lattice] blocks=%d, sections=%d, build=%dms, heap=%.2f MB, raycastAvg=%.2f us (hits=%d/200)%n",
            grid.getTotalNonEmptyBlocks(), grid.getNonEmptySectionCount(), buildMs,
            grid.estimateHeapBytes() / (1024.0 * 1024.0), avgUs, hits);
    }

    @Test
    public void stress160CubedProfile3HighDensityTileEntities() {
        IBlockState chest = Blocks.CHEST.getDefaultState();
        long t0 = System.nanoTime();
        PreviewVoxelGrid grid = new PreviewVoxelGrid(new BlockPos(0, 0, 0), new BlockPos(159, 159, 159), 0, null, null, null);
        int teCount = 0;
        for (int y = 0; y < 160; y += 8) {
            for (int z = 0; z < 160; z += 8) {
                for (int x = 0; x < 160; x += 8) {
                    grid.setBlockWorld(x, y, z, chest);
                    grid.putTileRecordWorld(x, y, z, new PreviewSubChunk.TileRecord(null, null, false));
                    teCount++;
                }
            }
        }
        grid.finalizeGrid();
        long buildMs = (System.nanoTime() - t0) / 1_000_000L;

        assertEquals(8000, teCount);
        assertEquals(8000, grid.getTotalTileEntities());
        assertTrue("8,000 sparse TEs in 160^3 should stay < 10 MB heap", grid.estimateHeapBytes() < 10L * 1024L * 1024L);

        System.out.printf("[Phase 5 Stress 3 - 160^3 8k TileEntities] TEs=%d, build=%dms, heap=%.2f MB%n",
            grid.getTotalTileEntities(), buildMs, grid.estimateHeapBytes() / (1024.0 * 1024.0));
    }

    @Test
    public void stress160CubedProfile4IncrementalDynamicCycling() {
        IBlockState stone = Blocks.STONE.getDefaultState();
        BlockInformation cycling = new BlockInformation(Arrays.asList(
            IBlockStateDescriptor.of(Blocks.GOLD_BLOCK.getDefaultState()),
            IBlockStateDescriptor.of(Blocks.DIAMOND_BLOCK.getDefaultState()),
            IBlockStateDescriptor.of(Blocks.EMERALD_BLOCK.getDefaultState())
        )).canonicalize();

        PreviewVoxelGrid grid = new PreviewVoxelGrid(new BlockPos(0, 0, 0), new BlockPos(159, 159, 159), 0, null, null, null);
        // 1,000 sections filled with static stone, ONLY 3 sections have dynamic cycling accents
        for (int sy = 0; sy < 10; sy++) {
            for (int sz = 0; sz < 10; sz++) {
                for (int sx = 0; sx < 10; sx++) {
                    PreviewSubChunk sec = grid.getOrCreateSection(sx, sy, sz);
                    for (int i = 0; i < PreviewSubChunk.VOLUME; i++) {
                        sec.setBlockByIndex(i, stone);
                    }
                }
            }
        }
        int[][] dynamicCoords = {{0, 0, 0}, {80, 80, 80}, {159, 159, 159}};
        for (int[] c : dynamicCoords) {
            grid.setBlockWorld(c[0], c[1], c[2], cycling.getSampleState(0));
            grid.markDynamicWorld(c[0], c[1], c[2], cycling);
        }
        grid.finalizeGrid();

        assertEquals(3, grid.getDynamicSectionIndices().length);

        // Warm up classloading/JIT once before timing steady-state incremental cycling
        int[] warmupDirty = grid.updateCyclingTick(BlockInformation.CYCLE_TICK_SPEED);
        assertEquals("Only the 3 dynamic sections out of 1,000 must be dirtied", 3, warmupDirty.length);
        assertSame(Blocks.DIAMOND_BLOCK.getDefaultState(), grid.getBlockState(80, 80, 80));

        long c0 = System.nanoTime();
        int[] dirty = grid.updateCyclingTick(BlockInformation.CYCLE_TICK_SPEED * 2L);
        double cycleUs = (System.nanoTime() - c0) / 1000.0;

        assertEquals("Only the 3 dynamic sections out of 1,000 must be dirtied", 3, dirty.length);
        assertSame(Blocks.EMERALD_BLOCK.getDefaultState(), grid.getBlockState(80, 80, 80));
        assertTrue("Incremental cycling should take < 500 us, actual=" + cycleUs, cycleUs < 500.0);

        // O(U) material aggregation across 4,096,000 blocks
        Reference2IntOpenHashMap<BlockInformation> counts = new Reference2IntOpenHashMap<>();
        counts.put(new BlockInformation(Collections.singletonList(IBlockStateDescriptor.of(stone))).canonicalize(), 4_095_997);
        counts.put(cycling, 3);
        List<MaterialAggregator.MaterialEntry> mats = MaterialAggregator.aggregatePreviewMaterials(counts, 30, null, null, null);
        assertEquals(2, mats.size());
        assertEquals(4_095_997, mats.get(0).getCount());

        System.out.printf("[Phase 5 Stress 4 - 160^3 Dynamic Cycling] dirtySections=%d/1000, cycleTime=%.2f us%n",
            dirty.length, cycleUs);
    }
}
