package github.kasuminova.mmce.client.preview.render;

import github.kasuminova.mmce.client.model.DynamicMachineModelRegistry;
import github.kasuminova.mmce.client.model.MachineControllerModel;
import github.kasuminova.mmce.common.util.MaterialAggregator;
import github.kasuminova.mmce.client.preview.data.PreviewBlockAccess;
import github.kasuminova.mmce.client.preview.data.PreviewStructureBuilder;
import github.kasuminova.mmce.client.preview.data.PreviewSubChunk;
import github.kasuminova.mmce.client.preview.data.PreviewVoxelGrid;
import github.kasuminova.mmce.client.preview.state.PreviewCamera;
import github.kasuminova.mmce.client.preview.state.PreviewViewMode;
import github.kasuminova.mmce.client.renderer.MachineControllerRenderer;
import hellfirepvp.modularmachinery.ModularMachinery;
import hellfirepvp.modularmachinery.common.base.Mods;
import hellfirepvp.modularmachinery.common.data.Config;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.client.ForgeHooksClient;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multi-threaded sectioned VBO render engine for multiblock previews.
 * <p>
 * Responsibilities:
 * <ul>
 *     <li>Priority-scheduled asynchronous compilation of 16x16x16 sections with generation cancellation.</li>
 *     <li>Time-sliced main-thread VBO uploads (budget: 2.5 ms or 8 MiB per frame).</li>
 *     <li>Frustum culling, offscreen FBO idle caching, and OptiFine shader state isolation.</li>
 *     <li>Zero-latency Build-Up slicing ({@code GL_CLIP_PLANE0} + async top cap) and 8-layer LRU Single-Slice cache.</li>
 *     <li>Frustum-culled, distance-sorted, budgeted, exception-isolated TESR rendering.</li>
 *     <li>Batched VBO overlays for material/upgrade highlights, controller X-ray box, and selected block wireframe.</li>
 * </ul>
 */
public final class PreviewRenderEngine {
    public static final boolean PROFILE_ENABLED = Boolean.getBoolean("mmce.preview.profile");

    private static final long MAX_UPLOAD_NANOS_PER_FRAME = 2_500_000L; // 2.5 ms
    private static final long MAX_UPLOAD_BYTES_PER_FRAME = 8L * 1024L * 1024L; // 8 MiB
    private static final int  MAX_FALLBACK_TILES_FRAME   = 16;
    private static final int  SLICE_CACHE_CAPACITY       = 8;

    private static final FloatBuffer  GL_MATRIX_BUF = BufferUtils.createFloatBuffer(16);
    private static final DoubleBuffer CLIP_PLANE_BUF = BufferUtils.createDoubleBuffer(4);
    private static final Set<Class<?>> LOGGED_TESR_ERRORS = ConcurrentHashMap.newKeySet();

    // Dark slate blueprint viewport clear color (#1A212C)
    private static final float CLEAR_R = 0x1A / 255.0f;
    private static final float CLEAR_G = 0x21 / 255.0f;
    private static final float CLEAR_B = 0x2C / 255.0f;
    private static final float CLEAR_A = 1.0f;

    private final PreviewFboTarget             fboTarget = new PreviewFboTarget();
    private final SectionGpuMesh.StagingBuffer staging   = new SectionGpuMesh.StagingBuffer();
    private final PreviewFrustum               frustum   = new PreviewFrustum();

    private final float[] projMatrix      = new float[16];
    private final float[] modelViewMatrix = new float[16];

    private final AtomicInteger compileGeneration = new AtomicInteger(0);

    @Nullable
    private PreviewVoxelGrid   grid;
    @Nullable
    private PreviewBlockAccess blockAccess;
    @Nullable
    private DynamicMachine     machine;
    private boolean            structureFormed = false;

    @Nullable
    private SectionGpuMesh[] sectionMeshes;
    private int              totalScheduledSections = 0;
    private int              completedSections      = 0;
    private long             sceneGpuBytes          = 0L;
    private boolean          vramBudgetExceeded     = false;

    private final ConcurrentLinkedQueue<SectionMeshData> completedSectionQueue = new ConcurrentLinkedQueue<>();
    private final Int2ObjectOpenHashMap<List<BlockPos>>  fallbacksBySection = new Int2ObjectOpenHashMap<>();
    private boolean                                      fallbackMeshDirty = false;
    @Nullable
    private SectionGpuMesh fallbackMesh;
    private final ArrayDeque<PreviewStructureBuilder.PendingTileInit> pendingMainThreadTiles = new ArrayDeque<>();

    // Single-Slice 8-layer LRU cache (key = worldY) with coalesced single-slot worker
    private final LinkedHashMap<Integer, SectionGpuMesh> sliceCache = new LinkedHashMap<>(16, 0.75f, true);
    private final Set<Integer>                           staleSliceYs = new HashSet<>();
    private final AtomicInteger                          sliceCompileGeneration = new AtomicInteger(0);
    private final AtomicBoolean                          sliceWorkerActive = new AtomicBoolean(false);
    private final ConcurrentLinkedQueue<SectionMeshData> completedSliceQueue = new ConcurrentLinkedQueue<>();
    private volatile int                                 desiredSliceWorldY = Integer.MIN_VALUE;

    // Build-Up exposed top cap 8-layer LRU cache (key = worldY) with coalesced single-slot worker
    private final LinkedHashMap<Integer, SectionGpuMesh> buildUpCapCache = new LinkedHashMap<>(16, 0.75f, true);
    private final Set<Integer>                           staleCapYs = new HashSet<>();
    private final AtomicInteger                          capCompileGeneration = new AtomicInteger(0);
    private final AtomicBoolean                          capWorkerActive = new AtomicBoolean(false);
    private final ConcurrentLinkedQueue<SectionMeshData> completedCapQueue = new ConcurrentLinkedQueue<>();
    private volatile int                                 desiredCapWorldY = Integer.MIN_VALUE;

    // Batched VBO highlights with independent cancellation tokens
    private final SectionGpuMesh.HighlightGpuMesh materialHighlightMesh = new SectionGpuMesh.HighlightGpuMesh();
    private final SectionGpuMesh.HighlightGpuMesh upgradeHighlightMesh  = new SectionGpuMesh.HighlightGpuMesh();
    private final AtomicInteger                   materialHighlightGeneration = new AtomicInteger(0);
    private final AtomicInteger                   upgradeHighlightGeneration  = new AtomicInteger(0);
    private final ConcurrentLinkedQueue<SectionMeshData.HighlightMeshData> completedMaterialHighlight = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<SectionMeshData.HighlightMeshData> completedUpgradeHighlight  = new ConcurrentLinkedQueue<>();

    // Per-frame telemetry
    private final List<BlockPos> visibleTesrScratch = new ArrayList<>(64);
    private int lastVisibleTesrTotal = 0;
    private int lastRenderedTesrCount = 0;
    private int lastCulledSections = 0;
    private int lastDrawnSections = 0;
    private long compileStartNanos = 0L;
    private boolean loggedCompileComplete = false;

    public void loadScene(@Nonnull DynamicMachine machine,
                          @Nonnull PreviewVoxelGrid newGrid,
                          @Nonnull PreviewBlockAccess newAccess,
                          boolean structureFormed,
                          @Nonnull PreviewCamera camera) {
        loadScene(machine, newGrid, newAccess, structureFormed, camera, Collections.emptyList());
    }

    public void loadScene(@Nonnull DynamicMachine machine,
                          @Nonnull PreviewVoxelGrid newGrid,
                          @Nonnull PreviewBlockAccess newAccess,
                          boolean structureFormed,
                          @Nonnull PreviewCamera camera,
                          @Nonnull List<PreviewStructureBuilder.PendingTileInit> pendingTiles) {
        clearGpuMeshes();
        this.machine = machine;
        this.grid = newGrid;
        this.blockAccess = newAccess;
        this.structureFormed = structureFormed;
        this.vramBudgetExceeded = false;
        this.loggedCompileComplete = false;
        if (!pendingTiles.isEmpty()) {
            this.pendingMainThreadTiles.addAll(pendingTiles);
        }

        int gen = compileGeneration.incrementAndGet();
        this.sectionMeshes = new SectionGpuMesh[newGrid.getSectionSlotCount()];

        int[] nonEmpty = newGrid.getNonEmptySectionIndices();
        this.totalScheduledSections = nonEmpty.length;
        this.completedSections = 0;
        this.compileStartNanos = System.nanoTime();

        scheduleSectionCompiles(newGrid, newAccess, nonEmpty, gen, camera);
        fboTarget.markDirty();
    }

    /**
     * Recompiles ONLY the specified dirty section grid indices (incremental cycling update).
     */
    public void recompileSections(@Nonnull int[] dirtySectionIndices) {
        PreviewVoxelGrid g = this.grid;
        PreviewBlockAccess access = this.blockAccess;
        if (g == null || access == null || dirtySectionIndices.length == 0) {
            return;
        }
        int gen = compileGeneration.get();
        ExecutorService pool = PreviewStructureBuilder.getWorkerPool();
        for (int gridIdx : dirtySectionIndices) {
            pool.execute(() -> {
                SectionMeshData data = SectionMeshCompiler.compileSection(g, access, gridIdx, gen, compileGeneration);
                if (data != null) {
                    completedSectionQueue.offer(data);
                }
            });
        }
        // Mark overlapping cached slices & build-up caps as stale so they refresh in-place with zero flicker
        markOverlappingSlicesAndCapsStale(g, dirtySectionIndices);
        fboTarget.markDirty();
    }

    public void requestSingleSlice(int targetWorldY) {
        PreviewVoxelGrid g = this.grid;
        PreviewBlockAccess access = this.blockAccess;
        if (g == null || access == null) {
            return;
        }
        if (sliceCache.containsKey(targetWorldY) && !staleSliceYs.contains(targetWorldY)) {
            return;
        }
        if (desiredSliceWorldY == targetWorldY && sliceWorkerActive.get()) {
            return;
        }
        desiredSliceWorldY = targetWorldY;
        sliceCompileGeneration.incrementAndGet();
        if (sliceWorkerActive.compareAndSet(false, true)) {
            PreviewStructureBuilder.getWorkerPool().execute(this::runCoalescedSliceWorker);
        }
    }

    private void runCoalescedSliceWorker() {
        int lastCompiledY = Integer.MIN_VALUE;
        int lastCompiledGen = -1;
        try {
            while (true) {
                int targetY = desiredSliceWorldY;
                PreviewVoxelGrid g = this.grid;
                PreviewBlockAccess access = this.blockAccess;
                if (targetY == Integer.MIN_VALUE || g == null || access == null) {
                    lastCompiledY = targetY;
                    lastCompiledGen = sliceCompileGeneration.get();
                    return;
                }
                int gen = compileGeneration.get();
                int sliceGen = sliceCompileGeneration.get();
                lastCompiledY = targetY;
                lastCompiledGen = sliceGen;
                PreviewBlockAccess sliceAccess = access.sliceView(targetY);
                SectionMeshData data = SectionMeshCompiler.compileSingleLayer(
                    g, sliceAccess, targetY, gen, compileGeneration, sliceGen, sliceCompileGeneration
                );
                if (data != null && compileGeneration.get() == gen && sliceCompileGeneration.get() == sliceGen) {
                    completedSliceQueue.offer(data);
                }
                if (desiredSliceWorldY == targetY && sliceCompileGeneration.get() == sliceGen) {
                    return;
                }
            }
        } finally {
            sliceWorkerActive.set(false);
            int latest = desiredSliceWorldY;
            if (latest != Integer.MIN_VALUE
                && (latest != lastCompiledY || sliceCompileGeneration.get() != lastCompiledGen)
                && this.grid != null && this.blockAccess != null
                && sliceWorkerActive.compareAndSet(false, true)) {
                PreviewStructureBuilder.getWorkerPool().execute(this::runCoalescedSliceWorker);
            }
        }
    }

    public void requestBuildUpCap(int targetWorldY) {
        PreviewVoxelGrid g = this.grid;
        PreviewBlockAccess access = this.blockAccess;
        if (g == null || access == null) {
            return;
        }
        if (targetWorldY >= g.getWorldMax().getY()) {
            return;
        }
        if (buildUpCapCache.containsKey(targetWorldY) && !staleCapYs.contains(targetWorldY)) {
            return;
        }
        if (desiredCapWorldY == targetWorldY && capWorkerActive.get()) {
            return;
        }
        desiredCapWorldY = targetWorldY;
        capCompileGeneration.incrementAndGet();
        if (capWorkerActive.compareAndSet(false, true)) {
            PreviewStructureBuilder.getWorkerPool().execute(this::runCoalescedCapWorker);
        }
    }

    private void runCoalescedCapWorker() {
        int lastCompiledY = Integer.MIN_VALUE;
        int lastCompiledGen = -1;
        try {
            while (true) {
                int targetY = desiredCapWorldY;
                PreviewVoxelGrid g = this.grid;
                PreviewBlockAccess access = this.blockAccess;
                if (targetY == Integer.MIN_VALUE || g == null || access == null || targetY >= g.getWorldMax().getY()) {
                    lastCompiledY = targetY;
                    lastCompiledGen = capCompileGeneration.get();
                    return;
                }
                int gen = compileGeneration.get();
                int capGen = capCompileGeneration.get();
                lastCompiledY = targetY;
                lastCompiledGen = capGen;
                PreviewBlockAccess clamped = access.clampedView(targetY);
                SectionMeshData data = SectionMeshCompiler.compileSingleLayer(
                    g, clamped, targetY, gen, compileGeneration, capGen, capCompileGeneration
                );
                if (data != null && compileGeneration.get() == gen && capCompileGeneration.get() == capGen) {
                    completedCapQueue.offer(data);
                }
                if (desiredCapWorldY == targetY && capCompileGeneration.get() == capGen) {
                    return;
                }
            }
        } finally {
            capWorkerActive.set(false);
            int latest = desiredCapWorldY;
            PreviewVoxelGrid g = this.grid;
            if (latest != Integer.MIN_VALUE
                && (latest != lastCompiledY || capCompileGeneration.get() != lastCompiledGen)
                && g != null && this.blockAccess != null && latest < g.getWorldMax().getY()
                && capWorkerActive.compareAndSet(false, true)) {
                PreviewStructureBuilder.getWorkerPool().execute(this::runCoalescedCapWorker);
            }
        }
    }

    public void rebuildMaterialHighlight(@Nullable MaterialAggregator.ItemStackKey key,
                                         @Nullable Set<net.minecraft.block.state.IBlockState> exactTargetStates,
                                         int minVisibleY, int maxVisibleY) {
        int hGen = materialHighlightGeneration.incrementAndGet();
        completedMaterialHighlight.clear();
        PreviewVoxelGrid g = this.grid;
        if (g == null || (key == null && (exactTargetStates == null || exactTargetStates.isEmpty()))) {
            materialHighlightMesh.upload(SectionMeshData.HighlightMeshData.empty(hGen), staging);
            fboTarget.markDirty();
            return;
        }
        MaterialAggregator.ItemStackKey safeKey = key != null ? key : new MaterialAggregator.ItemStackKey(net.minecraft.item.ItemStack.EMPTY);
        Set<net.minecraft.block.state.IBlockState> statesSnapshot = exactTargetStates == null
            ? null : new HashSet<>(exactTargetStates);
        int gen = compileGeneration.get();
        PreviewStructureBuilder.getWorkerPool().execute(() -> {
            if (compileGeneration.get() != gen || materialHighlightGeneration.get() != hGen) {
                return;
            }
            SectionMeshData.HighlightMeshData data = SectionMeshCompiler.compileMaterialHighlight(
                g, safeKey, statesSnapshot, minVisibleY, maxVisibleY, 1.0f, 0.72f, 0.08f, 0.54f,
                gen, compileGeneration, hGen, materialHighlightGeneration
            );
            if (data != null && compileGeneration.get() == gen && materialHighlightGeneration.get() == hGen) {
                completedMaterialHighlight.offer(data);
            }
        });
    }

    public void rebuildUpgradeHighlight(@Nonnull Collection<BlockPos> worldPositions, int minVisibleY, int maxVisibleY) {
        int hGen = upgradeHighlightGeneration.incrementAndGet();
        completedUpgradeHighlight.clear();
        if (worldPositions.isEmpty()) {
            upgradeHighlightMesh.upload(SectionMeshData.HighlightMeshData.empty(hGen), staging);
            fboTarget.markDirty();
            return;
        }
        List<BlockPos> snapshot = new ArrayList<>(worldPositions);
        int gen = compileGeneration.get();
        PreviewStructureBuilder.getWorkerPool().execute(() -> {
            if (compileGeneration.get() != gen || upgradeHighlightGeneration.get() != hGen) {
                return;
            }
            SectionMeshData.HighlightMeshData data = SectionMeshCompiler.compilePositionHighlight(
                snapshot, minVisibleY, maxVisibleY, 0.12f, 0.98f, 0.36f, 0.56f,
                gen, compileGeneration, hGen, upgradeHighlightGeneration
            );
            if (data != null && compileGeneration.get() == gen && upgradeHighlightGeneration.get() == hGen) {
                completedUpgradeHighlight.offer(data);
            }
        });
    }

    public void markDirty() {
        fboTarget.markDirty();
    }

    /**
     * Drains async compiled meshes onto the GPU within strict per-frame time/byte budgets.
     *
     * @return {@code true} if any GPU resource changed (caller should redraw FBO).
     */
    public boolean processUploads() {
        boolean uploadedAny = false;
        int curGen = compileGeneration.get();
        long startNanos = System.nanoTime();
        long uploadedBytes = 0L;
        long maxSceneVramBytes = Math.max(64L, (long) Config.previewVramBudgetMB) * 1024L * 1024L;

        // 1. Upload completed sections within 2.5 ms / 8 MiB frame budget
        SectionMeshData secData;
        while ((secData = completedSectionQueue.poll()) != null) {
            if (secData.getGeneration() != curGen) {
                continue;
            }
            completedSections = Math.min(totalScheduledSections, completedSections + 1);
            int secIdx = secData.getSectionGridIndex();

            // Replace this section's fallback bucket (prevents infinite duplicate growth on cycling)
            if (!secData.getFallbackPositions().isEmpty()) {
                fallbacksBySection.put(secIdx, secData.getFallbackPositions());
                fallbackMeshDirty = true;
            } else if (fallbacksBySection.remove(secIdx) != null) {
                fallbackMeshDirty = true;
            }

            if (sectionMeshes != null && secIdx >= 0 && secIdx < sectionMeshes.length) {
                SectionGpuMesh mesh = sectionMeshes[secIdx];
                long existingBytes = mesh != null ? mesh.getTotalBytes() : 0L;
                long netAdded = Math.max(0L, secData.getTotalBytes() - existingBytes);
                if (sceneGpuBytes + netAdded > maxSceneVramBytes) {
                    vramBudgetExceeded = true;
                    continue;
                }
                if (mesh == null && !secData.isEmpty() && grid != null) {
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
                    long delta = mesh.upload(secData, staging);
                    sceneGpuBytes += delta;
                    uploadedBytes += secData.getTotalBytes();
                    uploadedAny = true;
                }
            }

            if (uploadedBytes >= MAX_UPLOAD_BYTES_PER_FRAME
                || (System.nanoTime() - startNanos) >= MAX_UPLOAD_NANOS_PER_FRAME) {
                break;
            }
        }

        // 2. Drain single-slice completed meshes into 8-entry LRU cache
        SectionMeshData sliceData;
        while ((sliceData = completedSliceQueue.poll()) != null) {
            if (sliceData.getGeneration() != curGen) {
                continue;
            }
            int wy = sliceData.getSectionGridIndex();
            staleSliceYs.remove(wy);
            if (!sliceData.getFallbackPositions().isEmpty() && blockAccess != null) {
                SectionMeshData fb = SectionMeshCompiler.compileFallbackBatchMainThread(
                    blockAccess.sliceView(wy), sliceData.getFallbackPositions(), curGen
                );
                sliceData = SectionMeshData.merge(sliceData, fb);
            }
            SectionGpuMesh existing = sliceCache.get(wy);
            if (existing == null && grid != null) {
                BlockPos wMin = grid.getWorldMin();
                BlockPos wMax = grid.getWorldMax();
                existing = new SectionGpuMesh(
                    wMin.getX(), wy, wMin.getZ(),
                    wMax.getX() + 1.0f, wy + 1.0f, wMax.getZ() + 1.0f
                );
                sliceCache.put(wy, existing);
            }
            if (existing != null) {
                long delta = existing.upload(sliceData, staging);
                sceneGpuBytes += delta;
                uploadedAny = true;
            }
            while (sliceCache.size() > SLICE_CACHE_CAPACITY) {
                Iterator<Map.Entry<Integer, SectionGpuMesh>> it = sliceCache.entrySet().iterator();
                Map.Entry<Integer, SectionGpuMesh> oldest = it.next();
                sceneGpuBytes -= oldest.getValue().getTotalBytes();
                oldest.getValue().dispose();
                staleSliceYs.remove(oldest.getKey());
                it.remove();
            }
        }

        // 3. Drain Build-Up exposed top cap meshes into 8-entry LRU cache
        SectionMeshData capData;
        while ((capData = completedCapQueue.poll()) != null) {
            if (capData.getGeneration() != curGen) {
                continue;
            }
            int wy = capData.getSectionGridIndex();
            staleCapYs.remove(wy);
            if (!capData.getFallbackPositions().isEmpty() && blockAccess != null) {
                SectionMeshData fb = SectionMeshCompiler.compileFallbackBatchMainThread(
                    blockAccess.clampedView(wy), capData.getFallbackPositions(), curGen
                );
                capData = SectionMeshData.merge(capData, fb);
            }
            SectionGpuMesh existing = buildUpCapCache.get(wy);
            if (existing == null && grid != null) {
                BlockPos wMin = grid.getWorldMin();
                BlockPos wMax = grid.getWorldMax();
                existing = new SectionGpuMesh(
                    wMin.getX(), wy, wMin.getZ(),
                    wMax.getX() + 1.0f, wy + 1.0f, wMax.getZ() + 1.0f
                );
                buildUpCapCache.put(wy, existing);
            }
            if (existing != null) {
                long delta = existing.upload(capData, staging);
                sceneGpuBytes += delta;
                uploadedAny = true;
            }
            while (buildUpCapCache.size() > SLICE_CACHE_CAPACITY) {
                Iterator<Map.Entry<Integer, SectionGpuMesh>> it = buildUpCapCache.entrySet().iterator();
                Map.Entry<Integer, SectionGpuMesh> oldest = it.next();
                sceneGpuBytes -= oldest.getValue().getTotalBytes();
                oldest.getValue().dispose();
                staleCapYs.remove(oldest.getKey());
                it.remove();
            }
        }

        // 4. Rebuild deduplicated main-thread fallback mesh from per-section buckets
        if (fallbackMeshDirty && blockAccess != null) {
            fallbackMeshDirty = false;
            if (fallbacksBySection.isEmpty()) {
                if (fallbackMesh != null) {
                    sceneGpuBytes -= fallbackMesh.getTotalBytes();
                    fallbackMesh.dispose();
                    fallbackMesh = null;
                    uploadedAny = true;
                }
            } else {
                Set<BlockPos> uniqueFallbacks = new HashSet<>();
                for (List<BlockPos> bucket : fallbacksBySection.values()) {
                    uniqueFallbacks.addAll(bucket);
                }
                SectionMeshData fb = SectionMeshCompiler.compileFallbackBatchMainThread(blockAccess, uniqueFallbacks, curGen);
                if (fallbackMesh == null && grid != null) {
                    BlockPos wMin = grid.getWorldMin();
                    BlockPos wMax = grid.getWorldMax();
                    fallbackMesh = new SectionGpuMesh(
                        wMin.getX(), wMin.getY(), wMin.getZ(),
                        wMax.getX() + 1.0f, wMax.getY() + 1.0f, wMax.getZ() + 1.0f
                    );
                }
                if (fallbackMesh != null) {
                    sceneGpuBytes += fallbackMesh.upload(fb, staging);
                    uploadedAny = true;
                }
            }
        }

        // 4b. Drain deferred main-thread TileEntity initializations (small per-frame batch)
        if (!pendingMainThreadTiles.isEmpty() && grid != null && blockAccess != null) {
            int drainedTiles = 0;
            while (drainedTiles < MAX_FALLBACK_TILES_FRAME && !pendingMainThreadTiles.isEmpty()) {
                PreviewStructureBuilder.PendingTileInit init = pendingMainThreadTiles.poll();
                drainedTiles++;
                if (init == null) {
                    break;
                }
                TileEntity te = PreviewStructureBuilder.createTileEntityOnMainThread(
                    blockAccess, init.getWx(), init.getWy(), init.getWz(),
                    init.getState(), init.getPreviewTag(), structureFormed, machine, init.isController()
                );
                if (te != null) {
                    grid.putTileRecordWorld(
                        init.getWx(), init.getWy(), init.getWz(),
                        new PreviewSubChunk.TileRecord(te, init.getPreviewTag(), init.isController())
                    );
                    if (!(te instanceof TileMultiblockMachineController) && hasTesrMainThread(te)) {
                        BlockPos pos = new BlockPos(init.getWx(), init.getWy(), init.getWz());
                        int secIdx = grid.sectionGridIndex(
                            init.getWx() >> PreviewSubChunk.SECTION_SHIFT,
                            init.getWy() >> PreviewSubChunk.SECTION_SHIFT,
                            init.getWz() >> PreviewSubChunk.SECTION_SHIFT
                        );
                        if (sectionMeshes != null && secIdx >= 0 && secIdx < sectionMeshes.length && sectionMeshes[secIdx] != null) {
                            sectionMeshes[secIdx].addTesrPosition(pos);
                        }
                        SectionGpuMesh cachedSlice = sliceCache.get(init.getWy());
                        if (cachedSlice != null) {
                            cachedSlice.addTesrPosition(pos);
                        }
                        SectionGpuMesh cachedCap = buildUpCapCache.get(init.getWy());
                        if (cachedCap != null) {
                            cachedCap.addTesrPosition(pos);
                        }
                    }
                    uploadedAny = true;
                }
            }
        }

        // 5. Upload batched highlights (discarding any stale generation payloads)
        int curMatGen = materialHighlightGeneration.get();
        SectionMeshData.HighlightMeshData matH = null;
        SectionMeshData.HighlightMeshData polledMat;
        while ((polledMat = completedMaterialHighlight.poll()) != null) {
            if (polledMat.getGeneration() == curMatGen) {
                matH = polledMat;
            }
        }
        if (matH != null) {
            materialHighlightMesh.upload(matH, staging);
            uploadedAny = true;
        }

        int curUpgGen = upgradeHighlightGeneration.get();
        SectionMeshData.HighlightMeshData upgH = null;
        SectionMeshData.HighlightMeshData polledUpg;
        while ((polledUpg = completedUpgradeHighlight.poll()) != null) {
            if (polledUpg.getGeneration() == curUpgGen) {
                upgH = polledUpg;
            }
        }
        if (upgH != null) {
            upgradeHighlightMesh.upload(upgH, staging);
            uploadedAny = true;
        }

        if (PROFILE_ENABLED && !loggedCompileComplete && totalScheduledSections > 0 && completedSections >= totalScheduledSections) {
            loggedCompileComplete = true;
            double totalMs = (System.nanoTime() - compileStartNanos) / 1_000_000.0;
            ModularMachinery.log.info(
                "[MMCE-PreviewProfile] Compiled {} sections in {} ms (VRAM={} MiB, activeVBOs={})",
                totalScheduledSections,
                String.format("%.1f", totalMs),
                String.format("%.2f", sceneGpuBytes / (1024.0 * 1024.0)),
                SectionGpuMesh.getActiveVboHandleCount()
            );
        }

        if (uploadedAny) {
            fboTarget.markDirty();
        }
        return uploadedAny;
    }

    /**
     * Renders the 3D scene into the viewport rectangle {@code (guiX, guiY, width, height)}.
     * Uses offscreen FBO caching when idle and falls back cleanly if FBOs are disabled.
     */
    public void renderViewport(int absGuiX, int absGuiY, int drawX, int drawY, int width, int height,
                               @Nonnull PreviewCamera camera,
                               @Nonnull PreviewViewMode viewMode,
                               int currentWorldY,
                               boolean highlightController,
                               @Nullable BlockPos selectedWorldPos,
                               boolean forceDynamicRedraw) {
        if (width <= 0 || height <= 0) {
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        ScaledResolution sr = new ScaledResolution(mc);
        int scale = Math.max(1, sr.getScaleFactor());
        int pixelW = Math.max(1, width * scale);
        int pixelH = Math.max(1, height * scale);

        // Always keep matrices fresh for CPU raycasting
        camera.computeMatrices(pixelW, pixelH, projMatrix, modelViewMatrix);

        boolean hasAnimatedContent = forceDynamicRedraw
            || (structureFormed && machine != null && Mods.GECKOLIB.isPresent()
                && DynamicMachineModelRegistry.INSTANCE.getMachineDefaultModel(machine) != null)
            || lastRenderedTesrCount > 0;

        if (hasAnimatedContent) {
            fboTarget.markDirty();
        }

        if (fboTarget.isFboAvailable()) {
            if (fboTarget.needsRedraw(pixelW, pixelH)) {
                if (fboTarget.beginCapture(pixelW, pixelH, CLEAR_R, CLEAR_G, CLEAR_B, CLEAR_A)) {
                    try {
                        renderSceneInternal(camera, viewMode, currentWorldY, highlightController, selectedWorldPos, mc.getRenderPartialTicks());
                    } finally {
                        fboTarget.endCapture();
                    }
                }
            }
            fboTarget.blitToGui(drawX, drawY, width, height);
        } else {
            // Direct fallback when FBOs are disabled in config or unsupported
            int fbX = absGuiX * scale;
            int fbY = mc.displayHeight - (absGuiY + height) * scale;
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(fbX, fbY, pixelW, pixelH);
            GlStateManager.viewport(fbX, fbY, pixelW, pixelH);
            GlStateManager.clearColor(CLEAR_R, CLEAR_G, CLEAR_B, CLEAR_A);
            GlStateManager.clearDepth(1.0D);
            GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            try {
                renderSceneInternal(camera, viewMode, currentWorldY, highlightController, selectedWorldPos, mc.getRenderPartialTicks());
            } finally {
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
                GlStateManager.viewport(0, 0, mc.displayWidth, mc.displayHeight);
                GlStateManager.disableDepth();
                GlStateManager.depthMask(true);
            }
        }
    }

    private void renderSceneInternal(PreviewCamera camera,
                                     PreviewViewMode viewMode,
                                     int currentWorldY,
                                     boolean highlightController,
                                     @Nullable BlockPos selectedWorldPos,
                                     float partialTicks) {
        Minecraft mc = Minecraft.getMinecraft();
        frustum.extract(projMatrix, modelViewMatrix);

        // Load exact CPU-computed Projection & ModelView matrices
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.pushMatrix();
        GL_MATRIX_BUF.clear();
        GL_MATRIX_BUF.put(projMatrix);
        GL_MATRIX_BUF.flip();
        GL11.glLoadMatrix(GL_MATRIX_BUF);

        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.pushMatrix();
        GL_MATRIX_BUF.clear();
        GL_MATRIX_BUF.put(modelViewMatrix);
        GL_MATRIX_BUF.flip();
        GL11.glLoadMatrix(GL_MATRIX_BUF);

        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.enableRescaleNormal();
        GlStateManager.disableLighting();
        mc.entityRenderer.disableLightmap();
        GlStateManager.enableTexture2D();
        GlStateManager.enableAlpha();
        mc.renderEngine.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);

        visibleTesrScratch.clear();
        lastCulledSections = 0;
        lastDrawnSections = 0;

        if (grid != null) {
            if (viewMode == PreviewViewMode.SINGLE_SLICE) {
                renderSingleSlicePass(currentWorldY, camera, partialTicks);
            } else {
                renderSectionedPass(viewMode, currentWorldY, camera, partialTicks);
            }

            // Formed GeckoLib custom controller model
            if (structureFormed && machine != null && Mods.GECKOLIB.isPresent()) {
                renderFormedGeoController(viewMode, currentWorldY);
            }

            // Overlays: Material highlight, Upgrade highlight, Selected block wireframe, Controller X-ray highlight
            renderHighlightsAndWireframes(viewMode, currentWorldY, highlightController, selectedWorldPos);
        }

        // Restore GL state cleanly for GUI rendering
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.depthMask(true);
        GlStateManager.enableDepth();
        GlStateManager.shadeModel(GL11.GL_SMOOTH);
        RenderHelper.disableStandardItemLighting();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.popMatrix();
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.popMatrix();
    }

    private void renderSingleSlicePass(int targetWorldY, PreviewCamera camera, float partialTicks) {
        requestSingleSlice(targetWorldY);
        SectionGpuMesh sliceMesh = sliceCache.get(targetWorldY);
        if (sliceMesh == null) {
            lastVisibleTesrTotal = 0;
            lastRenderedTesrCount = 0;
            return;
        }
        visibleTesrScratch.addAll(sliceMesh.getTesrPositions());
        lastDrawnSections = 1;

        for (int layerIdx = 0; layerIdx < SectionGpuMesh.LAYER_COUNT; layerIdx++) {
            int pass = layerIdx == BlockRenderLayer.TRANSLUCENT.ordinal() ? 1 : 0;
            if (pass == 1) {
                renderBudgetedTesrs(0, camera, partialTicks);
            }
            if (sliceMesh.hasLayer(layerIdx)) {
                applyLayerPassState(pass);
                beginBlockVertexState();
                sliceMesh.drawLayerBound(layerIdx);
                endBlockVertexState();
            }
        }
        renderBudgetedTesrs(1, camera, partialTicks);
    }

    private void renderSectionedPass(PreviewViewMode viewMode, int currentWorldY, PreviewCamera camera, float partialTicks) {
        if (sectionMeshes == null || grid == null) {
            return;
        }

        boolean buildUp = viewMode == PreviewViewMode.BUILD_UP && currentWorldY < grid.getWorldMax().getY();
        SectionGpuMesh capMesh = null;
        if (buildUp) {
            capMesh = buildUpCapCache.get(currentWorldY);
            if (capMesh == null || staleCapYs.contains(currentWorldY)) {
                requestBuildUpCap(currentWorldY);
            }
        }
        boolean hasCap = capMesh != null;

        List<SectionGpuMesh> fullVisible = new ArrayList<>(64);
        List<SectionGpuMesh> clippedVisible = buildUp ? new ArrayList<>(16) : null;

        // When hasCap is true, capMesh renders the entire y == currentWorldY layer with exposed top faces,
        // so sections only contribute blocks strictly below currentWorldY (y < currentWorldY).
        float clipThreshold = hasCap ? (float) currentWorldY : (currentWorldY + 1.0f);

        int[] nonEmpty = grid.getNonEmptySectionIndices();
        for (int idx : nonEmpty) {
            SectionGpuMesh mesh = sectionMeshes[idx];
            if (mesh == null) {
                continue;
            }
            if (buildUp) {
                if (hasCap ? (mesh.getMinY() >= currentWorldY) : (mesh.getMinY() > currentWorldY)) {
                    lastCulledSections++;
                    continue;
                }
            }
            if (!frustum.intersectsAABB(mesh.getMinX(), mesh.getMinY(), mesh.getMinZ(), mesh.getMaxX(), mesh.getMaxY(), mesh.getMaxZ())) {
                lastCulledSections++;
                continue;
            }
            if (buildUp && mesh.getMaxY() > clipThreshold) {
                clippedVisible.add(mesh);
            } else {
                fullVisible.add(mesh);
            }

            List<BlockPos> tesrs = mesh.getTesrPositions();
            if (!tesrs.isEmpty()) {
                for (BlockPos p : tesrs) {
                    if (!buildUp || (hasCap ? (p.getY() < currentWorldY) : (p.getY() <= currentWorldY))) {
                        visibleTesrScratch.add(p);
                    }
                }
            }
        }
        if (hasCap) {
            visibleTesrScratch.addAll(capMesh.getTesrPositions());
        }
        lastDrawnSections = fullVisible.size() + (clippedVisible == null ? 0 : clippedVisible.size()) + (hasCap ? 1 : 0);

        // Set up GL_CLIP_PLANE0 equation for straddling sections in Build-Up mode
        // Plane equation: 0*x - 1*y + 0*z + clipY >= 0  <=>  y <= clipY
        // +0.0002 keeps exposed top faces of lower-terrace blocks at y == currentWorldY - 1 (plane y = currentWorldY)
        // intact while clipping everything above currentWorldY (replaced cleanly by capMesh).
        double clipY = hasCap ? (currentWorldY + 0.0002) : (currentWorldY + 1.001);

        for (int layerIdx = 0; layerIdx < SectionGpuMesh.LAYER_COUNT; layerIdx++) {
            int pass = layerIdx == BlockRenderLayer.TRANSLUCENT.ordinal() ? 1 : 0;
            if (pass == 1) {
                renderBudgetedTesrs(0, camera, partialTicks);
            }

            applyLayerPassState(pass);
            beginBlockVertexState();

            for (int i = 0, n = fullVisible.size(); i < n; i++) {
                SectionGpuMesh m = fullVisible.get(i);
                if (m.hasLayer(layerIdx)) {
                    m.drawLayerBound(layerIdx);
                }
            }

            if (fallbackMesh != null && fallbackMesh.hasLayer(layerIdx)
                && !(hasCap && currentWorldY <= grid.getWorldMin().getY())) {
                if (buildUp) {
                    enableTopClipPlane(clipY);
                    fallbackMesh.drawLayerBound(layerIdx);
                    GL11.glDisable(GL11.GL_CLIP_PLANE0);
                } else {
                    fallbackMesh.drawLayerBound(layerIdx);
                }
            }

            if (clippedVisible != null && !clippedVisible.isEmpty()) {
                enableTopClipPlane(clipY);
                for (int i = 0, n = clippedVisible.size(); i < n; i++) {
                    SectionGpuMesh m = clippedVisible.get(i);
                    if (m.hasLayer(layerIdx)) {
                        m.drawLayerBound(layerIdx);
                    }
                }
                GL11.glDisable(GL11.GL_CLIP_PLANE0);
            }

            if (hasCap && capMesh.hasLayer(layerIdx)) {
                capMesh.drawLayerBound(layerIdx);
            }

            endBlockVertexState();
        }

        renderBudgetedTesrs(1, camera, partialTicks);
    }

    private void enableTopClipPlane(double maxY) {
        CLIP_PLANE_BUF.clear();
        CLIP_PLANE_BUF.put(0.0);
        CLIP_PLANE_BUF.put(-1.0);
        CLIP_PLANE_BUF.put(0.0);
        CLIP_PLANE_BUF.put(maxY);
        CLIP_PLANE_BUF.flip();
        GL11.glClipPlane(GL11.GL_CLIP_PLANE0, CLIP_PLANE_BUF);
        GL11.glEnable(GL11.GL_CLIP_PLANE0);
    }

    private void renderBudgetedTesrs(int pass, PreviewCamera camera, float partialTicks) {
        if (grid == null || visibleTesrScratch.isEmpty()) {
            if (pass == 0) {
                lastVisibleTesrTotal = 0;
                lastRenderedTesrCount = 0;
            }
            return;
        }

        final int maxTesrs = Math.max(16, Config.previewMaxTesrPerFrame);
        final float ex = camera.getEyeX();
        final float ey = camera.getEyeY();
        final float ez = camera.getEyeZ();

        if (pass == 0) {
            // Frustum-filter & sort nearest first once per frame
            List<BlockPos> culled = new ArrayList<>(Math.min(visibleTesrScratch.size(), maxTesrs * 2));
            for (int i = 0, n = visibleTesrScratch.size(); i < n; i++) {
                BlockPos p = visibleTesrScratch.get(i);
                if (frustum.containsPoint(p.getX() + 0.5f, p.getY() + 0.5f, p.getZ() + 0.5f, 1.5f)) {
                    culled.add(p);
                }
            }
            visibleTesrScratch.clear();
            visibleTesrScratch.addAll(culled);
            lastVisibleTesrTotal = visibleTesrScratch.size();
            if (visibleTesrScratch.size() > maxTesrs) {
                visibleTesrScratch.sort(Comparator.comparingDouble(p -> {
                    double dx = p.getX() + 0.5 - ex;
                    double dy = p.getY() + 0.5 - ey;
                    double dz = p.getZ() + 0.5 - ez;
                    return dx * dx + dy * dy + dz * dz;
                }));
            }
            lastRenderedTesrCount = Math.min(visibleTesrScratch.size(), maxTesrs);
        }

        int limit = Math.min(visibleTesrScratch.size(), maxTesrs);
        if (limit <= 0) {
            return;
        }

        RenderHelper.enableStandardItemLighting();
        ForgeHooksClient.setRenderPass(pass);
        try {
            for (int i = 0; i < limit; i++) {
                BlockPos pos = visibleTesrScratch.get(i);
                TileEntity te = grid.getTileEntity(pos.getX(), pos.getY(), pos.getZ());
                if (te == null || te instanceof TileMultiblockMachineController) {
                    continue;
                }
                if (!te.shouldRenderInPass(pass)) {
                    continue;
                }
                try {
                    TileEntityRendererDispatcher.instance.render(te, pos.getX(), pos.getY(), pos.getZ(), partialTicks);
                } catch (Throwable t) {
                    if (LOGGED_TESR_ERRORS.add(te.getClass())) {
                        ModularMachinery.log.warn("[MMCE-Preview] Isolated TESR exception for {} (logged once): {}",
                            te.getClass().getName(), t.getMessage());
                    }
                }
            }
        } finally {
            ForgeHooksClient.setRenderPass(-1);
            RenderHelper.disableStandardItemLighting();
            Minecraft.getMinecraft().renderEngine.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
            GlStateManager.disableLighting();
        }
    }

    private void renderFormedGeoController(PreviewViewMode viewMode, int currentWorldY) {
        if (grid == null || machine == null) {
            return;
        }
        BlockPos ctrlPos = grid.getControllerWorldPos();
        if (viewMode == PreviewViewMode.SINGLE_SLICE && ctrlPos.getY() != currentWorldY) {
            return;
        }
        if (viewMode == PreviewViewMode.BUILD_UP && ctrlPos.getY() > currentWorldY) {
            return;
        }
        TileEntity te = grid.getTileEntity(ctrlPos.getX(), ctrlPos.getY(), ctrlPos.getZ());
        if (!(te instanceof TileMultiblockMachineController ctrl)) {
            return;
        }
        MachineControllerModel model = DynamicMachineModelRegistry.INSTANCE.getMachineDefaultModel(machine);
        if (model == null) {
            return;
        }
        try {
            RenderHelper.enableStandardItemLighting();
            GlStateManager.pushMatrix();
            GlStateManager.translate(ctrlPos.getX(), ctrlPos.getY(), ctrlPos.getZ());
            MachineControllerRenderer.INSTANCE.renderDummy(ctrl, model);
            GlStateManager.popMatrix();
            RenderHelper.disableStandardItemLighting();
        } catch (Throwable t) {
            if (LOGGED_TESR_ERRORS.add(MachineControllerRenderer.class)) {
                ModularMachinery.log.warn("[MMCE-Preview] Failed to render formed controller GeoModel: {}", t.getMessage());
            }
        }
    }

    private void renderHighlightsAndWireframes(PreviewViewMode viewMode,
                                               int currentWorldY,
                                               boolean highlightController,
                                               @Nullable BlockPos selectedWorldPos) {
        if (grid == null) {
            return;
        }
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO
        );

        // 1. Material batched VBO highlight (vivid golden-amber fill + crisp bright outline + subtle occluded X-ray)
        if (!materialHighlightMesh.isEmpty()) {
            GlStateManager.enableDepth();
            GlStateManager.depthMask(false);
            GlStateManager.enableCull();

            // Visible faces & crisp bright perimeter outline
            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.doPolygonOffset(-1.5F, -1.5F);
            GlStateManager.enablePolygonOffset();
            materialHighlightMesh.draw();
            GlStateManager.doPolygonOffset(0.0F, 0.0F);
            GlStateManager.disablePolygonOffset();
            materialHighlightMesh.drawLines(2.4F);

            // Strictly occluded faces/edges behind blocks: dimmer translucent X-ray silhouette
            GlStateManager.depthFunc(GL11.GL_GREATER);
            materialHighlightMesh.drawUniformColor(1.0f, 0.68f, 0.05f, 0.22f);
            materialHighlightMesh.drawLinesUniformColor(1.0f, 0.86f, 0.25f, 0.55f, 1.4F);

            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.depthMask(true);
        }

        // 1b. Upgrade batched VBO highlight:
        //   - Visible faces (GL_LEQUAL): vivid directional-shaded emerald green + crisp 2.6px neon-green outline
        //   - Occluded faces/edges strictly behind other blocks (GL_GREATER): clearly dimmer X-ray silhouette
        if (!upgradeHighlightMesh.isEmpty()) {
            GlStateManager.enableDepth();
            GlStateManager.depthMask(false);
            GlStateManager.enableCull();

            // Visible faces & bright wireframe edges
            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.doPolygonOffset(-1.5F, -1.5F);
            GlStateManager.enablePolygonOffset();
            upgradeHighlightMesh.draw();
            GlStateManager.doPolygonOffset(0.0F, 0.0F);
            GlStateManager.disablePolygonOffset();
            upgradeHighlightMesh.drawLines(2.6F);

            // Strictly occluded faces/edges behind blocks: dimmer emerald X-ray ghost + outline
            GlStateManager.depthFunc(GL11.GL_GREATER);
            upgradeHighlightMesh.drawUniformColor(0.10f, 0.90f, 0.35f, 0.26f);
            upgradeHighlightMesh.drawLinesUniformColor(0.35f, 1.0f, 0.52f, 0.65f, 1.5F);

            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.depthMask(true);
        }

        // 2. Selected block crisp green wireframe + soft fill
        if (selectedWorldPos != null && isPosVisibleInMode(selectedWorldPos, viewMode, currentWorldY)) {
            GlStateManager.enableDepth();
            GlStateManager.depthMask(false);
            drawSolidBox(selectedWorldPos, 0.25f, 0.98f, 0.38f, 0.24f, 0.006);
            drawWireframeBox(selectedWorldPos, 0.35f, 1.0f, 0.45f, 0.95f, 0.008, 2.0f);
            GlStateManager.depthMask(true);
        }

        // 3. Controller X-ray cyan highlight (visible even when occluded by outer blocks)
        if (highlightController) {
            BlockPos ctrlPos = grid.getControllerWorldPos();
            if (isPosVisibleInMode(ctrlPos, viewMode, currentWorldY)) {
                GlStateManager.disableDepth();
                GlStateManager.depthMask(false);
                drawSolidBox(ctrlPos, 0.12f, 0.78f, 1.0f, 0.24f, 0.008);
                drawWireframeBox(ctrlPos, 0.22f, 0.92f, 1.0f, 0.95f, 0.010, 2.2f);
                GlStateManager.depthMask(true);
                GlStateManager.enableDepth();
            }
        }

        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static boolean isPosVisibleInMode(BlockPos pos, PreviewViewMode mode, int currentWorldY) {
        if (mode == PreviewViewMode.SINGLE_SLICE) {
            return pos.getY() == currentWorldY;
        }
        if (mode == PreviewViewMode.BUILD_UP) {
            return pos.getY() <= currentWorldY;
        }
        return true;
    }

    private static void drawSolidBox(BlockPos pos, float r, float g, float b, float a, double expand) {
        double x0 = pos.getX() - expand;
        double y0 = pos.getY() - expand;
        double z0 = pos.getZ() - expand;
        double x1 = pos.getX() + 1.0 + expand;
        double y1 = pos.getY() + 1.0 + expand;
        double z1 = pos.getZ() + 1.0 + expand;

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

    private static void drawWireframeBox(BlockPos pos, float r, float g, float b, float a, double expand, float lineWidth) {
        double x0 = pos.getX() - expand;
        double y0 = pos.getY() - expand;
        double z0 = pos.getZ() - expand;
        double x1 = pos.getX() + 1.0 + expand;
        double y1 = pos.getY() + 1.0 + expand;
        double z1 = pos.getZ() + 1.0 + expand;

        GlStateManager.glLineWidth(lineWidth);
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        // Bottom 4 edges
        line(buf, x0, y0, z0, x1, y0, z0, r, g, b, a);
        line(buf, x1, y0, z0, x1, y0, z1, r, g, b, a);
        line(buf, x1, y0, z1, x0, y0, z1, r, g, b, a);
        line(buf, x0, y0, z1, x0, y0, z0, r, g, b, a);
        // Top 4 edges
        line(buf, x0, y1, z0, x1, y1, z0, r, g, b, a);
        line(buf, x1, y1, z0, x1, y1, z1, r, g, b, a);
        line(buf, x1, y1, z1, x0, y1, z1, r, g, b, a);
        line(buf, x0, y1, z1, x0, y1, z0, r, g, b, a);
        // Vertical 4 edges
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

    private static void applyLayerPassState(int pass) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        if (pass == 0) {
            GlStateManager.enableDepth();
            GlStateManager.disableBlend();
            GlStateManager.depthMask(true);
            GlStateManager.shadeModel(GL11.GL_FLAT);
        } else {
            GlStateManager.enableCull();
            GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO
            );
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1F);
            GlStateManager.enableBlend();
            GlStateManager.depthMask(false);
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
        }
    }

    private static void beginBlockVertexState() {
        GlStateManager.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.glEnableClientState(GL11.GL_COLOR_ARRAY);
    }

    private static void endBlockVertexState() {
        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);
        GlStateManager.glDisableClientState(GL11.GL_VERTEX_ARRAY);
        GlStateManager.glDisableClientState(GL11.GL_COLOR_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.resetColor();
    }

    private void scheduleSectionCompiles(PreviewVoxelGrid g,
                                         PreviewBlockAccess access,
                                         int[] nonEmptyIndices,
                                         int gen,
                                         PreviewCamera camera) {
        if (nonEmptyIndices.length == 0) {
            return;
        }
        // Sort sections so outer shell & camera-near sections compile first for instant progressive silhouette
        Integer[] order = new Integer[nonEmptyIndices.length];
        for (int i = 0; i < nonEmptyIndices.length; i++) {
            order[i] = nonEmptyIndices[i];
        }
        final float ex = camera.getEyeX();
        final float ey = camera.getEyeY();
        final float ez = camera.getEyeZ();

        java.util.Arrays.sort(order, (a, b) -> {
            PreviewSubChunk sa = g.getSectionByGridIndex(a);
            PreviewSubChunk sb = g.getSectionByGridIndex(b);
            if (sa == null || sb == null) {
                return 0;
            }
            boolean occA = g.isSectionCompletelyOccluded(sa.secX, sa.secY, sa.secZ);
            boolean occB = g.isSectionCompletelyOccluded(sb.secX, sb.secY, sb.secZ);
            if (occA != occB) {
                return occA ? 1 : -1;
            }
            float da = distSq(sa.originX + 8.0f - ex, sa.originY + 8.0f - ey, sa.originZ + 8.0f - ez);
            float db = distSq(sb.originX + 8.0f - ex, sb.originY + 8.0f - ey, sb.originZ + 8.0f - ez);
            return Float.compare(da, db);
        });

        ExecutorService pool = PreviewStructureBuilder.getWorkerPool();
        for (int gridIdx : order) {
            pool.execute(() -> {
                SectionMeshData data = SectionMeshCompiler.compileSection(g, access, gridIdx, gen, compileGeneration);
                if (data != null) {
                    completedSectionQueue.offer(data);
                }
            });
        }
    }

    private static float distSq(float dx, float dy, float dz) {
        return dx * dx + dy * dy + dz * dz;
    }

    private void markOverlappingSlicesAndCapsStale(PreviewVoxelGrid g, int[] dirtySectionIndices) {
        if (sliceCache.isEmpty() && buildUpCapCache.isEmpty()) {
            return;
        }
        boolean anySliceStale = false;
        boolean anyCapStale = false;
        for (int gridIdx : dirtySectionIndices) {
            PreviewSubChunk sec = g.getSectionByGridIndex(gridIdx);
            if (sec == null) {
                continue;
            }
            int minY = sec.originY - 1;
            int maxY = sec.originY + PreviewSubChunk.SECTION_SIZE;
            for (Integer wy : sliceCache.keySet()) {
                if (wy >= minY && wy <= maxY) {
                    staleSliceYs.add(wy);
                    anySliceStale = true;
                }
            }
            for (Integer wy : buildUpCapCache.keySet()) {
                if (wy >= minY && wy <= maxY) {
                    staleCapYs.add(wy);
                    anyCapStale = true;
                }
            }
        }
        if (anySliceStale || desiredSliceWorldY != Integer.MIN_VALUE) {
            sliceCompileGeneration.incrementAndGet();
            desiredSliceWorldY = Integer.MIN_VALUE;
            completedSliceQueue.clear();
        }
        if (anyCapStale || desiredCapWorldY != Integer.MIN_VALUE) {
            capCompileGeneration.incrementAndGet();
            desiredCapWorldY = Integer.MIN_VALUE;
            completedCapQueue.clear();
        }
    }

    public void invalidateSliceAndCapCaches() {
        for (SectionGpuMesh mesh : sliceCache.values()) {
            sceneGpuBytes -= mesh.getTotalBytes();
            mesh.dispose();
        }
        sliceCache.clear();
        staleSliceYs.clear();
        sliceCompileGeneration.incrementAndGet();
        completedSliceQueue.clear();
        desiredSliceWorldY = Integer.MIN_VALUE;
        disposeBuildUpCap();
    }

    private void disposeBuildUpCap() {
        for (SectionGpuMesh mesh : buildUpCapCache.values()) {
            sceneGpuBytes -= mesh.getTotalBytes();
            mesh.dispose();
        }
        buildUpCapCache.clear();
        staleCapYs.clear();
        capCompileGeneration.incrementAndGet();
        desiredCapWorldY = Integer.MIN_VALUE;
        completedCapQueue.clear();
    }

    private static boolean hasTesrMainThread(TileEntity te) {
        try {
            return TileEntityRendererDispatcher.instance.getRenderer(te) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void clearGpuMeshes() {
        compileGeneration.incrementAndGet();
        materialHighlightGeneration.incrementAndGet();
        upgradeHighlightGeneration.incrementAndGet();
        completedSectionQueue.clear();
        fallbacksBySection.clear();
        fallbackMeshDirty = false;
        pendingMainThreadTiles.clear();
        completedMaterialHighlight.clear();
        completedUpgradeHighlight.clear();

        if (sectionMeshes != null) {
            for (int i = 0; i < sectionMeshes.length; i++) {
                if (sectionMeshes[i] != null) {
                    sectionMeshes[i].dispose();
                    sectionMeshes[i] = null;
                }
            }
            sectionMeshes = null;
        }
        if (fallbackMesh != null) {
            fallbackMesh.dispose();
            fallbackMesh = null;
        }
        invalidateSliceAndCapCaches();
        materialHighlightMesh.clear();
        upgradeHighlightMesh.clear();
        sceneGpuBytes = 0L;
        totalScheduledSections = 0;
        completedSections = 0;
    }

    public void dispose() {
        clearGpuMeshes();
        materialHighlightMesh.dispose();
        upgradeHighlightMesh.dispose();
        fboTarget.dispose();
        grid = null;
        blockAccess = null;
        machine = null;
    }

    public float[] getProjMatrix() {
        return projMatrix;
    }

    public float[] getModelViewMatrix() {
        return modelViewMatrix;
    }

    public float getCompileProgress() {
        if (totalScheduledSections <= 0) {
            return 1.0f;
        }
        return Math.min(1.0f, (float) completedSections / (float) totalScheduledSections);
    }

    public boolean isCompiling() {
        return totalScheduledSections > 0 && completedSections < totalScheduledSections;
    }

    public long getSceneGpuBytes() {
        return sceneGpuBytes + materialHighlightMesh.getByteSize() + upgradeHighlightMesh.getByteSize();
    }

    public boolean isVramBudgetExceeded() {
        return vramBudgetExceeded;
    }

    public int getTesrTruncatedCount() {
        return Math.max(0, lastVisibleTesrTotal - lastRenderedTesrCount);
    }

    public int getLastDrawnSections() {
        return lastDrawnSections;
    }

    public int getLastCulledSections() {
        return lastCulledSections;
    }

    public int getHighlightedMaterialBlockCount() {
        return materialHighlightMesh.getBlockCount();
    }
}
