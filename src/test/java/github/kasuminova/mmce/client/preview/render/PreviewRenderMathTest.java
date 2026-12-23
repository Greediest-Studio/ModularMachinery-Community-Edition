package github.kasuminova.mmce.client.preview.render;

import github.kasuminova.mmce.client.preview.data.MaterialAggregator;
import github.kasuminova.mmce.client.preview.data.PreviewBlockAccess;
import github.kasuminova.mmce.client.preview.data.PreviewVoxelGrid;
import github.kasuminova.mmce.client.preview.state.PreviewCamera;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.*;

public class PreviewRenderMathTest {

    @BeforeClass
    public static void initMinecraft() {
        Bootstrap.register();
    }

    @Test
    public void cameraFitsSmallAnd160CubedStructuresProportionally() {
        PreviewCamera smallCam = new PreviewCamera();
        smallCam.fitToBounds(new BlockPos(0, 0, 0), new BlockPos(2, 2, 2), true);
        assertEquals(1.5f, smallCam.getCenterX(), 0.01f);
        assertTrue("Small structure distance should be > 4", smallCam.getDistance() > 4.0f);

        PreviewCamera giantCam = new PreviewCamera();
        giantCam.fitToBounds(new BlockPos(0, 0, 0), new BlockPos(159, 159, 159), true);
        assertEquals(80.0f, giantCam.getCenterX(), 0.01f);
        // Bounding sphere radius R = 80 * sqrt(3) ~= 138.56, d0 = R / sin(30°) * 1.15 ~= 318.7
        assertTrue("160^3 distance must place camera outside structure (> 300), actual=" + giantCam.getDistance(),
            giantCam.getDistance() > 300.0f);
        assertTrue("160^3 far clip must exceed distance + 4*R", giantCam.getFarClip() > giantCam.getDistance() + giantCam.getBoundingRadius() * 4.0f);

        float beforeZoom = giantCam.getTargetDistance();
        giantCam.zoomByWheel(-120);
        assertEquals(beforeZoom * 1.15f, giantCam.getTargetDistance(), 0.1f);
        giantCam.zoomByWheel(120);
        assertEquals(beforeZoom, giantCam.getTargetDistance(), 0.1f);
    }

    @Test
    public void frustumCullsOutsideBoxesAndKeepsInsideBoxes() {
        PreviewCamera camera = new PreviewCamera();
        camera.fitToBounds(new BlockPos(0, 0, 0), new BlockPos(15, 15, 15), true);

        float[] proj = new float[16];
        float[] mv = new float[16];
        camera.computeMatrices(800, 600, proj, mv);

        PreviewFrustum frustum = new PreviewFrustum();
        frustum.extract(proj, mv);

        assertTrue("Structure box at camera center must be visible",
            frustum.intersectsAABB(0, 0, 0, 16, 16, 16));
        assertFalse("Box far behind camera must be culled",
            frustum.intersectsAABB(camera.getEyeX() - 500, camera.getEyeY() - 500, camera.getEyeZ() - 500,
                camera.getEyeX() - 490, camera.getEyeY() - 490, camera.getEyeZ() - 490));
        assertFalse("Box far off to the side must be culled",
            frustum.intersectsAABB(5000, 0, 0, 5016, 16, 16));
    }

    @Test
    public void twoLevelDdaRaycasterHitsTargetBlocksAccuratelyAndFast() {
        PreviewVoxelGrid grid = new PreviewVoxelGrid(
            new BlockPos(0, 0, 0),
            new BlockPos(159, 159, 159),
            0, null, null, null
        );
        IBlockState stone = Blocks.STONE.getDefaultState();
        IBlockState slab = Blocks.STONE_SLAB.getDefaultState();
        // Place a pillar at (80, 10..20, 80) and a bottom slab at (80, 21, 80)
        for (int y = 10; y <= 20; y++) {
            grid.setBlockWorld(80, y, 80, stone);
        }
        grid.setBlockWorld(80, 21, 80, slab);
        grid.finalizeGrid();

        PreviewBlockAccess access = new PreviewBlockAccess(grid);

        // Aim camera directly at center of block (80, 15, 80)
        PreviewCamera cam = new PreviewCamera();
        cam.fitToBounds(new BlockPos(80, 15, 80), new BlockPos(80, 15, 80), true);
        float[] proj = new float[16];
        float[] mv = new float[16];
        cam.computeMatrices(400, 400, proj, mv);

        VoxelRaycaster.Ray centerRay = VoxelRaycaster.screenToWorldRay(200.0, 200.0, 400.0, 400.0, proj, mv);
        assertNotNull(centerRay);

        RayTraceResult hit = VoxelRaycaster.raycast(grid, access, centerRay, 0, 159, false);
        assertNotNull("Ray aimed at (80,15,80) must hit", hit);
        assertEquals(new BlockPos(80, 15, 80), hit.getBlockPos());

        // Single-slice Y filter: restrict to Y == 12 -> ray through (80, 15, 80) must NOT hit Y=15
        RayTraceResult sliceMiss = VoxelRaycaster.raycast(grid, access, centerRay, 12, 12, false);
        assertTrue(sliceMiss == null || sliceMiss.getBlockPos().getY() == 12);

        // Slab test: horizontal ray through upper half (y=21.8) misses bottom slab, lower half (y=21.25) hits!
        VoxelRaycaster.Ray upperSlabRay = new VoxelRaycaster.Ray(75.0, 21.8, 80.5, 1.0, 0.0, 0.0);
        assertNull("Upper half of bottom slab should not be hit",
            VoxelRaycaster.raycast(grid, access, upperSlabRay, 0, 159, false));

        VoxelRaycaster.Ray lowerSlabRay = new VoxelRaycaster.Ray(75.0, 21.25, 80.5, 1.0, 0.0, 0.0);
        RayTraceResult slabHit = VoxelRaycaster.raycast(grid, access, lowerSlabRay, 0, 159, false);
        assertNotNull("Lower half of bottom slab must be hit", slabHit);
        assertEquals(new BlockPos(80, 21, 80), slabHit.getBlockPos());

        // Performance check across 160^3 empty-skipping DDA (1000 rays)
        long t0 = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            VoxelRaycaster.raycast(grid, access, centerRay, 0, 159, false);
        }
        double avgMicros = (System.nanoTime() - t0) / 1000.0 / 1000.0;
        assertTrue("3D-DDA raycast should average < 200 us, actual=" + avgMicros, avgMicros < 200.0);
        System.out.printf("[Phase 2 Benchmark] 160^3 Two-Level 3D-DDA raycast avg = %.2f us%n", avgMicros);
    }

    @Test
    public void materialHighlightEmitsOnlyExposedFaces() {
        // 3x3x3 solid stone cube = 27 blocks, 6*9 = 54 exposed faces (216 vertices), center block has 0 exposed faces
        PreviewVoxelGrid grid = new PreviewVoxelGrid(
            new BlockPos(0, 0, 0),
            new BlockPos(2, 2, 2),
            0, null, null, null
        );
        IBlockState stone = Blocks.STONE.getDefaultState();
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 3; y++) {
                for (int z = 0; z < 3; z++) {
                    grid.setBlockWorld(x, y, z, stone);
                }
            }
        }
        grid.finalizeGrid();

        MaterialAggregator.ItemStackKey stoneKey = new MaterialAggregator.ItemStackKey(new ItemStack(Blocks.STONE, 1));
        SectionMeshData.HighlightMeshData mesh = SectionMeshCompiler.compileMaterialHighlight(
            grid, stoneKey, 0, 2, 0.2f, 0.9f, 0.9f, 0.4f
        );

        assertEquals(27, mesh.getHighlightedBlockCount());
        assertEquals("Only 54 exposed quads * 4 verts = 216 vertices should be emitted", 54 * 4, mesh.getVertexCount());
        assertTrue("Material highlight should emit outer silhouette wireframe edges", mesh.getLineVertexCount() > 0);
        assertFalse(mesh.isTruncated());
    }

    @Test
    public void positionHighlightBuildsNonEmptyMeshAndClearKeepsHolderReusable() {
        SectionMeshData.HighlightMeshData mesh = SectionMeshCompiler.compilePositionHighlight(
            java.util.Arrays.asList(new BlockPos(1, 2, 3), new BlockPos(-4, 0, 5)),
            Integer.MIN_VALUE,
            Integer.MAX_VALUE,
            0.12f, 0.98f, 0.36f, 0.56f
        );
        assertFalse(mesh.isEmpty());
        assertEquals(2, mesh.getHighlightedBlockCount());
        assertEquals(2 * 6 * 4, mesh.getVertexCount());
        assertEquals(2 * 12 * 2, mesh.getLineVertexCount());

        // Clear must NOT permanently dispose the HighlightGpuMesh holder (regression test for loadScene -> clearGpuMeshes)
        SectionGpuMesh.HighlightGpuMesh holder = new SectionGpuMesh.HighlightGpuMesh();
        holder.clear();
        assertTrue(holder.isEmpty());
        holder.dispose();
        assertTrue(holder.isEmpty());
    }
}
