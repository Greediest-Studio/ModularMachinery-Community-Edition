package com.shiver.mmceu.client.preview.world;

import com.shiver.mmceu.machine.TileController;

import com.shiver.mmceu.core.config.MMCEUConfig;

import com.shiver.mmceu.MMCEUMod;

import com.shiver.mmceu.client.preview.data.PreviewBlockAccess;
import com.shiver.mmceu.client.preview.data.PreviewSubChunk;
import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.client.preview.render.PreviewFrustum;
import com.shiver.mmceu.client.preview.render.SectionGpuMesh;
import com.shiver.mmceu.client.preview.render.SectionMeshCompiler;
import com.shiver.mmceu.client.preview.render.SectionMeshData;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.client.ForgeHooksClient;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-world Litematica-grade VBO renderer for {@link WorldPreviewManager}.
 * <p>
 * Features:
 * <ul>
 *     <li>Frustum culling ({@link PreviewFrustum}) + client render-distance culling on both 3D sections and per-section layer tiles.</li>
 *     <li>Time/byte-budgeted VBO uploads ({@code <= 2.0 ms} or {@code <= 6 MiB} per frame) linked to {@link Config#previewVramBudgetMB} with unconditional release for empty/shrinking meshes.</li>
 *     <li>Depth Pre-Pass + {@code GL_CONSTANT_ALPHA} for opaque/cutout ghost blocks; standard {@code SRC_ALPHA} with scaled vertex alpha for translucent blocks (preserving stained-glass transparency).</li>
 *     <li>Zero-latency layer slicing with per-section {@code GL_CLIP_PLANE0/1} scoping, exact camera eye position, and 8-layer LRU per-section tile caches.</li>
 *     <li>Batched exposed-face verification overlays (Red / Orange / Magenta), overall bounding box, and controller anchor box.</li>
 *     <li>Frustum-culled, distance-sorted, budgeted, exception-isolated TESR rendering with explicit GL blend reset.</li>
 *     <li>Strict lightmap, OptiFine shader program, and GL state isolation.</li>
 * </ul>
 */
public final class WorldPreviewRenderer {

    private static final int SINGLE_LAYER_CACHE_CAPACITY = 8;
    private static final int GL_CONSTANT_ALPHA           = 0x8003;
    private static final int GL_ONE_MINUS_CONSTANT_ALPHA = 0x8004;
    private static final int SOLID_IDX                   = BlockRenderLayer.SOLID.ordinal();
    private static final int CUTOUT_MIPPED_IDX           = BlockRenderLayer.CUTOUT_MIPPED.ordinal();
    private static final int CUTOUT_IDX                  = BlockRenderLayer.CUTOUT.ordinal();
    private static final int TRANSLUCENT_IDX             = BlockRenderLayer.TRANSLUCENT.ordinal();

    // Per-section clip flag bitmasks (applied ONLY to sections actually straddling a cut plane)
    private static final byte CLIP_NONE            = 0;
    private static final byte CLIP_TOP_WITH_CAP    = 1 << 0;
    private static final byte CLIP_TOP_NO_CAP      = 1 << 1;
    private static final byte CLIP_BOTTOM_WITH_CAP = 1 << 2;
    private static final byte CLIP_BOTTOM_NO_CAP   = 1 << 3;

    private static final FloatBuffer   GL_PROJ_BUF     = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private static final FloatBuffer   GL_MV_BUF       = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private static final DoubleBuffer  CLIP_PLANE_BUF  = ByteBuffer.allocateDirect(4 * 8).order(ByteOrder.nativeOrder()).asDoubleBuffer();
    private static final Set<Class<?>> LOGGED_TESR_ERR = ConcurrentHashMap.newKeySet();

    private final SectionGpuMesh.StagingBuffer staging         = new SectionGpuMesh.StagingBuffer();
    private final PreviewFrustum               frustum         = new PreviewFrustum();
    private final float[]                      projMatrix      = new float[16];
    private final float[]                      modelViewMatrix = new float[16];

    @Nullable
    private PreviewVoxelGrid   grid;
    @Nullable
    private PreviewBlockAccess blockAccess;

    @Nullable
    private SectionGpuMesh[]                  sectionMeshes;
    @Nullable
    private SectionGpuMesh.HighlightGpuMesh[] sectionOverlays;

    private final Int2ObjectOpenHashMap<List<BlockPos>> fallbacksBySection = new Int2ObjectOpenHashMap<>();
    private boolean fallbackMeshDirty = false;
    @Nullable
    private SectionGpuMesh fallbackMesh;

    // 8-entry LRU per-section tile caches for single-layer slices, top caps, and bottom caps
    private final LayerCache singleLayerCache = new LayerCache(SINGLE_LAYER_CACHE_CAPACITY);
    private final LayerCache topCapCache      = new LayerCache(SINGLE_LAYER_CACHE_CAPACITY);
    private final LayerCache bottomCapCache   = new LayerCache(SINGLE_LAYER_CACHE_CAPACITY);

    private long sceneGpuBytes = 0L;

    // Reusable per-frame scratch lists (zero allocation per frame)
    private final List<SectionGpuMesh>                  unclippedSectionsScratch = new ArrayList<>(128);
    private final List<SectionGpuMesh>                  clippedSectionsScratch   = new ArrayList<>(32);
    private final ByteArrayList                         clippedSectionFlags      = new ByteArrayList(32);

    private final List<TranslucentDrawItem>             translucentItemsScratch  = new ArrayList<>(64);

    private final List<SectionGpuMesh.HighlightGpuMesh> unclippedOverlaysScratch = new ArrayList<>(64);
    private final List<SectionGpuMesh.HighlightGpuMesh> clippedOverlaysScratch   = new ArrayList<>(32);
    private final ByteArrayList                         clippedOverlayFlags      = new ByteArrayList(32);

    private final List<SectionGpuMesh>                  capMeshesScratch         = new ArrayList<>(64);
    private final List<SectionGpuMesh.HighlightGpuMesh> capOverlaysScratch       = new ArrayList<>(64);
    private final List<BlockPos>                        visibleTesrScratch       = new ArrayList<>(64);

    private static final class TranslucentDrawItem {
        final SectionGpuMesh mesh;
        final byte           clipFlags;
        final float          distSq;

        TranslucentDrawItem(SectionGpuMesh mesh, byte clipFlags, float distSq) {
            this.mesh = mesh;
            this.clipFlags = clipFlags;
            this.distSq = distSq;
        }
    }

    public void resetForGrid(@Nonnull PreviewVoxelGrid newGrid, @Nonnull PreviewBlockAccess newAccess) {
        disposeAllMeshes();
        this.grid = newGrid;
        this.blockAccess = newAccess;
        int slots = newGrid.getSectionSlotCount();
        this.sectionMeshes = new SectionGpuMesh[slots];
        this.sectionOverlays = new SectionGpuMesh.HighlightGpuMesh[slots];
    }

    /**
     * Uploads a single compiled world section (4-layer block VBO + error overlay VBO) on the render thread.
     * Empty or shrinking meshes are unconditionally released/updated even if global VRAM is at budget.
     *
     * @return approximate uploaded bytes (used for per-frame upload budgeting).
     */
    public long uploadSection(@Nonnull WorldSectionCompiler.WorldSectionMeshData data) {
        if (grid == null || sectionMeshes == null || sectionOverlays == null) {
            return 0L;
        }
        int secIdx = data.getSectionGridIndex();
        if (secIdx < 0 || secIdx >= sectionMeshes.length) {
            return 0L;
        }

        long maxVramBytes = getMaxVramBytes();
        long uploadedBytes = 0L;

        // Track main-thread fallbacks per section
        SectionMeshData blockData = data.getBlockMesh();
        if (!blockData.getFallbackPositions().isEmpty()) {
            fallbacksBySection.put(secIdx, blockData.getFallbackPositions());
            fallbackMeshDirty = true;
        } else if (fallbacksBySection.remove(secIdx) != null) {
            fallbackMeshDirty = true;
        }

        // Upload or dispose ghost block layers (empty / shrinking updates ALWAYS proceed)
        SectionGpuMesh mesh = sectionMeshes[secIdx];
        long existingBytes = mesh != null ? mesh.getTotalBytes() : 0L;
        if (blockData.isEmpty() && blockData.getTesrPositions().isEmpty()) {
            if (mesh != null) {
                sceneGpuBytes -= existingBytes;
                mesh.dispose();
                sectionMeshes[secIdx] = null;
            }
        } else {
            long newBytes = blockData.getTotalBytes();
            long netAdded = newBytes - existingBytes;
            if (netAdded <= 0L || SectionGpuMesh.getTotalAllocatedGpuBytes() + netAdded <= maxVramBytes) {
                if (mesh == null) {
                    PreviewSubChunk sec = grid.getSectionByGridIndex(secIdx);
                    if (sec != null) {
                        mesh = new SectionGpuMesh(
                            sec.originX, sec.originY, sec.originZ,
                            sec.originX + 16.0f, sec.originY + 16.0f, sec.originZ + 16.0f
                        );
                        sectionMeshes[secIdx] = mesh;
                    }
                }
                if (mesh != null) {
                    long delta = mesh.upload(blockData, staging);
                    sceneGpuBytes += delta;
                    uploadedBytes += newBytes;
                    if (mesh.getTotalBytes() == 0L && mesh.getTesrPositions().isEmpty()) {
                        mesh.dispose();
                        sectionMeshes[secIdx] = null;
                    }
                }
            }
        }

        // Upload or dispose error overlay VBO (empty / shrinking updates ALWAYS proceed)
        SectionMeshData.HighlightMeshData overlayData = data.getOverlayMesh();
        SectionGpuMesh.HighlightGpuMesh overlay = sectionOverlays[secIdx];
        if (overlayData.isEmpty()) {
            if (overlay != null) {
                sceneGpuBytes -= overlay.getByteSize();
                overlay.dispose();
                sectionOverlays[secIdx] = null;
            }
        } else {
            long prevOverlayBytes = overlay != null ? overlay.getByteSize() : 0L;
            long overlayPayload = (long) overlayData.getData().length + overlayData.getLineData().length;
            long netOverlayAdded = overlayPayload - prevOverlayBytes;
            if (netOverlayAdded <= 0L || SectionGpuMesh.getTotalAllocatedGpuBytes() + netOverlayAdded <= maxVramBytes) {
                if (overlay == null) {
                    overlay = new SectionGpuMesh.HighlightGpuMesh();
                    sectionOverlays[secIdx] = overlay;
                }
                overlay.upload(overlayData, staging);
                sceneGpuBytes += (overlay.getByteSize() - prevOverlayBytes);
                uploadedBytes += overlayPayload;
            }
        }

        return uploadedBytes;
    }

    public enum LayerCacheKind {
        SINGLE_LAYER,
        TOP_CAP,
        BOTTOM_CAP
    }

    /**
     * Uploads a compiled single-section layer tile into the corresponding 8-layer LRU cache,
     * respecting VRAM budget while unconditionally allowing empty/shrinking updates.
     *
     * @return approximate uploaded bytes (counted against the per-frame upload budget).
     */
    public long uploadLayerTile(@Nonnull LayerCacheKind kind,
                                int gridY,
                                @Nonnull WorldSectionCompiler.WorldSectionMeshData data) {
        if (grid == null || blockAccess == null) {
            return 0L;
        }
        int secIdx = data.getSectionGridIndex();
        PreviewSubChunk sec = grid.getSectionByGridIndex(secIdx);
        if (sec == null) {
            return 0L;
        }

        SectionMeshData blockData = data.getBlockMesh();
        if (!blockData.getFallbackPositions().isEmpty()) {
            PreviewBlockAccess fbAccess = switch (kind) {
                case SINGLE_LAYER -> blockAccess.sliceView(gridY);
                case TOP_CAP -> blockAccess.clampedView(gridY);
                case BOTTOM_CAP -> blockAccess.clampedBottomView(gridY);
            };
            SectionMeshData fb = SectionMeshCompiler.compileFallbackBatchMainThread(
                fbAccess, blockData.getFallbackPositions(), data.getGeneration()
            );
            WorldSectionCompiler.scaleTranslucentVertexAlpha(fb, MathHelper.clamp(MMCEUConfig.current.preview.worldPreviewGhostAlpha, 0.15F, 1.0F));
            blockData = SectionMeshData.merge(blockData, fb);
        }

        LayerCache target = getLayerCache(kind);
        long[] deltaOut = new long[1];
        long uploaded = target.uploadTile(gridY, sec, secIdx, blockData, data.getOverlayMesh(), getMaxVramBytes(), staging, deltaOut);
        sceneGpuBytes += deltaOut[0];
        return uploaded;
    }

    public boolean hasFreshLayerTile(@Nonnull LayerCacheKind kind, int gridY, int sectionGridIndex) {
        return getLayerCache(kind).isTileFresh(gridY, sectionGridIndex);
    }

    public boolean hasCompiledLayerTile(@Nonnull LayerCacheKind kind, int gridY, int sectionGridIndex) {
        return getLayerCache(kind).hasTileCompiled(gridY, sectionGridIndex);
    }

    public void markLayerCachesRangeStale(int minGridY, int maxGridY, @Nullable IntOpenHashSet affectedSections) {
        singleLayerCache.markRangeStale(minGridY, maxGridY, affectedSections);
        topCapCache.markRangeStale(minGridY, maxGridY, affectedSections);
        bottomCapCache.markRangeStale(minGridY, maxGridY, affectedSections);
    }

    public void markAllLayerCachesStale() {
        singleLayerCache.markAllStale();
        topCapCache.markAllStale();
        bottomCapCache.markAllStale();
    }

    public void clearAllLayerCaches() {
        sceneGpuBytes -= singleLayerCache.clear();
        sceneGpuBytes -= topCapCache.clear();
        sceneGpuBytes -= bottomCapCache.clear();
    }

    private LayerCache getLayerCache(LayerCacheKind kind) {
        return switch (kind) {
            case SINGLE_LAYER -> singleLayerCache;
            case TOP_CAP -> topCapCache;
            case BOTTOM_CAP -> bottomCapCache;
        };
    }

    public void rebuildFallbackMeshIfDirty(int generation) {
        if (!fallbackMeshDirty || blockAccess == null || grid == null) {
            return;
        }
        fallbackMeshDirty = false;
        if (fallbacksBySection.isEmpty()) {
            if (fallbackMesh != null) {
                sceneGpuBytes -= fallbackMesh.getTotalBytes();
                fallbackMesh.dispose();
                fallbackMesh = null;
            }
            return;
        }
        Set<BlockPos> unique = new HashSet<>();
        for (List<BlockPos> list : fallbacksBySection.values()) {
            unique.addAll(list);
        }
        SectionMeshData fb = SectionMeshCompiler.compileFallbackBatchMainThread(blockAccess, unique, generation);
        WorldSectionCompiler.scaleTranslucentVertexAlpha(fb, MathHelper.clamp(MMCEUConfig.current.preview.worldPreviewGhostAlpha, 0.15F, 1.0F));
        if (fallbackMesh == null) {
            BlockPos wMin = grid.getWorldMin();
            BlockPos wMax = grid.getWorldMax();
            fallbackMesh = new SectionGpuMesh(
                wMin.getX(), wMin.getY(), wMin.getZ(),
                wMax.getX() + 1.0f, wMax.getY() + 1.0f, wMax.getZ() + 1.0f
            );
        }
        sceneGpuBytes += fallbackMesh.upload(fb, staging);
    }

    public void addDeferredTesrPosition(int sectionGridIndex, @Nonnull BlockPos gridPos) {
        if (sectionMeshes != null && sectionGridIndex >= 0 && sectionGridIndex < sectionMeshes.length) {
            SectionGpuMesh mesh = sectionMeshes[sectionGridIndex];
            if (mesh != null) {
                mesh.addTesrPosition(gridPos);
            }
        }
        singleLayerCache.addDeferredTesr(sectionGridIndex, gridPos);
        topCapCache.addDeferredTesr(sectionGridIndex, gridPos);
        bottomCapCache.addDeferredTesr(sectionGridIndex, gridPos);
    }

    @Nonnull
    public PreviewFrustum getFrustum() {
        return frustum;
    }

    /**
     * Renders the active in-world preview during {@code RenderWorldLastEvent}.
     *
     * @param visualPreRotateDegrees temporary visual yaw delta while rotation debounce is pending (0 when idle).
     */
    public void render(@Nonnull WorldPreviewPlacement placement,
                       float partialTicks,
                       float visualPreRotateDegrees,
                       @Nonnull WorldPreviewManager manager) {
        Minecraft mc = Minecraft.getMinecraft();
        Entity rView = mc.getRenderViewEntity();
        if (rView == null) {
            rView = mc.player;
        }
        if (rView == null || mc.world == null) {
            return;
        }

        final double camX = rView.lastTickPosX + (rView.posX - rView.lastTickPosX) * partialTicks;
        final double camY = rView.lastTickPosY + (rView.posY - rView.lastTickPosY) * partialTicks;
        final double camZ = rView.lastTickPosZ + (rView.posZ - rView.lastTickPosZ) * partialTicks;

        final PreviewVoxelGrid initialGrid = this.grid;
        final int yOffset = initialGrid != null ? initialGrid.getYOffset() : 0;
        final int renderOriginX = placement.getRenderOriginX();
        final int renderOriginY = placement.getRenderOriginY(yOffset);
        final int renderOriginZ = placement.getRenderOriginZ();

        // Save OptiFine / shader program and lightmap state
        boolean shadersSupported = OpenGlHelper.areShadersSupported();
        int savedProgram = shadersSupported ? getCurrentProgramSafe() : 0;
        float savedLightX = OpenGlHelper.lastBrightnessX;
        float savedLightY = OpenGlHelper.lastBrightnessY;
        boolean enabledLightmap = false;

        GlStateManager.pushMatrix();
        try {
            if (shadersSupported && savedProgram != 0) {
                OpenGlHelper.glUseProgram(0);
            }

            // World-space -> structure grid-local coordinate transform (zero VBO recompile on move!)
            GlStateManager.translate(renderOriginX - camX, renderOriginY - camY, renderOriginZ - camZ);

            // Instant visual feedback while rotation debounce is pending
            if (Math.abs(visualPreRotateDegrees) > 0.01f) {
                GlStateManager.translate(0.5, yOffset + 0.5, 0.5);
                GlStateManager.rotate(visualPreRotateDegrees, 0.0F, 1.0F, 0.0F);
                GlStateManager.translate(-0.5, -(yOffset + 0.5), -0.5);
            }

            // Extract grid-local frustum planes and exact camera eye position (-R^T * t)
            extractGlFrustum();
            float eyeLocalX = -(modelViewMatrix[0] * modelViewMatrix[12] + modelViewMatrix[1] * modelViewMatrix[13] + modelViewMatrix[2] * modelViewMatrix[14]);
            float eyeLocalY = -(modelViewMatrix[4] * modelViewMatrix[12] + modelViewMatrix[5] * modelViewMatrix[13] + modelViewMatrix[6] * modelViewMatrix[14]);
            float eyeLocalZ = -(modelViewMatrix[8] * modelViewMatrix[12] + modelViewMatrix[9] * modelViewMatrix[13] + modelViewMatrix[10] * modelViewMatrix[14]);

            float renderDistBlocks = Math.max(64.0f, mc.gameSettings.renderDistanceChunks * 16.0f + 32.0f);

            // Drive per-frame manager work (prioritized snapshots, budgeted uploads, per-section layer tile dispatch)
            manager.processFrameWork(mc.world, mc.player, frustum, eyeLocalX, eyeLocalY, eyeLocalZ, renderDistBlocks);

            final PreviewVoxelGrid currentGrid = this.grid;
            if (currentGrid == null) {
                return;
            }
            if (currentGrid.getYOffset() != yOffset) {
                GlStateManager.translate(0.0, yOffset - currentGrid.getYOffset(), 0.0);
                extractGlFrustum();
                eyeLocalX = -(modelViewMatrix[0] * modelViewMatrix[12] + modelViewMatrix[1] * modelViewMatrix[13] + modelViewMatrix[2] * modelViewMatrix[14]);
                eyeLocalY = -(modelViewMatrix[4] * modelViewMatrix[12] + modelViewMatrix[5] * modelViewMatrix[13] + modelViewMatrix[6] * modelViewMatrix[14]);
                eyeLocalZ = -(modelViewMatrix[8] * modelViewMatrix[12] + modelViewMatrix[9] * modelViewMatrix[13] + modelViewMatrix[10] * modelViewMatrix[14]);
            }

            // Configure base render state
            mc.renderEngine.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
            GlStateManager.enableTexture2D();
            GlStateManager.enableDepth();
            GlStateManager.enableCull();
            GlStateManager.disableLighting();
            GlStateManager.enableAlpha();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

            // Lightmap setup: fake fullbright vs real-world ambient lightmap (restored unconditionally in finally)
            mc.entityRenderer.enableLightmap();
            enabledLightmap = true;
            if (MMCEUConfig.current.preview.worldPreviewFakeLighting) {
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0F, 240.0F);
            } else {
                int combined = sampleWorldAmbientLight(mc.world, placement.getOriginPos(), mc.player.getPosition());
                float blockL = (float) (combined & 0xFFFF);
                float skyL = (float) ((combined >>> 16) & 0xFFFF);
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, blockL, skyL);
            }

            // Determine active Y-slicing bounds
            WorldPreviewPlacement.LayerMode mode = placement.getLayerMode();
            int minGridY = placement.getEffectiveMinGridY(currentGrid);
            int maxGridY = placement.getEffectiveMaxGridY(currentGrid);
            int worldMinY = currentGrid.getWorldMin().getY();
            int worldMaxY = currentGrid.getWorldMax().getY();

            boolean wantSingleLayer = (mode == WorldPreviewPlacement.LayerMode.SINGLE_LAYER)
                || (mode == WorldPreviewPlacement.LayerMode.LAYER_RANGE && minGridY == maxGridY);
            boolean wantTopCap = !wantSingleLayer && maxGridY < worldMaxY;
            boolean wantBottomCap = !wantSingleLayer && minGridY > worldMinY;

            // Camera-eye-side epsilon prevents overhanging cut-plane double-blending while keeping
            // exposed lower/upper terrace faces intact (using exact eyeLocalY, not player feet!).
            double topClipWithCapBlock    = eyeLocalY >= maxGridY ? (maxGridY + 0.0002) : (maxGridY - 0.0002);
            double topClipNoCapBlock      = maxGridY + 1.001;
            double bottomClipWithCapBlock = eyeLocalY <= (minGridY + 1.0) ? (minGridY + 1.0 - 0.0002) : (minGridY + 1.0 + 0.0002);
            double bottomClipNoCapBlock   = minGridY - 0.001;

            double topClipWithCapOv    = eyeLocalY >= maxGridY ? (maxGridY + 0.0025) : (maxGridY - 0.0025);
            double topClipNoCapOv      = maxGridY + 1.004;
            double bottomClipWithCapOv = eyeLocalY <= (minGridY + 1.0) ? (minGridY + 1.0 - 0.0025) : (minGridY + 1.0 + 0.0025);
            double bottomClipNoCapOv   = minGridY - 0.004;

            boolean skipFrustum = Math.abs(visualPreRotateDegrees) > 0.01f;
            float maxDistSq = renderDistBlocks * renderDistBlocks;

            unclippedSectionsScratch.clear();
            clippedSectionsScratch.clear();
            clippedSectionFlags.clear();
            translucentItemsScratch.clear();
            unclippedOverlaysScratch.clear();
            clippedOverlaysScratch.clear();
            clippedOverlayFlags.clear();
            capMeshesScratch.clear();
            capOverlaysScratch.clear();
            visibleTesrScratch.clear();

            LayerCache.LayerEntry singleEntry = wantSingleLayer ? singleLayerCache.getEntry(minGridY) : null;
            LayerCache.LayerEntry topEntry    = wantTopCap ? topCapCache.getEntry(maxGridY) : null;
            LayerCache.LayerEntry bottomEntry = wantBottomCap ? bottomCapCache.getEntry(minGridY) : null;

            boolean anyFallbackVisible = false;
            if (sectionMeshes != null && sectionOverlays != null) {
                int[] nonEmpty = currentGrid.getNonEmptySectionIndices();
                for (int i = 0; i < nonEmpty.length; i++) {
                    int idx = nonEmpty[i];
                    PreviewSubChunk sec = currentGrid.getSectionByGridIndex(idx);
                    if (sec == null) {
                        continue;
                    }
                    float sMinX = sec.originX;
                    float sMinY = sec.originY;
                    float sMinZ = sec.originZ;
                    float sMaxX = sMinX + 16.0f;
                    float sMaxY = sMinY + 16.0f;
                    float sMaxZ = sMinZ + 16.0f;

                    // Coarse Y-slice cull
                    if (sMaxY <= minGridY || sMinY > maxGridY) {
                        continue;
                    }

                    // Render-distance sphere cull (replaces old 32-block hard delete)
                    float dx = (sMinX + 8.0f) - eyeLocalX;
                    float dy = (sMinY + 8.0f) - eyeLocalY;
                    float dz = (sMinZ + 8.0f) - eyeLocalZ;
                    float secDistSq = dx * dx + dy * dy + dz * dz;
                    if (secDistSq > maxDistSq + 256.0f) {
                        continue;
                    }

                    if (wantSingleLayer) {
                        // Frustum-cull the exact 16x1x16 slice tile
                        if (!skipFrustum && !frustum.intersectsAABB(sMinX, minGridY, sMinZ, sMaxX, minGridY + 1.0f, sMaxZ)) {
                            continue;
                        }
                        if (singleEntry != null && singleEntry.isCompiled(idx)) {
                            collectLayerTileForRender(singleEntry, idx, sMinX, minGridY, sMinZ, eyeLocalX, eyeLocalY, eyeLocalZ);
                        } else {
                            // Zero-flicker fallback while this tile compiles in background
                            byte flags = (byte) (CLIP_TOP_NO_CAP | CLIP_BOTTOM_NO_CAP);
                            collect3DSectionForRender(idx, flags, secDistSq, minGridY, maxGridY);
                            anyFallbackVisible = true;
                        }
                        continue;
                    }

                    // Frustum cull 3D section
                    if (!skipFrustum && !frustum.intersectsAABB(sMinX, sMinY, sMinZ, sMaxX, sMaxY, sMaxZ)) {
                        continue;
                    }

                    boolean straddlesTop    = wantTopCap && (sec.originY <= maxGridY && (sec.originY + 16) > maxGridY);
                    boolean straddlesBottom = wantBottomCap && (sec.originY <= minGridY && (sec.originY + 16) > minGridY);

                    boolean hasTopTile    = straddlesTop && topEntry != null && topEntry.isCompiled(idx);
                    boolean hasBottomTile = straddlesBottom && bottomEntry != null && bottomEntry.isCompiled(idx);

                    if (hasTopTile) {
                        collectLayerTileForRender(topEntry, idx, sMinX, maxGridY, sMinZ, eyeLocalX, eyeLocalY, eyeLocalZ);
                    }
                    if (hasBottomTile) {
                        collectLayerTileForRender(bottomEntry, idx, sMinX, minGridY, sMinZ, eyeLocalX, eyeLocalY, eyeLocalZ);
                    }

                    // Compute remaining 3D Y-range inside this section after subtracting compiled cap rows
                    int sec3DMinY = Math.max(sec.originY, hasBottomTile ? (minGridY + 1) : minGridY);
                    int sec3DMaxY = Math.min(sec.originY + 15, hasTopTile ? (maxGridY - 1) : maxGridY);
                    if (sec3DMinY > sec3DMaxY) {
                        // Entire visible portion of this section is already covered by cap tiles!
                        continue;
                    }

                    byte clipFlags = CLIP_NONE;
                    if (straddlesTop) {
                        clipFlags |= hasTopTile ? CLIP_TOP_WITH_CAP : CLIP_TOP_NO_CAP;
                    }
                    if (straddlesBottom) {
                        clipFlags |= hasBottomTile ? CLIP_BOTTOM_WITH_CAP : CLIP_BOTTOM_NO_CAP;
                    }
                    collect3DSectionForRender(idx, clipFlags, secDistSq, sec3DMinY, sec3DMaxY);
                    anyFallbackVisible = true;
                }
            }

            // Fallback mesh clip flags (only used if rare modded blocks failed worker compilation)
            boolean drawFallback = anyFallbackVisible && fallbackMesh != null;
            byte fallbackFlags = CLIP_NONE;
            if (drawFallback) {
                if (wantSingleLayer) {
                    fallbackFlags = (byte) (CLIP_TOP_NO_CAP | CLIP_BOTTOM_NO_CAP);
                } else {
                    if (wantTopCap) {
                        fallbackFlags |= (topEntry != null ? CLIP_TOP_WITH_CAP : CLIP_TOP_NO_CAP);
                    }
                    if (wantBottomCap) {
                        fallbackFlags |= (bottomEntry != null ? CLIP_BOTTOM_WITH_CAP : CLIP_BOTTOM_NO_CAP);
                    }
                }
                if (fallbackMesh.hasLayer(TRANSLUCENT_IDX)) {
                    float fdx = (fallbackMesh.getMinX() + fallbackMesh.getMaxX()) * 0.5f - eyeLocalX;
                    float fdy = (fallbackMesh.getMinY() + fallbackMesh.getMaxY()) * 0.5f - eyeLocalY;
                    float fdz = (fallbackMesh.getMinZ() + fallbackMesh.getMaxZ()) * 0.5f - eyeLocalZ;
                    translucentItemsScratch.add(new TranslucentDrawItem(fallbackMesh, fallbackFlags, fdx * fdx + fdy * fdy + fdz * fdz));
                }
            }

            // ---- PASS 1: Ghost Blocks (SOLID / CUTOUT_MIPPED / CUTOUT) ----
            float ghostAlpha = MathHelper.clamp(MMCEUConfig.current.preview.worldPreviewGhostAlpha, 0.15F, 1.0F);
            renderGhostOpaqueAndCutoutPass(
                ghostAlpha, drawFallback, fallbackFlags,
                topClipWithCapBlock, topClipNoCapBlock, bottomClipWithCapBlock, bottomClipNoCapBlock
            );

            // ---- PASS 2: Translucent Ghost Blocks (standard SRC_ALPHA + scaled vertex alpha, sorted farthest-first) ----
            renderGhostTranslucentPass(
                topClipWithCapBlock, topClipNoCapBlock, bottomClipWithCapBlock, bottomClipNoCapBlock
            );

            // Disable lightmap before pure-color overlays, bounding boxes, and TESRs
            mc.entityRenderer.disableLightmap();
            enabledLightmap = false;

            // ---- PASS 3: Verification Error Overlays ----
            if (MMCEUConfig.current.preview.worldPreviewShowErrorOverlays && placement.isPlaced()
                && (!unclippedOverlaysScratch.isEmpty() || !clippedOverlaysScratch.isEmpty() || !capOverlaysScratch.isEmpty())) {
                renderErrorOverlaysPass(
                    topClipWithCapOv, topClipNoCapOv, bottomClipWithCapOv, bottomClipNoCapOv
                );
            }

            // ---- PASS 3b: Bounding Box & Controller Anchor Box ----
            if (placement.isPlacing() || MMCEUConfig.current.preview.worldPreviewShowBoundingBox) {
                renderStructureFrames(currentGrid, placement, minGridY, maxGridY);
            }

            // ---- PASS 4: Budgeted TESRs (MISSING blocks only) ----
            if (!visibleTesrScratch.isEmpty() && MMCEUConfig.current.preview.worldPreviewMaxTesrPerFrame > 0) {
                renderBudgetedTesrs(currentGrid, eyeLocalX, eyeLocalY, eyeLocalZ, skipFrustum, partialTicks);
            }
        } finally {
            // Guaranteed strict GL & lightmap state restoration for OptiFine & other mods
            GL11.glDisable(GL11.GL_CLIP_PLANE0);
            GL11.glDisable(GL11.GL_CLIP_PLANE1);
            GlStateManager.colorMask(true, true, true, true);
            GlStateManager.depthMask(true);
            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.doPolygonOffset(0.0F, 0.0F);
            GlStateManager.disablePolygonOffset();
            GlStateManager.disableBlend();
            GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO
            );
            try {
                GL14.glBlendColor(1.0F, 1.0F, 1.0F, 1.0F);
            } catch (Throwable ignored) {
            }
            GlStateManager.enableTexture2D();
            GlStateManager.enableDepth();
            GlStateManager.enableCull();
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1F);
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GlStateManager.glLineWidth(1.0F);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, savedLightX, savedLightY);
            if (enabledLightmap) {
                mc.entityRenderer.disableLightmap();
            }

            if (shadersSupported && savedProgram != 0) {
                OpenGlHelper.glUseProgram(savedProgram);
            }
            GlStateManager.popMatrix();
        }
    }

    private void collectLayerTileForRender(@Nonnull LayerCache.LayerEntry entry,
                                           int secIdx,
                                           float sMinX, int tileGridY, float sMinZ,
                                           float eyeLocalX, float eyeLocalY, float eyeLocalZ) {
        SectionGpuMesh tileMesh = entry.getTileMesh(secIdx);
        if (tileMesh != null) {
            capMeshesScratch.add(tileMesh);
            if (tileMesh.hasLayer(TRANSLUCENT_IDX)) {
                float dx = (sMinX + 8.0f) - eyeLocalX;
                float dy = (tileGridY + 0.5f) - eyeLocalY;
                float dz = (sMinZ + 8.0f) - eyeLocalZ;
                translucentItemsScratch.add(new TranslucentDrawItem(tileMesh, CLIP_NONE, dx * dx + dy * dy + dz * dz));
            }
            List<BlockPos> tesrs = tileMesh.getTesrPositions();
            if (!tesrs.isEmpty()) {
                visibleTesrScratch.addAll(tesrs);
            }
        }
        SectionGpuMesh.HighlightGpuMesh tileOverlay = entry.getTileOverlay(secIdx);
        if (tileOverlay != null && !tileOverlay.isEmpty()) {
            capOverlaysScratch.add(tileOverlay);
        }
    }

    private void collect3DSectionForRender(int secIdx,
                                           byte clipFlags,
                                           float secDistSq,
                                           int allowedMinY,
                                           int allowedMaxY) {
        SectionGpuMesh mesh = sectionMeshes != null ? sectionMeshes[secIdx] : null;
        if (mesh != null) {
            if (clipFlags == CLIP_NONE) {
                unclippedSectionsScratch.add(mesh);
            } else {
                clippedSectionsScratch.add(mesh);
                clippedSectionFlags.add(clipFlags);
            }
            if (mesh.hasLayer(TRANSLUCENT_IDX)) {
                translucentItemsScratch.add(new TranslucentDrawItem(mesh, clipFlags, secDistSq));
            }
            List<BlockPos> tesrs = mesh.getTesrPositions();
            if (!tesrs.isEmpty()) {
                for (int t = 0, nt = tesrs.size(); t < nt; t++) {
                    BlockPos tp = tesrs.get(t);
                    int ty = tp.getY();
                    if (ty >= allowedMinY && ty <= allowedMaxY) {
                        visibleTesrScratch.add(tp);
                    }
                }
            }
        }

        SectionGpuMesh.HighlightGpuMesh ov = sectionOverlays != null ? sectionOverlays[secIdx] : null;
        if (ov != null && !ov.isEmpty()) {
            if (clipFlags == CLIP_NONE) {
                unclippedOverlaysScratch.add(ov);
            } else {
                clippedOverlaysScratch.add(ov);
                clippedOverlayFlags.add(clipFlags);
            }
        }
    }

    private void renderGhostOpaqueAndCutoutPass(float ghostAlpha,
                                                boolean drawFallback,
                                                byte fallbackFlags,
                                                double topClipWithCap, double topClipNoCap,
                                                double bottomClipWithCap, double bottomClipNoCap) {
        if (unclippedSectionsScratch.isEmpty() && clippedSectionsScratch.isEmpty()
            && capMeshesScratch.isEmpty() && !drawFallback) {
            return;
        }

        boolean opaqueMode = ghostAlpha >= 0.99F;
        if (opaqueMode) {
            GlStateManager.colorMask(true, true, true, true);
            GlStateManager.depthMask(true);
            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.disableBlend();
            GlStateManager.shadeModel(GL11.GL_FLAT);

            beginBlockVertexState();
            GlStateManager.disableAlpha();
            drawLayerSectionsAndCaps(SOLID_IDX, drawFallback, fallbackFlags, false, false,
                topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
            GlStateManager.enableAlpha();
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1F);
            drawLayerSectionsAndCaps(CUTOUT_MIPPED_IDX, drawFallback, fallbackFlags, false, false,
                topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
            drawLayerSectionsAndCaps(CUTOUT_IDX, drawFallback, fallbackFlags, false, false,
                topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
            endBlockVertexState();
            return;
        }

        // Litematica Two-Pass Depth Pre-Pass + GL_CONSTANT_ALPHA (ghost-free true translucency for opaque/cutout)
        GlStateManager.doPolygonOffset(-1.0F, -1.0F);
        GlStateManager.enablePolygonOffset();

        // Pass 1a: Depth Pre-Pass
        GlStateManager.colorMask(false, false, false, false);
        GlStateManager.depthMask(true);
        GlStateManager.depthFunc(GL11.GL_LEQUAL);
        GlStateManager.disableBlend();

        GlStateManager.disableAlpha();
        GlStateManager.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        drawLayerSectionsAndCaps(SOLID_IDX, drawFallback, fallbackFlags, true, false,
            topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);
        GlStateManager.glDisableClientState(GL11.GL_VERTEX_ARRAY);

        GlStateManager.enableAlpha();
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1F);
        GlStateManager.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        drawLayerSectionsAndCaps(CUTOUT_MIPPED_IDX, drawFallback, fallbackFlags, false, true,
            topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
        drawLayerSectionsAndCaps(CUTOUT_IDX, drawFallback, fallbackFlags, false, true,
            topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);
        GlStateManager.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        GlStateManager.glDisableClientState(GL11.GL_VERTEX_ARRAY);

        // Pass 1b: Color Blend Pass (draw strictly where depth == pre-passed outer surface)
        GlStateManager.colorMask(true, true, true, true);
        GlStateManager.depthMask(false);
        GlStateManager.depthFunc(GL11.GL_EQUAL);
        GlStateManager.enableBlend();
        GL14.glBlendColor(1.0F, 1.0F, 1.0F, ghostAlpha);
        GlStateManager.tryBlendFuncSeparate(
            GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA,
            GL11.GL_ONE, GL11.GL_ZERO
        );
        GlStateManager.shadeModel(GL11.GL_FLAT);

        beginBlockVertexState();
        GlStateManager.disableAlpha();
        drawLayerSectionsAndCaps(SOLID_IDX, drawFallback, fallbackFlags, false, false,
            topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
        GlStateManager.enableAlpha();
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1F);
        drawLayerSectionsAndCaps(CUTOUT_MIPPED_IDX, drawFallback, fallbackFlags, false, false,
            topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
        drawLayerSectionsAndCaps(CUTOUT_IDX, drawFallback, fallbackFlags, false, false,
            topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
        endBlockVertexState();

        GlStateManager.doPolygonOffset(0.0F, 0.0F);
        GlStateManager.disablePolygonOffset();
        GlStateManager.depthFunc(GL11.GL_LEQUAL);
    }

    private void drawLayerSectionsAndCaps(int layerIdx,
                                          boolean drawFallback,
                                          byte fallbackFlags,
                                          boolean depthOnly,
                                          boolean depthAlphaTest,
                                          double topClipWithCap, double topClipNoCap,
                                          double bottomClipWithCap, double bottomClipNoCap) {
        // 1. Unclipped 3D sections + cap tiles (ZERO clip planes!)
        for (int i = 0, n = unclippedSectionsScratch.size(); i < n; i++) {
            drawMeshLayer(unclippedSectionsScratch.get(i), layerIdx, depthOnly, depthAlphaTest);
        }
        for (int i = 0, n = capMeshesScratch.size(); i < n; i++) {
            drawMeshLayer(capMeshesScratch.get(i), layerIdx, depthOnly, depthAlphaTest);
        }

        // 2. Boundary-straddling 3D sections (per-section exact clip flags)
        byte activeFlags = CLIP_NONE;
        for (int i = 0, n = clippedSectionsScratch.size(); i < n; i++) {
            SectionGpuMesh mesh = clippedSectionsScratch.get(i);
            if (!mesh.hasLayer(layerIdx)) {
                continue;
            }
            byte needed = clippedSectionFlags.getByte(i);
            if (needed != activeFlags) {
                applyClipFlags(needed, topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
                activeFlags = needed;
            }
            drawMeshLayer(mesh, layerIdx, depthOnly, depthAlphaTest);
        }

        if (drawFallback && fallbackMesh != null && fallbackMesh.hasLayer(layerIdx)) {
            if (fallbackFlags != activeFlags) {
                applyClipFlags(fallbackFlags, topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
                activeFlags = fallbackFlags;
            }
            drawMeshLayer(fallbackMesh, layerIdx, depthOnly, depthAlphaTest);
        }

        if (activeFlags != CLIP_NONE) {
            clearClipPlanes();
        }
    }

    private static void drawMeshLayer(SectionGpuMesh mesh, int layerIdx, boolean depthOnly, boolean depthAlphaTest) {
        if (!mesh.hasLayer(layerIdx)) {
            return;
        }
        if (depthOnly) {
            mesh.drawLayerDepthOnly(layerIdx);
        } else if (depthAlphaTest) {
            mesh.drawLayerDepthAlphaTest(layerIdx);
        } else {
            mesh.drawLayerBound(layerIdx);
        }
    }

    private void renderGhostTranslucentPass(double topClipWithCap, double topClipNoCap,
                                            double bottomClipWithCap, double bottomClipNoCap) {
        if (translucentItemsScratch.isEmpty()) {
            return;
        }

        // Sort farthest-first across both 3D sections and layer tiles
        if (translucentItemsScratch.size() > 1) {
            translucentItemsScratch.sort((a, b) -> Float.compare(b.distSq, a.distSq));
        }

        GlStateManager.colorMask(true, true, true, true);
        GlStateManager.depthMask(false);
        GlStateManager.depthFunc(GL11.GL_LEQUAL);
        GlStateManager.enableBlend();
        GlStateManager.enableAlpha();
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.05F);
        GlStateManager.shadeModel(GL11.GL_SMOOTH);

        // Always use standard SRC_ALPHA blending so texture transparency (stained glass, fluids, pipes)
        // is preserved; ghostAlpha intensity is baked into TRANSLUCENT vertex alpha at compile time.
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO
        );

        beginBlockVertexState();
        byte activeFlags = CLIP_NONE;
        for (int i = 0, n = translucentItemsScratch.size(); i < n; i++) {
            TranslucentDrawItem item = translucentItemsScratch.get(i);
            if (item.clipFlags != activeFlags) {
                applyClipFlags(item.clipFlags, topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
                activeFlags = item.clipFlags;
            }
            item.mesh.drawLayerBound(TRANSLUCENT_IDX);
        }
        if (activeFlags != CLIP_NONE) {
            clearClipPlanes();
        }
        endBlockVertexState();
    }

    private void renderErrorOverlaysPass(double topClipWithCap, double topClipNoCap,
                                         double bottomClipWithCap, double bottomClipNoCap) {
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO
        );
        GlStateManager.enableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.depthFunc(GL11.GL_LEQUAL);
        GlStateManager.enableCull();

        GlStateManager.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        GlStateManager.glEnableClientState(GL11.GL_COLOR_ARRAY);

        // Exposed error faces
        GlStateManager.doPolygonOffset(-1.5F, -1.5F);
        GlStateManager.enablePolygonOffset();
        drawOverlayList(true, topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
        GlStateManager.doPolygonOffset(0.0F, 0.0F);
        GlStateManager.disablePolygonOffset();

        // Crisp outer-silhouette error wireframe edges
        GlStateManager.glLineWidth(2.0F);
        drawOverlayList(false, topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);

        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);
        GlStateManager.glDisableClientState(GL11.GL_COLOR_ARRAY);
        GlStateManager.glDisableClientState(GL11.GL_VERTEX_ARRAY);
        GlStateManager.glLineWidth(1.0F);
        GlStateManager.enableTexture2D();
    }

    private void drawOverlayList(boolean quads,
                                 double topClipWithCap, double topClipNoCap,
                                 double bottomClipWithCap, double bottomClipNoCap) {
        for (int i = 0, n = unclippedOverlaysScratch.size(); i < n; i++) {
            SectionGpuMesh.HighlightGpuMesh ov = unclippedOverlaysScratch.get(i);
            if (quads) {
                if (ov.hasQuads()) ov.drawBound();
            } else {
                if (ov.hasLines()) ov.drawLinesBound();
            }
        }
        for (int i = 0, n = capOverlaysScratch.size(); i < n; i++) {
            SectionGpuMesh.HighlightGpuMesh ov = capOverlaysScratch.get(i);
            if (quads) {
                if (ov.hasQuads()) ov.drawBound();
            } else {
                if (ov.hasLines()) ov.drawLinesBound();
            }
        }

        byte activeFlags = CLIP_NONE;
        for (int i = 0, n = clippedOverlaysScratch.size(); i < n; i++) {
            SectionGpuMesh.HighlightGpuMesh ov = clippedOverlaysScratch.get(i);
            if (quads ? !ov.hasQuads() : !ov.hasLines()) {
                continue;
            }
            byte needed = clippedOverlayFlags.getByte(i);
            if (needed != activeFlags) {
                applyClipFlags(needed, topClipWithCap, topClipNoCap, bottomClipWithCap, bottomClipNoCap);
                activeFlags = needed;
            }
            if (quads) {
                ov.drawBound();
            } else {
                ov.drawLinesBound();
            }
        }
        if (activeFlags != CLIP_NONE) {
            clearClipPlanes();
        }
    }

    private static void applyClipFlags(byte flags,
                                       double topClipWithCap, double topClipNoCap,
                                       double bottomClipWithCap, double bottomClipNoCap) {
        if ((flags & CLIP_TOP_WITH_CAP) != 0) {
            enableTopClipPlane(topClipWithCap);
        } else if ((flags & CLIP_TOP_NO_CAP) != 0) {
            enableTopClipPlane(topClipNoCap);
        } else {
            GL11.glDisable(GL11.GL_CLIP_PLANE0);
        }

        if ((flags & CLIP_BOTTOM_WITH_CAP) != 0) {
            enableBottomClipPlane(bottomClipWithCap);
        } else if ((flags & CLIP_BOTTOM_NO_CAP) != 0) {
            enableBottomClipPlane(bottomClipNoCap);
        } else {
            GL11.glDisable(GL11.GL_CLIP_PLANE1);
        }
    }

    private static void clearClipPlanes() {
        GL11.glDisable(GL11.GL_CLIP_PLANE0);
        GL11.glDisable(GL11.GL_CLIP_PLANE1);
    }

    private void renderStructureFrames(@Nonnull PreviewVoxelGrid currentGrid,
                                       @Nonnull WorldPreviewPlacement placement,
                                       int minGridY,
                                       int maxGridY) {
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO
        );
        GlStateManager.enableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.depthFunc(GL11.GL_LEQUAL);

        // Overall structure AABB wireframe
        BlockPos wMin = currentGrid.getWorldMin();
        BlockPos wMax = currentGrid.getWorldMax();
        float br, bg, bb, ba;
        if (placement.isPlacing()) {
            br = 0.25F; bg = 0.85F; bb = 1.00F; ba = 0.80F;
        } else if (placement.isLocked()) {
            br = 1.00F; bg = 0.78F; bb = 0.25F; ba = 0.55F;
        } else {
            br = 0.65F; bg = 0.88F; bb = 1.00F; ba = 0.45F;
        }
        drawWireframeBox(
            wMin.getX(), wMin.getY(), wMin.getZ(),
            wMax.getX() + 1.0, wMax.getY() + 1.0, wMax.getZ() + 1.0,
            0.008, br, bg, bb, ba, placement.isPlacing() ? 2.0F : 1.5F
        );

        // Controller anchor highlight box (green; bright locked green when snapped)
        BlockPos ctrl = currentGrid.getControllerWorldPos();
        if (ctrl.getY() >= minGridY && ctrl.getY() <= maxGridY) {
            boolean snapped = placement.isSnappedToController();
            float cr = snapped ? 0.15F : 0.20F;
            float cg = snapped ? 1.00F : 0.95F;
            float cb = snapped ? 0.35F : 0.45F;
            drawSolidBox(ctrl.getX(), ctrl.getY(), ctrl.getZ(), 0.006, cr, cg, cb, snapped ? 0.30F : 0.18F);
            drawWireframeBox(
                ctrl.getX(), ctrl.getY(), ctrl.getZ(),
                ctrl.getX() + 1.0, ctrl.getY() + 1.0, ctrl.getZ() + 1.0,
                0.008, cr, cg, cb, 0.95F, snapped ? 2.8F : 2.2F
            );
        }

        GlStateManager.enableTexture2D();
    }

    private void renderBudgetedTesrs(@Nonnull PreviewVoxelGrid currentGrid,
                                     float localCamX,
                                     float localCamY,
                                     float localCamZ,
                                     boolean skipFrustum,
                                     float partialTicks) {
        final int maxTesrs = Math.max(0, MMCEUConfig.current.preview.worldPreviewMaxTesrPerFrame);
        if (maxTesrs == 0 || visibleTesrScratch.isEmpty()) {
            return;
        }

        // Frustum-filter & sort nearest first
        List<BlockPos> filtered = new ArrayList<>(Math.min(visibleTesrScratch.size(), maxTesrs * 2));
        for (int i = 0, n = visibleTesrScratch.size(); i < n; i++) {
            BlockPos p = visibleTesrScratch.get(i);
            if (skipFrustum || frustum.containsPoint(p.getX() + 0.5f, p.getY() + 0.5f, p.getZ() + 0.5f, 1.5f)) {
                filtered.add(p);
            }
        }
        if (filtered.isEmpty()) {
            return;
        }
        if (filtered.size() > maxTesrs) {
            filtered.sort(Comparator.comparingDouble(p -> {
                double dx = p.getX() + 0.5 - localCamX;
                double dy = p.getY() + 0.5 - localCamY;
                double dz = p.getZ() + 0.5 - localCamZ;
                return dx * dx + dy * dy + dz * dz;
            }));
        }

        int limit = Math.min(filtered.size(), maxTesrs);
        // Explicitly clear leftover blend/color state from overlay/frame passes
        GlStateManager.disableBlend();
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO
        );
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.depthMask(true);
        GlStateManager.enableDepth();
        GlStateManager.depthFunc(GL11.GL_LEQUAL);
        GlStateManager.enableCull();
        GlStateManager.enableTexture2D();
        RenderHelper.enableStandardItemLighting();

        try {
            for (int pass = 0; pass <= 1; pass++) {
                ForgeHooksClient.setRenderPass(pass);
                if (pass == 0) {
                    GlStateManager.disableBlend();
                } else {
                    GlStateManager.enableBlend();
                    GlStateManager.tryBlendFuncSeparate(
                        GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                        GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO
                    );
                }
                for (int i = 0; i < limit; i++) {
                    BlockPos pos = filtered.get(i);
                    TileEntity te = currentGrid.getTileEntity(pos.getX(), pos.getY(), pos.getZ());
                    if (te == null || te instanceof TileController) {
                        continue;
                    }
                    if (!te.shouldRenderInPass(pass)) {
                        continue;
                    }
                    try {
                        TileEntityRendererDispatcher.instance.render(te, pos.getX(), pos.getY(), pos.getZ(), partialTicks);
                    } catch (Throwable t) {
                        if (LOGGED_TESR_ERR.add(te.getClass())) {
                            MMCEUMod.LOG.warn("[MMCE-WorldPreview] Isolated TESR exception for {} (logged once): {}",
                                te.getClass().getName(), t.getMessage());
                        }
                    }
                }
            }
        } finally {
            ForgeHooksClient.setRenderPass(-1);
            RenderHelper.disableStandardItemLighting();
            GlStateManager.disableBlend();
            Minecraft.getMinecraft().renderEngine.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
            GlStateManager.disableLighting();
        }
    }

    private static int sampleWorldAmbientLight(@Nonnull World world,
                                               @Nonnull BlockPos originPos,
                                               @Nonnull BlockPos playerPos) {
        int lightA = world.isBlockLoaded(originPos) ? world.getCombinedLight(originPos, 0) : 0;
        int lightB = world.isBlockLoaded(playerPos) ? world.getCombinedLight(playerPos, 0) : 0;
        int blockL = Math.max(lightA & 0xFFFF, lightB & 0xFFFF);
        int skyL = Math.max((lightA >>> 16) & 0xFFFF, (lightB >>> 16) & 0xFFFF);
        return (skyL << 16) | blockL;
    }

    private static long getMaxVramBytes() {
        return Math.max(64L, (long) MMCEUConfig.current.preview.previewVramBudgetMB) * 1024L * 1024L;
    }

    private void extractGlFrustum() {
        GL_PROJ_BUF.clear();
        GL_MV_BUF.clear();
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, GL_PROJ_BUF);
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, GL_MV_BUF);
        GL_PROJ_BUF.get(projMatrix);
        GL_MV_BUF.get(modelViewMatrix);
        frustum.extract(projMatrix, modelViewMatrix);
    }

    private static void enableTopClipPlane(double maxY) {
        CLIP_PLANE_BUF.clear();
        CLIP_PLANE_BUF.put(0.0);
        CLIP_PLANE_BUF.put(-1.0);
        CLIP_PLANE_BUF.put(0.0);
        CLIP_PLANE_BUF.put(maxY);
        CLIP_PLANE_BUF.flip();
        GL11.glClipPlane(GL11.GL_CLIP_PLANE0, CLIP_PLANE_BUF);
        GL11.glEnable(GL11.GL_CLIP_PLANE0);
    }

    private static void enableBottomClipPlane(double minY) {
        CLIP_PLANE_BUF.clear();
        CLIP_PLANE_BUF.put(0.0);
        CLIP_PLANE_BUF.put(1.0);
        CLIP_PLANE_BUF.put(0.0);
        CLIP_PLANE_BUF.put(-minY);
        CLIP_PLANE_BUF.flip();
        GL11.glClipPlane(GL11.GL_CLIP_PLANE1, CLIP_PLANE_BUF);
        GL11.glEnable(GL11.GL_CLIP_PLANE1);
    }

    /**
     * Enables block VBO vertex attributes while keeping lightmap texcoord array disabled so
     * {@link OpenGlHelper#setLightmapTextureCoords} controls fake-vs-ambient lighting cleanly.
     */
    private static void beginBlockVertexState() {
        GlStateManager.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.glEnableClientState(GL11.GL_COLOR_ARRAY);
    }

    private static void endBlockVertexState() {
        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);
        GlStateManager.glDisableClientState(GL11.GL_VERTEX_ARRAY);
        GlStateManager.glDisableClientState(GL11.GL_COLOR_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        GlStateManager.resetColor();
    }

    private static void drawSolidBox(double bx, double by, double bz, double expand,
                                     float r, float g, float b, float a) {
        double x0 = bx - expand, y0 = by - expand, z0 = bz - expand;
        double x1 = bx + 1.0 + expand, y1 = by + 1.0 + expand, z1 = bz + 1.0 + expand;

        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        buf.pos(x0, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x0, y0, z1).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z0).color(r, g, b, a).endVertex();

        buf.pos(x1, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y0, z1).color(r, g, b, a).endVertex();

        buf.pos(x0, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y0, z1).color(r, g, b, a).endVertex();
        buf.pos(x0, y0, z1).color(r, g, b, a).endVertex();

        buf.pos(x0, y1, z0).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z0).color(r, g, b, a).endVertex();

        buf.pos(x0, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y0, z0).color(r, g, b, a).endVertex();

        buf.pos(x0, y0, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y0, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z1).color(r, g, b, a).endVertex();
        tess.draw();
    }

    private static void drawWireframeBox(double minX, double minY, double minZ,
                                         double maxX, double maxY, double maxZ,
                                         double expand,
                                         float r, float g, float b, float a,
                                         float lineWidth) {
        double x0 = minX - expand, y0 = minY - expand, z0 = minZ - expand;
        double x1 = maxX + expand, y1 = maxY + expand, z1 = maxZ + expand;

        GlStateManager.glLineWidth(lineWidth);
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        // Bottom 4
        line(buf, x0, y0, z0, x1, y0, z0, r, g, b, a);
        line(buf, x1, y0, z0, x1, y0, z1, r, g, b, a);
        line(buf, x1, y0, z1, x0, y0, z1, r, g, b, a);
        line(buf, x0, y0, z1, x0, y0, z0, r, g, b, a);
        // Top 4
        line(buf, x0, y1, z0, x1, y1, z0, r, g, b, a);
        line(buf, x1, y1, z0, x1, y1, z1, r, g, b, a);
        line(buf, x1, y1, z1, x0, y1, z1, r, g, b, a);
        line(buf, x0, y1, z1, x0, y1, z0, r, g, b, a);
        // Vertical 4
        line(buf, x0, y0, z0, x0, y1, z0, r, g, b, a);
        line(buf, x1, y0, z0, x1, y1, z0, r, g, b, a);
        line(buf, x1, y0, z1, x1, y1, z1, r, g, b, a);
        line(buf, x0, y0, z1, x0, y1, z1, r, g, b, a);
        tess.draw();
        GlStateManager.glLineWidth(1.0F);
    }

    private static void line(BufferBuilder buf, double x0, double y0, double z0, double x1, double y1, double z1,
                             float r, float g, float b, float a) {
        buf.pos(x0, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
    }

    private static int getCurrentProgramSafe() {
        try {
            return GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public void disposeAllMeshes() {
        if (sectionMeshes != null) {
            for (int i = 0; i < sectionMeshes.length; i++) {
                if (sectionMeshes[i] != null) {
                    sectionMeshes[i].dispose();
                    sectionMeshes[i] = null;
                }
            }
            sectionMeshes = null;
        }
        if (sectionOverlays != null) {
            for (int i = 0; i < sectionOverlays.length; i++) {
                if (sectionOverlays[i] != null) {
                    sectionOverlays[i].dispose();
                    sectionOverlays[i] = null;
                }
            }
            sectionOverlays = null;
        }
        if (fallbackMesh != null) {
            fallbackMesh.dispose();
            fallbackMesh = null;
        }
        fallbacksBySection.clear();
        fallbackMeshDirty = false;
        clearAllLayerCaches();
        sceneGpuBytes = 0L;
        grid = null;
        blockAccess = null;
    }

    public long getSceneGpuBytes() {
        return sceneGpuBytes;
    }

    /**
     * 8-layer LRU cache storing per-section {@code 16x1x16} tile VBOs and overlays so large
     * {@code 160x160} Y-layers stay frustum-culled, incrementally dirtyable, and VRAM-budgeted.
     */
    private static final class LayerCache {
        private final int capacity;
        private final LinkedHashMap<Integer, LayerEntry> entries = new LinkedHashMap<>(16, 0.75f, true);

        LayerCache(int capacity) {
            this.capacity = capacity;
        }

        static final class LayerEntry {
            final Int2ObjectOpenHashMap<SectionGpuMesh>                  tileMeshes       = new Int2ObjectOpenHashMap<>(16);
            final Int2ObjectOpenHashMap<SectionGpuMesh.HighlightGpuMesh> tileOverlays     = new Int2ObjectOpenHashMap<>(8);
            final IntOpenHashSet                                         compiledSections = new IntOpenHashSet(16);
            final IntOpenHashSet                                         staleSections    = new IntOpenHashSet(8);

            boolean isCompiled(int secIdx) {
                return compiledSections.contains(secIdx);
            }

            boolean isFresh(int secIdx) {
                return compiledSections.contains(secIdx) && !staleSections.contains(secIdx);
            }

            @Nullable
            SectionGpuMesh getTileMesh(int secIdx) {
                return tileMeshes.get(secIdx);
            }

            @Nullable
            SectionGpuMesh.HighlightGpuMesh getTileOverlay(int secIdx) {
                return tileOverlays.get(secIdx);
            }

            long disposeAll() {
                long freed = 0L;
                for (SectionGpuMesh m : tileMeshes.values()) {
                    freed += m.getTotalBytes();
                    m.dispose();
                }
                tileMeshes.clear();
                for (SectionGpuMesh.HighlightGpuMesh o : tileOverlays.values()) {
                    freed += o.getByteSize();
                    o.dispose();
                }
                tileOverlays.clear();
                compiledSections.clear();
                staleSections.clear();
                return freed;
            }
        }

        @Nullable
        LayerEntry getEntry(int gridY) {
            return entries.get(gridY);
        }

        boolean hasTileCompiled(int gridY, int secIdx) {
            LayerEntry entry = entries.get(gridY);
            return entry != null && entry.isCompiled(secIdx);
        }

        boolean isTileFresh(int gridY, int secIdx) {
            LayerEntry entry = entries.get(gridY);
            return entry != null && entry.isFresh(secIdx);
        }

        long uploadTile(int gridY,
                        @Nonnull PreviewSubChunk sec,
                        int secIdx,
                        @Nonnull SectionMeshData blockData,
                        @Nonnull SectionMeshData.HighlightMeshData overlayData,
                        long maxVramBytes,
                        @Nonnull SectionGpuMesh.StagingBuffer staging,
                        @Nonnull long[] gpuDeltaOut) {
            long deltaBytes = 0L;
            long uploadedBytes = 0L;

            LayerEntry entry = entries.get(gridY);
            if (entry == null) {
                entry = new LayerEntry();
                entries.put(gridY, entry);
            }

            // Block tile mesh (empty / shrinking updates ALWAYS proceed regardless of VRAM cap)
            SectionGpuMesh mesh = entry.tileMeshes.get(secIdx);
            long existingBytes = mesh != null ? mesh.getTotalBytes() : 0L;
            boolean blockUploadedOrCleared = false;
            if (blockData.isEmpty() && blockData.getTesrPositions().isEmpty()) {
                if (mesh != null) {
                    deltaBytes -= existingBytes;
                    mesh.dispose();
                    entry.tileMeshes.remove(secIdx);
                }
                blockUploadedOrCleared = true;
            } else {
                long newBytes = blockData.getTotalBytes();
                long netAdded = newBytes - existingBytes;
                if (netAdded <= 0L || SectionGpuMesh.getTotalAllocatedGpuBytes() + netAdded <= maxVramBytes) {
                    if (mesh == null) {
                        mesh = new SectionGpuMesh(
                            sec.originX, gridY, sec.originZ,
                            sec.originX + 16.0f, gridY + 1.0f, sec.originZ + 16.0f
                        );
                        entry.tileMeshes.put(secIdx, mesh);
                    }
                    deltaBytes += mesh.upload(blockData, staging);
                    uploadedBytes += newBytes;
                    if (mesh.getTotalBytes() == 0L && mesh.getTesrPositions().isEmpty()) {
                        mesh.dispose();
                        entry.tileMeshes.remove(secIdx);
                    }
                    blockUploadedOrCleared = true;
                }
            }

            // Overlay tile mesh (empty / shrinking updates ALWAYS proceed)
            SectionGpuMesh.HighlightGpuMesh overlay = entry.tileOverlays.get(secIdx);
            boolean overlayUploadedOrCleared = false;
            if (overlayData.isEmpty()) {
                if (overlay != null) {
                    deltaBytes -= overlay.getByteSize();
                    overlay.dispose();
                    entry.tileOverlays.remove(secIdx);
                }
                overlayUploadedOrCleared = true;
            } else {
                long prev = overlay != null ? overlay.getByteSize() : 0L;
                long payload = (long) overlayData.getData().length + overlayData.getLineData().length;
                long netOverlayAdded = payload - prev;
                if (netOverlayAdded <= 0L || SectionGpuMesh.getTotalAllocatedGpuBytes() + netOverlayAdded <= maxVramBytes) {
                    if (overlay == null) {
                        overlay = new SectionGpuMesh.HighlightGpuMesh();
                        entry.tileOverlays.put(secIdx, overlay);
                    }
                    overlay.upload(overlayData, staging);
                    deltaBytes += (overlay.getByteSize() - prev);
                    uploadedBytes += payload;
                    overlayUploadedOrCleared = true;
                }
            }

            if (blockUploadedOrCleared && overlayUploadedOrCleared) {
                entry.compiledSections.add(secIdx);
                entry.staleSections.remove(secIdx);
            }

            while (entries.size() > capacity) {
                Iterator<Map.Entry<Integer, LayerEntry>> it = entries.entrySet().iterator();
                Map.Entry<Integer, LayerEntry> oldest = it.next();
                deltaBytes -= oldest.getValue().disposeAll();
                it.remove();
            }

            gpuDeltaOut[0] = deltaBytes;
            return uploadedBytes;
        }

        void markRangeStale(int minGridY, int maxGridY, @Nullable IntOpenHashSet affectedSections) {
            if (entries.isEmpty()) {
                return;
            }
            for (Map.Entry<Integer, LayerEntry> e : entries.entrySet()) {
                int wy = e.getKey();
                if (wy < minGridY || wy > maxGridY) {
                    continue;
                }
                LayerEntry entry = e.getValue();
                if (affectedSections == null) {
                    entry.staleSections.addAll(entry.compiledSections);
                } else {
                    var it = affectedSections.iterator();
                    while (it.hasNext()) {
                        int secIdx = it.nextInt();
                        if (entry.compiledSections.contains(secIdx)) {
                            entry.staleSections.add(secIdx);
                        }
                    }
                }
            }
        }

        void markAllStale() {
            for (LayerEntry entry : entries.values()) {
                entry.staleSections.addAll(entry.compiledSections);
            }
        }

        void addDeferredTesr(int secIdx, BlockPos gridPos) {
            LayerEntry entry = entries.get(gridPos.getY());
            if (entry != null) {
                SectionGpuMesh m = entry.tileMeshes.get(secIdx);
                if (m != null) {
                    m.addTesrPosition(gridPos);
                }
            }
        }

        long clear() {
            long freed = 0L;
            for (LayerEntry entry : entries.values()) {
                freed += entry.disposeAll();
            }
            entries.clear();
            return freed;
        }
    }
}
