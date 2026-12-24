package com.shiver.mmceu.client.preview.world;

import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.client.preview.data.PreviewBlockAccess;
import com.shiver.mmceu.client.preview.data.PreviewStructureBuilder;
import com.shiver.mmceu.client.preview.data.PreviewSubChunk;
import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.client.preview.render.PreviewFrustum;
import com.shiver.mmceu.client.preview.render.SectionMeshCompiler;
import hellfirepvp.modularmachinery.client.ClientScheduler;
import hellfirepvp.modularmachinery.common.block.BlockController;
import hellfirepvp.modularmachinery.common.block.BlockFactoryController;
import hellfirepvp.modularmachinery.common.data.Config;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Single-projection lifecycle, state machine, dirty-section scheduler, debounce controller,
 * and completion tracker for in-world structure previews.
 */
public final class WorldPreviewManager {

    public static final WorldPreviewManager INSTANCE = new WorldPreviewManager();

    // Per-frame main-thread budgets (shared across 3D sections and per-section layer tiles)
    private static final long MAX_UPLOAD_NANOS_PER_FRAME   = 2_000_000L;         // 2.0 ms
    private static final long MAX_UPLOAD_BYTES_PER_FRAME   = 6L * 1024L * 1024L; // 6 MiB
    private static final long MAX_SNAPSHOT_NANOS_PER_FRAME = 1_200_000L;         // 1.2 ms
    private static final int  MAX_SNAPSHOTS_PER_FRAME      = 12;
    private static final int  MAX_PENDING_TILES_PER_FRAME  = 16;

    // Debounce & cycle timings
    private static final long MOVE_DEBOUNCE_MS            = 150L;
    private static final long ROTATE_DEBOUNCE_MS          = 120L;
    private static final long LAYER_CAP_SCRUB_DEBOUNCE_MS = 35L;
    private static final long BLOCK_CYCLE_INTERVAL_MS     = 1500L;
    private static final long TRANSIENT_TOAST_MS          = 2000L;
    private static final int  PERSISTENT_HUD_TICK_PERIOD  = 10;

    private static final class LayerTileCompileResult {
        final WorldPreviewRenderer.LayerCacheKind       kind;
        final int                                       targetGridY;
        final WorldSectionCompiler.WorldSectionMeshData data;

        LayerTileCompileResult(WorldPreviewRenderer.LayerCacheKind kind,
                               int targetGridY,
                               WorldSectionCompiler.WorldSectionMeshData data) {
            this.kind = kind;
            this.targetGridY = targetGridY;
            this.data = data;
        }
    }

    private final WorldPreviewRenderer renderer = new WorldPreviewRenderer();
    @Nullable private ServerDiagnosticOverlay serverDiagnostic;

    /** Server positions are already in world coordinates, independent of the local projection transform. */
    public void applyServerDiagnostic(BlockPos controller, ResourceLocation machine, EnumFacing facing,
                                      StructureDiagnostic diagnostic) {
        if (diagnostic.faults.isEmpty()) {
            if (serverDiagnostic != null && serverDiagnostic.matches(controller, machine, facing)) serverDiagnostic = null;
            return;
        }
        serverDiagnostic = new ServerDiagnosticOverlay(controller, machine, facing, diagnostic);
        StructureDiagnostic.Fault first = diagnostic.faults.get(0);
        sendTransientActionBar("mmce.world_preview.action.server_fault", machine.toString(), diagnostic.totalFaults,
                new TextComponentTranslation("mmce.world_preview.fault." + first.kind.name()), first.x, first.y, first.z);
    }

    private final AtomicInteger buildGeneration       = new AtomicInteger(0);
    private final AtomicInteger compileGeneration     = new AtomicInteger(0);
    private final AtomicInteger inFlightCompiles      = new AtomicInteger(0);
    private final AtomicInteger layerCacheGen         = new AtomicInteger(0);
    private final AtomicInteger inFlightLayerCompiles = new AtomicInteger(0);

    @Nullable
    private WorldPreviewPlacement placement;
    @Nullable
    private CompletableFuture<PreviewStructureBuilder.BuildResult> pendingBuild;
    @Nullable
    private PreviewVoxelGrid   activeGrid;
    @Nullable
    private PreviewBlockAccess activeBlockAccess;

    // Incremental section dirty queue & completion queues
    private final IntOpenHashSet dirtySections = new IntOpenHashSet(64);
    private final IntOpenHashSet dirtyScratch  = new IntOpenHashSet(16);
    private final ConcurrentLinkedQueue<WorldSectionCompiler.WorldSectionMeshData> completedSectionQueue =
        new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<LayerTileCompileResult> completedLayerQueue =
        new ConcurrentLinkedQueue<>();
    private final Set<Long> inFlightLayerTileKeys = ConcurrentHashMap.newKeySet();
    private final ArrayDeque<PreviewStructureBuilder.PendingTileInit> pendingMainThreadTiles = new ArrayDeque<>();

    // Per-section O(S) completion & auto-follow tracking
    private int[]     incompleteMaskBySection  = new int[0];
    private boolean[] unloadedBySection        = new boolean[0];
    private int[]     verifiedEpochBySection   = new int[0];
    private int       currentVerifyEpoch       = 0;
    private int       lowestIncompletePatternY = Integer.MAX_VALUE;
    private boolean   completionDirty          = false;

    // Debounce timers, rotation-anchor tracking, & visual feedback state
    private long     pendingMoveRefreshDeadlineMs   = 0L;
    private long     pendingRotateRebuildDeadlineMs = 0L;
    private long     layerScrubCooldownDeadlineMs   = 0L;
    private long     lastCycleMs                    = 0L;
    private long     placedTimestampMs              = 0L;
    private long     transientMessageUntilMs        = 0L;
    private int      persistentHudTickCounter       = 0;
    private boolean  adaptDistanceOnFirstBuild      = false;
    private boolean  pendingGpuDispose              = false;
    @Nullable
    private BlockPos lastPlacingTargetBase;
    @Nullable
    private BlockPos pendingConfirmTargetBase;

    private WorldPreviewManager() {
    }

    // ---- Public Lifecycle API ----

    public boolean hasActivePreview() {
        return placement != null;
    }

    public boolean isPlacing() {
        return placement != null && placement.isPlacing();
    }

    public boolean isPlaced() {
        return placement != null && placement.isPlaced();
    }

    @Nullable
    public WorldPreviewPlacement getPlacement() {
        return placement;
    }

    public int getActiveDynamicPatternSize() {
        return placement != null ? placement.getDynamicPatternSize() : 0;
    }

    /**
     * Enters {@code PLACING} mode for the given machine (from JEI / Blueprint "Project to World").
     * Does NOT clone any {@link hellfirepvp.modularmachinery.common.util.BlockArray} on the main thread.
     */
    public boolean startPreview(@Nonnull DynamicMachine machine, int dynamicPatternSize, long tickSnap) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer player = mc.player;
        World world = mc.world;
        if (player == null || world == null) {
            return false;
        }

        clearInternal(false);

        long effectiveTick = tickSnap >= 0 ? tickSnap : ClientScheduler.getClientTick();
        BlockPos initialOrigin = player.getPosition();
        this.placement = new WorldPreviewPlacement(
            machine,
            WorldPreviewPlacement.State.PLACING,
            initialOrigin,
            EnumFacing.NORTH,
            dynamicPatternSize,
            effectiveTick,
            world.provider.getDimension()
        );
        this.adaptDistanceOnFirstBuild = true;
        this.lastCycleMs = System.currentTimeMillis();

        submitAsyncStructureBuild(machine, dynamicPatternSize, effectiveTick, EnumFacing.NORTH);
        sendTransientActionBar("mmce.world_preview.action.placing_start",
            machine.getLocalizedName(), WorldPreviewInputHandler.getRotateKeyDisplayName());
        return true;
    }

    /**
     * Immediately projects a machine snapped to a controller block (used by MachineProjector right-click),
     * or re-snaps the active projection if unlocked and matching the same machine.
     */
    public void projectOrSnapToController(@Nonnull DynamicMachine machine,
                                          @Nonnull BlockPos controllerPos,
                                          @Nonnull EnumFacing controllerFacing) {
        Minecraft mc = Minecraft.getMinecraft();
        World world = mc.world;
        if (world == null) {
            return;
        }
        EnumFacing facing = controllerFacing.getAxis().isHorizontal() ? controllerFacing : EnumFacing.NORTH;

        // If already projecting the SAME machine, re-snap in place preserving dynamicPatternSize
        if (placement != null && placement.getMachine().equals(machine)) {
            if (placement.isPlaced() && placement.isLocked()) {
                sendTransientActionBar("mmce.world_preview.action.locked_blocked");
                return;
            }
            snapActiveToController(controllerPos, facing);
            return;
        }

        // Start new projection directly in PLACED state anchored at controllerPos
        clearInternal(false);

        int dynSize = 0;
        long tick = ClientScheduler.getClientTick();
        this.placement = new WorldPreviewPlacement(
            machine,
            WorldPreviewPlacement.State.PLACED,
            controllerPos,
            facing,
            dynSize,
            tick,
            world.provider.getDimension()
        );
        this.placement.setSnappedToController(true);
        this.placement.setAutoFollowLayer(Config.worldPreviewAutoFollowLayer);
        this.adaptDistanceOnFirstBuild = false;
        this.placedTimestampMs = System.currentTimeMillis();
        this.lastCycleMs = this.placedTimestampMs;

        submitAsyncStructureBuild(machine, dynSize, tick, facing);
        sendTransientActionBar("mmce.world_preview.action.snapped_controller",
            machine.getLocalizedName(), controllerPos.getX(), controllerPos.getY(), controllerPos.getZ(), facingDisplay(facing));
    }

    /**
     * Re-snaps the currently active projection to the specified controller position and facing.
     */
    public boolean snapActiveToController(@Nonnull BlockPos controllerPos, @Nonnull EnumFacing facing) {
        if (placement == null) {
            return false;
        }
        if (placement.isPlaced() && placement.isLocked()) {
            sendTransientActionBar("mmce.world_preview.action.locked_blocked");
            return false;
        }

        EnumFacing normFacing = facing.getAxis().isHorizontal() ? facing : EnumFacing.NORTH;
        boolean facingChanged = placement.getFacing() != normFacing;
        placement.setState(WorldPreviewPlacement.State.PLACED);
        placement.setOriginPos(controllerPos);
        placement.setFacing(normFacing);
        placement.setSnappedToController(true);
        lastPlacingTargetBase = null;
        pendingConfirmTargetBase = null;
        placedTimestampMs = System.currentTimeMillis();
        pendingMoveRefreshDeadlineMs = 0L;

        if (facingChanged || activeGrid == null || activeGrid.getRotation() != normFacing) {
            pendingRotateRebuildDeadlineMs = 0L;
            submitAsyncStructureBuild(placement.getMachine(), placement.getDynamicPatternSize(), placement.getTickSnap(), normFacing);
        } else {
            invalidateAllSectionsForVerification();
        }

        sendTransientActionBar("mmce.world_preview.action.snapped_controller",
            placement.getMachine().getLocalizedName(),
            controllerPos.getX(), controllerPos.getY(), controllerPos.getZ(),
            facingDisplay(normFacing));
        return true;
    }

    /**
     * Confirms placement when currently in {@code PLACING} mode.
     * Computes the exact bottom-center anchor for the target facing even if a rotation debounce rebuild is pending.
     *
     * @return {@code true} if placement was confirmed (caller should consume the right-click event).
     */
    public boolean confirmPlacement() {
        if (placement == null || !placement.isPlacing()) {
            return false;
        }

        boolean needsRotationRebuild = pendingRotateRebuildDeadlineMs > 0L
            || (activeGrid != null && activeGrid.getRotation() != placement.getFacing())
            || (activeGrid == null && pendingBuild != null);

        // Immediately compute exact rotated bottom-center anchor so non-square structures never shift on confirm
        if (!placement.isSnappedToController() && lastPlacingTargetBase != null) {
            if (activeGrid != null) {
                placement.setOriginPos(
                    WorldPreviewPlacement.computeBottomCenterOrigin(lastPlacingTargetBase, activeGrid, placement.getFacing())
                );
            }
            pendingConfirmTargetBase = needsRotationRebuild ? lastPlacingTargetBase : null;
        } else {
            pendingConfirmTargetBase = null;
        }

        placement.setState(WorldPreviewPlacement.State.PLACED);
        placement.setAutoFollowLayer(Config.worldPreviewAutoFollowLayer);
        if (activeGrid != null) {
            placement.clampLayerToGrid(activeGrid);
            if (!placement.isAutoFollowLayer()) {
                placement.setLayerPatternY(activeGrid.getPatternMax().getY());
            }
        }
        placedTimestampMs = System.currentTimeMillis();
        pendingMoveRefreshDeadlineMs = 0L;

        if (pendingRotateRebuildDeadlineMs > 0L) {
            pendingRotateRebuildDeadlineMs = 0L;
            submitAsyncStructureBuild(placement.getMachine(), placement.getDynamicPatternSize(), placement.getTickSnap(), placement.getFacing());
        } else if (activeGrid != null && activeGrid.getRotation() == placement.getFacing()) {
            invalidateAllSectionsForVerification();
        }

        BlockPos o = placement.getOriginPos();
        sendTransientActionBar("mmce.world_preview.action.placed",
            o.getX(), o.getY(), o.getZ(), facingDisplay(placement.getFacing()),
            WorldPreviewInputHandler.getRotateKeyDisplayName(),
            WorldPreviewInputHandler.getClearKeyDisplayName());
        return true;
    }

    public void cancelPlacing() {
        if (placement != null && placement.isPlacing()) {
            clearInternal(true);
            sendActionBar("mmce.world_preview.action.cancelled");
        }
    }

    public void clearWithFeedback() {
        if (placement != null) {
            clearInternal(true);
            sendActionBar("mmce.world_preview.action.cleared");
        }
    }

    public void clear() {
        clearInternal(true);
    }

    public void onWorldUnload() {
        clearInternal(true);
    }

    public void onDisconnect() {
        clearInternal(true);
    }

    public void onResourceReload() {
        SectionMeshCompiler.clearStateCaches();
        if (placement != null && activeGrid != null) {
            renderer.clearAllLayerCaches();
            inFlightLayerTileKeys.clear();
            invalidateAllSectionsForVerification();
        } else {
            pendingGpuDispose = true;
        }
    }

    // ---- Positioning, Rotation, Layer & Lock Controls ----

    public void adjustPlacingDistance(double delta) {
        if (placement == null || !placement.isPlacing()) {
            return;
        }
        placement.setPlacingDistance(placement.getPlacingDistance() + delta);
        sendTransientActionBar("mmce.world_preview.action.distance", Math.round(placement.getPlacingDistance()));
    }

    /**
     * Nudges the placed preview along the given offset with zero VBO recompilation during movement,
     * scheduling a 150 ms debounced verification refresh.
     */
    public void nudge(int dx, int dy, int dz) {
        if (placement == null || !placement.isPlaced()) {
            return;
        }
        if (placement.isLocked()) {
            sendTransientActionBar("mmce.world_preview.action.locked_blocked");
            return;
        }
        placement.nudge(dx, dy, dz);
        placement.setSnappedToController(false);
        pendingConfirmTargetBase = null;
        pendingMoveRefreshDeadlineMs = System.currentTimeMillis() + MOVE_DEBOUNCE_MS;
        transientMessageUntilMs = 0L;
        sendPersistentStatusActionBar();
    }

    /**
     * Rotates the active preview 90° clockwise around its controller anchor (120 ms debounced async rebuild).
     */
    public void rotateClockwise() {
        if (placement == null) {
            return;
        }
        if (placement.isPlaced() && placement.isLocked()) {
            sendTransientActionBar("mmce.world_preview.action.locked_blocked");
            return;
        }
        EnumFacing next = placement.getFacing().rotateY();
        placement.setFacing(next);
        placement.setSnappedToController(false);
        pendingConfirmTargetBase = null;
        pendingRotateRebuildDeadlineMs = System.currentTimeMillis() + ROTATE_DEBOUNCE_MS;
        transientMessageUntilMs = 0L;
        sendPersistentStatusActionBar();
    }

    public void stepLayerY(int delta) {
        if (placement == null || !placement.isPlaced()) {
            return;
        }
        placement.stepLayerY(delta, activeGrid);
        if (inFlightLayerCompiles.get() > 0) {
            layerScrubCooldownDeadlineMs = System.currentTimeMillis() + LAYER_CAP_SCRUB_DEBOUNCE_MS;
        } else {
            layerScrubCooldownDeadlineMs = 0L;
        }
        transientMessageUntilMs = 0L;
        sendPersistentStatusActionBar();
    }

    public void cycleLayerMode() {
        if (placement == null || !placement.isPlaced()) {
            return;
        }
        placement.cycleLayerMode(activeGrid);
        if (placement.isAutoFollowLayer() && lowestIncompletePatternY != Integer.MAX_VALUE) {
            placement.setLayerPatternY(lowestIncompletePatternY);
        }
        layerScrubCooldownDeadlineMs = 0L;
        transientMessageUntilMs = 0L;
        sendPersistentStatusActionBar();
    }

    public void toggleLock() {
        if (placement == null || !placement.isPlaced()) {
            return;
        }
        boolean next = !placement.isLocked();
        placement.setLocked(next);
        sendTransientActionBar(next ? "mmce.world_preview.action.locked" : "mmce.world_preview.action.unlocked");
    }

    // ---- Event-Driven Local Dirty Hooks (O(1) AABB check) ----

    public void onWorldBlockChanged(int x, int y, int z) {
        onWorldBlockRangeChanged(x, y, z, x, y, z);
    }

    public void onWorldBlockRangeChanged(int x1, int y1, int z1, int x2, int y2, int z2) {
        if (placement == null || !placement.isPlaced() || activeGrid == null) {
            return;
        }
        int minX = Math.min(x1, x2);
        int minY = Math.min(y1, y2);
        int minZ = Math.min(z1, z2);
        int maxX = Math.max(x1, x2);
        int maxY = Math.max(y1, y2);
        int maxZ = Math.max(z1, z2);

        dirtyScratch.clear();
        if (markDirtyWorldRange(activeGrid, placement.getOriginPos(), minX, minY, minZ, maxX, maxY, maxZ, dirtyScratch)) {
            dirtySections.addAll(dirtyScratch);
            int yOff = activeGrid.getYOffset();
            int originY = placement.getOriginPos().getY();
            int minGridY = (minY - 1) - originY + yOff;
            int maxGridY = (maxY + 1) - originY + yOff;
            renderer.markLayerCachesRangeStale(minGridY, maxGridY, dirtyScratch);
        }
    }

    public void onChunkLoaded(int chunkX, int chunkZ) {
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;
        onWorldBlockRangeChanged(minX, 0, minZ, minX + 15, 255, minZ + 15);
    }

    public void onChunkUnloaded(int chunkX, int chunkZ) {
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;
        onWorldBlockRangeChanged(minX, 0, minZ, minX + 15, 255, minZ + 15);
    }

    /**
     * Pure-math O(1) AABB & section-index dirty mapper (public static for unit testing).
     * Expands the changed range by 1 block in all 6 directions so neighbor occlusion updates cleanly.
     *
     * @return {@code true} if at least one non-empty section overlapped and was added to {@code outDirty}.
     */
    public static boolean markDirtyWorldRange(@Nonnull PreviewVoxelGrid grid,
                                              @Nonnull BlockPos originPos,
                                              int minWorldX, int minWorldY, int minWorldZ,
                                              int maxWorldX, int maxWorldY, int maxWorldZ,
                                              @Nonnull IntOpenHashSet outDirty) {
        int yOff = grid.getYOffset();
        int renderOriginX = originPos.getX();
        int renderOriginY = originPos.getY() - yOff;
        int renderOriginZ = originPos.getZ();

        int structMinX = renderOriginX + grid.getWorldMin().getX();
        int structMinY = renderOriginY + grid.getWorldMin().getY();
        int structMinZ = renderOriginZ + grid.getWorldMin().getZ();
        int structMaxX = renderOriginX + grid.getWorldMax().getX();
        int structMaxY = renderOriginY + grid.getWorldMax().getY();
        int structMaxZ = renderOriginZ + grid.getWorldMax().getZ();

        // Expand changed range by 1 block to catch cross-boundary occlusion updates
        int cMinX = Math.max(structMinX, minWorldX - 1);
        int cMinY = Math.max(structMinY, minWorldY - 1);
        int cMinZ = Math.max(structMinZ, minWorldZ - 1);
        int cMaxX = Math.min(structMaxX, maxWorldX + 1);
        int cMaxY = Math.min(structMaxY, maxWorldY + 1);
        int cMaxZ = Math.min(structMaxZ, maxWorldZ + 1);

        if (cMinX > cMaxX || cMinY > cMaxY || cMinZ > cMaxZ) {
            return false;
        }

        int sMinX = (cMinX - renderOriginX) >> PreviewSubChunk.SECTION_SHIFT;
        int sMinY = (cMinY - renderOriginY) >> PreviewSubChunk.SECTION_SHIFT;
        int sMinZ = (cMinZ - renderOriginZ) >> PreviewSubChunk.SECTION_SHIFT;
        int sMaxX = (cMaxX - renderOriginX) >> PreviewSubChunk.SECTION_SHIFT;
        int sMaxY = (cMaxY - renderOriginY) >> PreviewSubChunk.SECTION_SHIFT;
        int sMaxZ = (cMaxZ - renderOriginZ) >> PreviewSubChunk.SECTION_SHIFT;

        boolean any = false;
        for (int sy = sMinY; sy <= sMaxY; sy++) {
            for (int sz = sMinZ; sz <= sMaxZ; sz++) {
                for (int sx = sMinX; sx <= sMaxX; sx++) {
                    int idx = grid.sectionGridIndex(sx, sy, sz);
                    if (idx >= 0 && grid.getSectionByGridIndex(idx) != null) {
                        outDirty.add(idx);
                        any = true;
                    }
                }
            }
        }
        return any;
    }

    /**
     * Pure-math O(S) lowest incomplete pattern-Y aggregator over per-section 16-bit Y bitmasks.
     *
     * @return lowest incomplete pattern Y, or {@link Integer#MAX_VALUE} if all sections are complete.
     */
    public static int computeLowestIncompletePatternY(@Nonnull PreviewVoxelGrid grid,
                                                      @Nonnull int[] incompleteMasksBySection) {
        int[] nonEmpty = grid.getNonEmptySectionIndices();
        int yOff = grid.getYOffset();
        int lowestGridY = Integer.MAX_VALUE;
        for (int i = 0; i < nonEmpty.length; i++) {
            int secIdx = nonEmpty[i];
            if (secIdx < 0 || secIdx >= incompleteMasksBySection.length) {
                continue;
            }
            int mask = incompleteMasksBySection[secIdx] & 0xFFFF;
            if (mask == 0) {
                continue;
            }
            PreviewSubChunk sec = grid.getSectionByGridIndex(secIdx);
            if (sec == null) {
                continue;
            }
            int localLowest = Integer.numberOfTrailingZeros(mask);
            int candidateGridY = sec.originY + localLowest;
            if (candidateGridY < lowestGridY) {
                lowestGridY = candidateGridY;
            }
        }
        return lowestGridY == Integer.MAX_VALUE ? Integer.MAX_VALUE : (lowestGridY - yOff);
    }

    // ---- Client Tick & Render-Frame Processing ----

    public void onClientTick() {
        Minecraft mc = Minecraft.getMinecraft();
        World world = mc.world;
        EntityPlayer player = mc.player;

        if (placement == null) {
            return;
        }
        if (world == null || player == null || world.provider.getDimension() != placement.getDimensionId()) {
            clearInternal(true);
            return;
        }

        long now = System.currentTimeMillis();

        // 1. Update PLACING raycast target (bottom-center ground alignment + controller smart snap)
        if (placement.isPlacing()) {
            boolean wasSnapped = placement.isSnappedToController();
            updatePlacingTarget(world, player);
            if (wasSnapped != placement.isSnappedToController() && now >= transientMessageUntilMs) {
                sendPersistentStatusActionBar();
            }
        }

        // 2. Flush 120 ms rotation debounce
        if (pendingRotateRebuildDeadlineMs > 0L && now >= pendingRotateRebuildDeadlineMs) {
            pendingRotateRebuildDeadlineMs = 0L;
            submitAsyncStructureBuild(
                placement.getMachine(),
                placement.getDynamicPatternSize(),
                placement.getTickSnap(),
                placement.getFacing()
            );
        }

        // 3. Flush 150 ms move debounce -> incremental background verification refresh (zero flicker)
        if (pendingMoveRefreshDeadlineMs > 0L && now >= pendingMoveRefreshDeadlineMs) {
            pendingMoveRefreshDeadlineMs = 0L;
            if (placement.isPlaced() && activeGrid != null) {
                invalidateAllSectionsForVerification();
            }
        }

        // 4. Incremental replaceable-block cycling (concurrency-safe: only mutate PreviewSubChunk when
        //    no background section/layer compile is actively reading it)
        if (activeGrid != null
            && activeGrid.hasDynamicSections()
            && inFlightCompiles.get() == 0
            && inFlightLayerCompiles.get() == 0
            && now - lastCycleMs >= BLOCK_CYCLE_INTERVAL_MS) {
            lastCycleMs = now;
            long tickSnap = ClientScheduler.getClientTick();
            placement.setTickSnap(tickSnap);
            int[] dirty = activeGrid.updateCyclingTick(tickSnap, activeBlockAccess, false, placement.getMachine());
            if (dirty.length > 0) {
                dirtyScratch.clear();
                for (int idx : dirty) {
                    dirtySections.add(idx);
                    dirtyScratch.add(idx);
                }
                renderer.markLayerCachesRangeStale(
                    activeGrid.getWorldMin().getY(), activeGrid.getWorldMax().getY(), dirtyScratch
                );
            }
        }

        // 5. Auto-clear when 100% of sections are verified complete (and loaded)
        if (placement.isPlaced()
            && activeGrid != null
            && pendingBuild == null
            && pendingMoveRefreshDeadlineMs == 0L
            && pendingRotateRebuildDeadlineMs == 0L
            && dirtySections.isEmpty()
            && inFlightCompiles.get() == 0
            && now - placedTimestampMs >= 250L
            && isEntireStructureVerifiedComplete()) {
            String machineName = placement.getMachine().getLocalizedName();
            clearInternal(true);
            sendActionBar("mmce.world_preview.action.completed", machineName);
            return;
        }

        // 6. Keep bottom-of-screen ActionBar hint continuously visible while a preview is active
        if (!mc.isGamePaused() && now >= transientMessageUntilMs) {
            if ((persistentHudTickCounter++ % PERSISTENT_HUD_TICK_PERIOD) == 0) {
                sendPersistentStatusActionBar();
            }
        }
    }

    public void renderWorld(float partialTicks) {
        if (serverDiagnostic != null && !serverDiagnostic.render(partialTicks)) serverDiagnostic = null;
        if (pendingGpuDispose) {
            pendingGpuDispose = false;
            renderer.disposeAllMeshes();
        }
        if (placement == null) {
            return;
        }
        // Poll async structure build BEFORE computing visualYawDelta and GL transforms so a completed
        // rotation rebuild never suffers a 1-frame double-90° jump or stale yOffset.
        pollPendingBuild();

        float visualYawDelta = 0.0f;
        if (activeGrid != null && activeGrid.getRotation() != placement.getFacing()) {
            int cwTurns = WorldPreviewPlacement.clockwiseQuarterTurns(activeGrid.getRotation(), placement.getFacing());
            visualYawDelta = -90.0f * cwTurns;
        }
        renderer.render(placement, partialTicks, visualYawDelta, this);
    }

    private void pollPendingBuild() {
        CompletableFuture<PreviewStructureBuilder.BuildResult> future = this.pendingBuild;
        if (future != null && future.isDone()) {
            this.pendingBuild = null;
            try {
                PreviewStructureBuilder.BuildResult result = future.getNow(null);
                if (result != null && result.getGeneration() == buildGeneration.get()) {
                    applyBuildResult(result);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Called by {@link WorldPreviewRenderer} once per render frame after frustum extraction.
     * Enforces strict main-thread budgets for snapshot capture and GPU VBO upload across both
     * 3D sections and per-section layer tiles.
     */
    void processFrameWork(@Nonnull World world,
                          @Nonnull EntityPlayer player,
                          @Nonnull PreviewFrustum frustum,
                          float localCamX,
                          float localCamY,
                          float localCamZ,
                          float renderDistBlocks) {
        if (placement == null) {
            return;
        }

        PreviewVoxelGrid grid = this.activeGrid;
        PreviewBlockAccess access = this.activeBlockAccess;
        if (grid == null || access == null) {
            return;
        }

        // 1. Drain completed GPU uploads (both 3D sections AND layer tiles) within shared <= 2.0 ms / <= 6 MiB budget
        int curCompileGen = compileGeneration.get();
        int curLayerGen = layerCacheGen.get();
        long uploadStart = System.nanoTime();
        long uploadedBytes = 0L;

        // Prioritize active layer tiles first so cut-plane caps appear promptly while still obeying budget
        LayerTileCompileResult layerCompleted;
        while ((layerCompleted = completedLayerQueue.poll()) != null) {
            if (layerCompleted.data.getGeneration() != curLayerGen) {
                continue;
            }
            uploadedBytes += renderer.uploadLayerTile(layerCompleted.kind, layerCompleted.targetGridY, layerCompleted.data);
            if (uploadedBytes >= MAX_UPLOAD_BYTES_PER_FRAME
                || (System.nanoTime() - uploadStart) >= MAX_UPLOAD_NANOS_PER_FRAME) {
                break;
            }
        }

        WorldSectionCompiler.WorldSectionMeshData completed;
        while (uploadedBytes < MAX_UPLOAD_BYTES_PER_FRAME
            && (System.nanoTime() - uploadStart) < MAX_UPLOAD_NANOS_PER_FRAME
            && (completed = completedSectionQueue.poll()) != null) {
            if (completed.getGeneration() != curCompileGen) {
                continue;
            }
            uploadedBytes += renderer.uploadSection(completed);
            int secIdx = completed.getSectionGridIndex();
            if (secIdx >= 0 && secIdx < incompleteMaskBySection.length) {
                incompleteMaskBySection[secIdx] = completed.getIncompleteMaskByY();
                unloadedBySection[secIdx] = completed.hasUnloadedBlocks();
                if (placement.isPlaced()) {
                    verifiedEpochBySection[secIdx] = currentVerifyEpoch;
                }
                completionDirty = true;
            }
        }

        // 1b. Rebuild main-thread fallback mesh if needed & drain deferred TileEntities
        renderer.rebuildFallbackMeshIfDirty(curCompileGen);
        drainPendingMainThreadTiles(grid, access);

        // 1c. Recompute O(S) lowest incomplete layer & auto-follow
        if (completionDirty) {
            completionDirty = false;
            lowestIncompletePatternY = computeLowestIncompletePatternY(grid, incompleteMaskBySection);
            if (placement.isPlaced() && placement.isAutoFollowLayer() && lowestIncompletePatternY != Integer.MAX_VALUE) {
                placement.setLayerPatternY(lowestIncompletePatternY);
            }
        }

        // 2. Shared main-thread snapshot budget across per-section layer tiles AND dirty 3D sections
        long snapStart = System.nanoTime();
        int snapshotsUsed = 0;
        int maxInFlight = Math.max(8, PreviewStructureBuilder.getWorkerThreadCount() * 4);

        // 2a. Prioritize active cut-plane / single-layer visible tiles (compact 1-2 slice snapshots!)
        snapshotsUsed += dispatchActiveLayerTilesWithinBudget(
            world, grid, access, frustum, localCamX, localCamY, localCamZ, renderDistBlocks,
            snapStart, snapshotsUsed, maxInFlight
        );

        // 2b. Dispatch prioritized dirty 3D section snapshots with remaining frame budget
        if (!dirtySections.isEmpty()
            && snapshotsUsed < MAX_SNAPSHOTS_PER_FRAME
            && (System.nanoTime() - snapStart) < MAX_SNAPSHOT_NANOS_PER_FRAME
            && inFlightCompiles.get() < maxInFlight) {
            dispatchPrioritizedDirtySections(
                world, grid, access, frustum, localCamX, localCamY, localCamZ,
                snapStart, snapshotsUsed, maxInFlight
            );
        }
    }

    private void applyBuildResult(@Nonnull PreviewStructureBuilder.BuildResult result) {
        if (placement == null) {
            return;
        }
        PreviewVoxelGrid newGrid = result.getGrid();
        PreviewBlockAccess newAccess = result.getBlockAccess();

        this.activeGrid = newGrid;
        this.activeBlockAccess = newAccess;
        placement.setDynamicPatternSize(result.getResolvedDynamicPatternSize());

        if (adaptDistanceOnFirstBuild) {
            adaptDistanceOnFirstBuild = false;
            placement.adaptPlacingDistance(newGrid);
        }
        // Finalize rotated bottom-center anchor if player confirmed placement while rotation rebuild was in flight
        if (pendingConfirmTargetBase != null) {
            placement.setOriginPos(WorldPreviewPlacement.computeBottomCenterOrigin(pendingConfirmTargetBase, newGrid));
            pendingConfirmTargetBase = null;
        }
        placement.clampLayerToGrid(newGrid);
        if (placement.getLayerMode() == WorldPreviewPlacement.LayerMode.ALL && !placement.isAutoFollowLayer()) {
            placement.setLayerPatternY(newGrid.getPatternMax().getY());
        }

        // Reset GPU meshes and section tracking arrays
        compileGeneration.incrementAndGet();
        layerCacheGen.incrementAndGet();
        completedSectionQueue.clear();
        completedLayerQueue.clear();
        inFlightLayerTileKeys.clear();
        dirtySections.clear();
        pendingMainThreadTiles.clear();
        if (!result.getPendingMainThreadTiles().isEmpty()) {
            pendingMainThreadTiles.addAll(result.getPendingMainThreadTiles());
        }

        renderer.resetForGrid(newGrid, newAccess);

        int slots = newGrid.getSectionSlotCount();
        this.incompleteMaskBySection = new int[slots];
        this.unloadedBySection = new boolean[slots];
        this.verifiedEpochBySection = new int[slots];
        this.currentVerifyEpoch++;
        this.lowestIncompletePatternY = newGrid.getPatternMin().getY();
        this.completionDirty = false;

        for (int idx : newGrid.getNonEmptySectionIndices()) {
            dirtySections.add(idx);
        }
    }

    private void dispatchPrioritizedDirtySections(World world,
                                                  PreviewVoxelGrid grid,
                                                  PreviewBlockAccess access,
                                                  PreviewFrustum frustum,
                                                  float localCamX,
                                                  float localCamY,
                                                  float localCamZ,
                                                  long snapStart,
                                                  int snapshotsUsed,
                                                  int maxInFlight) {
        if (placement == null) {
            return;
        }
        int slotsAvailable = Math.min(MAX_SNAPSHOTS_PER_FRAME - snapshotsUsed, maxInFlight - inFlightCompiles.get());
        if (slotsAvailable <= 0) {
            return;
        }

        IntArrayList candidates = new IntArrayList(dirtySections.size());
        IntIterator it = dirtySections.iterator();
        while (it.hasNext()) {
            candidates.add(it.nextInt());
        }

        candidates.sort((a, b) -> {
            PreviewSubChunk sa = grid.getSectionByGridIndex(a);
            PreviewSubChunk sb = grid.getSectionByGridIndex(b);
            if (sa == null || sb == null) {
                return 0;
            }
            boolean visA = frustum.intersectsAABB(sa.originX, sa.originY, sa.originZ, sa.originX + 16, sa.originY + 16, sa.originZ + 16);
            boolean visB = frustum.intersectsAABB(sb.originX, sb.originY, sb.originZ, sb.originX + 16, sb.originY + 16, sb.originZ + 16);
            if (visA != visB) {
                return visA ? -1 : 1;
            }
            float da = distSq(sa.originX + 8.0f - localCamX, sa.originY + 8.0f - localCamY, sa.originZ + 8.0f - localCamZ);
            float db = distSq(sb.originX + 8.0f - localCamX, sb.originY + 8.0f - localCamY, sb.originZ + 8.0f - localCamZ);
            return Float.compare(da, db);
        });

        final int gen = compileGeneration.get();
        final boolean verifyAgainstWorld = placement.isPlaced();
        final DynamicMachine machine = placement.getMachine();
        final int renderOriginX = placement.getRenderOriginX();
        final int renderOriginY = placement.getRenderOriginY(grid.getYOffset());
        final int renderOriginZ = placement.getRenderOriginZ();
        final ExecutorService pool = PreviewStructureBuilder.getWorkerPool();

        int dispatched = 0;
        for (int i = 0, n = candidates.size(); i < n && dispatched < slotsAvailable; i++) {
            int secIdx = candidates.getInt(i);
            dirtySections.remove(secIdx);
            PreviewSubChunk sec = grid.getSectionByGridIndex(secIdx);
            if (sec == null) {
                continue;
            }

            WorldChunkSnapshot snapshot = verifyAgainstWorld
                ? WorldChunkSnapshot.capture(world, grid, sec, machine, renderOriginX, renderOriginY, renderOriginZ)
                : WorldChunkSnapshot.createAllAir(renderOriginX + sec.originX, renderOriginY + sec.originY, renderOriginZ + sec.originZ);

            inFlightCompiles.incrementAndGet();
            pool.execute(() -> {
                try {
                    WorldSectionCompiler.WorldSectionMeshData data = WorldSectionCompiler.compileSection(
                        grid, access, machine, snapshot, secIdx, verifyAgainstWorld, gen, compileGeneration
                    );
                    if (data != null && compileGeneration.get() == gen) {
                        completedSectionQueue.offer(data);
                    }
                } finally {
                    inFlightCompiles.decrementAndGet();
                }
            });

            dispatched++;
            if ((System.nanoTime() - snapStart) >= MAX_SNAPSHOT_NANOS_PER_FRAME) {
                break;
            }
        }
    }

    private int dispatchActiveLayerTilesWithinBudget(World world,
                                                     PreviewVoxelGrid grid,
                                                     PreviewBlockAccess access,
                                                     PreviewFrustum frustum,
                                                     float localCamX,
                                                     float localCamY,
                                                     float localCamZ,
                                                     float renderDistBlocks,
                                                     long snapStart,
                                                     int snapshotsUsed,
                                                     int maxInFlight) {
        if (placement == null) {
            return 0;
        }
        if (layerScrubCooldownDeadlineMs > 0L && System.currentTimeMillis() < layerScrubCooldownDeadlineMs) {
            return 0;
        }
        layerScrubCooldownDeadlineMs = 0L;

        WorldPreviewPlacement.LayerMode mode = placement.getLayerMode();
        if (mode == WorldPreviewPlacement.LayerMode.ALL) {
            return 0;
        }

        int minGridY = placement.getEffectiveMinGridY(grid);
        int maxGridY = placement.getEffectiveMaxGridY(grid);
        int worldMinY = grid.getWorldMin().getY();
        int worldMaxY = grid.getWorldMax().getY();

        boolean wantSingle = (mode == WorldPreviewPlacement.LayerMode.SINGLE_LAYER)
            || (mode == WorldPreviewPlacement.LayerMode.LAYER_RANGE && minGridY == maxGridY);

        int dispatched = 0;
        if (wantSingle) {
            dispatched += dispatchLayerTilesForTarget(
                world, grid, access, frustum, localCamX, localCamY, localCamZ, renderDistBlocks,
                WorldPreviewRenderer.LayerCacheKind.SINGLE_LAYER, minGridY,
                snapStart, snapshotsUsed, maxInFlight
            );
            return dispatched;
        }

        if (maxGridY < worldMaxY) {
            dispatched += dispatchLayerTilesForTarget(
                world, grid, access, frustum, localCamX, localCamY, localCamZ, renderDistBlocks,
                WorldPreviewRenderer.LayerCacheKind.TOP_CAP, maxGridY,
                snapStart, snapshotsUsed + dispatched, maxInFlight
            );
        }

        if (minGridY > worldMinY
            && snapshotsUsed + dispatched < MAX_SNAPSHOTS_PER_FRAME
            && (System.nanoTime() - snapStart) < MAX_SNAPSHOT_NANOS_PER_FRAME) {
            dispatched += dispatchLayerTilesForTarget(
                world, grid, access, frustum, localCamX, localCamY, localCamZ, renderDistBlocks,
                WorldPreviewRenderer.LayerCacheKind.BOTTOM_CAP, minGridY,
                snapStart, snapshotsUsed + dispatched, maxInFlight
            );
        }
        return dispatched;
    }

    private int dispatchLayerTilesForTarget(World world,
                                            PreviewVoxelGrid grid,
                                            PreviewBlockAccess access,
                                            PreviewFrustum frustum,
                                            float localCamX,
                                            float localCamY,
                                            float localCamZ,
                                            float renderDistBlocks,
                                            WorldPreviewRenderer.LayerCacheKind kind,
                                            int targetGridY,
                                            long snapStart,
                                            int snapshotsUsed,
                                            int maxInFlight) {
        if (placement == null) {
            return 0;
        }
        int sy = targetGridY >> PreviewSubChunk.SECTION_SHIFT;
        int ly = targetGridY & PreviewSubChunk.SECTION_MASK;
        if (sy < grid.getSecMinY() || sy >= grid.getSecMinY() + grid.getSecSizeY()) {
            return 0;
        }
        int slotsAvailable = Math.min(MAX_SNAPSHOTS_PER_FRAME - snapshotsUsed, maxInFlight - inFlightLayerCompiles.get());
        if (slotsAvailable <= 0) {
            return 0;
        }

        int secMinX = grid.getSecMinX();
        int secMaxX = secMinX + grid.getSecSizeX();
        int secMinZ = grid.getSecMinZ();
        int secMaxZ = secMinZ + grid.getSecSizeZ();
        float maxDistSq = (renderDistBlocks + 16.0f) * (renderDistBlocks + 16.0f);

        IntArrayList candidates = null;
        for (int sz = secMinZ; sz < secMaxZ; sz++) {
            for (int sx = secMinX; sx < secMaxX; sx++) {
                int secIdx = grid.sectionGridIndex(sx, sy, sz);
                if (secIdx < 0) {
                    continue;
                }
                PreviewSubChunk sec = grid.getSectionByGridIndex(secIdx);
                if (sec == null || !sec.hasAnyBlockInLocalY(ly)) {
                    continue;
                }
                if (renderer.hasFreshLayerTile(kind, targetGridY, secIdx)) {
                    continue;
                }
                long tileKey = packLayerTileKey(kind, targetGridY, secIdx);
                if (inFlightLayerTileKeys.contains(tileKey)) {
                    continue;
                }
                float dx = (sec.originX + 8.0f) - localCamX;
                float dy = (targetGridY + 0.5f) - localCamY;
                float dz = (sec.originZ + 8.0f) - localCamZ;
                if (dx * dx + dy * dy + dz * dz > maxDistSq) {
                    continue;
                }
                if (candidates == null) {
                    candidates = new IntArrayList(16);
                }
                candidates.add(secIdx);
            }
        }
        if (candidates == null || candidates.isEmpty()) {
            return 0;
        }

        // Prioritize frustum-visible tiles first, then nearest to player
        if (candidates.size() > 1) {
            candidates.sort((a, b) -> {
                PreviewSubChunk sa = grid.getSectionByGridIndex(a);
                PreviewSubChunk sb = grid.getSectionByGridIndex(b);
                if (sa == null || sb == null) {
                    return 0;
                }
                boolean visA = frustum.intersectsAABB(sa.originX, targetGridY, sa.originZ, sa.originX + 16, targetGridY + 1, sa.originZ + 16);
                boolean visB = frustum.intersectsAABB(sb.originX, targetGridY, sb.originZ, sb.originX + 16, targetGridY + 1, sb.originZ + 16);
                if (visA != visB) {
                    return visA ? -1 : 1;
                }
                float da = distSq(sa.originX + 8.0f - localCamX, targetGridY + 0.5f - localCamY, sa.originZ + 8.0f - localCamZ);
                float db = distSq(sb.originX + 8.0f - localCamX, targetGridY + 0.5f - localCamY, sb.originZ + 8.0f - localCamZ);
                return Float.compare(da, db);
            });
        }

        final int lGen = layerCacheGen.get();
        final boolean verifyAgainstWorld = placement.isPlaced();
        final DynamicMachine machine = placement.getMachine();
        final int renderOriginX = placement.getRenderOriginX();
        final int renderOriginY = placement.getRenderOriginY(grid.getYOffset());
        final int renderOriginZ = placement.getRenderOriginZ();
        final boolean includeBelowY = (kind == WorldPreviewRenderer.LayerCacheKind.TOP_CAP);
        final boolean includeAboveY = (kind == WorldPreviewRenderer.LayerCacheKind.BOTTOM_CAP);
        final PreviewBlockAccess filteredAccess = switch (kind) {
            case SINGLE_LAYER -> access.sliceView(targetGridY);
            case TOP_CAP -> access.clampedView(targetGridY);
            case BOTTOM_CAP -> access.clampedBottomView(targetGridY);
        };
        final ExecutorService pool = PreviewStructureBuilder.getWorkerPool();

        int dispatched = 0;
        for (int i = 0, n = candidates.size(); i < n && dispatched < slotsAvailable; i++) {
            int secIdx = candidates.getInt(i);
            PreviewSubChunk sec = grid.getSectionByGridIndex(secIdx);
            if (sec == null) {
                continue;
            }
            final long tileKey = packLayerTileKey(kind, targetGridY, secIdx);
            if (!inFlightLayerTileKeys.add(tileKey)) {
                continue;
            }

            WorldChunkSnapshot snapshot = verifyAgainstWorld
                ? WorldChunkSnapshot.captureSingleLayer(
                    world, grid, sec, ly, includeBelowY, includeAboveY, machine,
                    renderOriginX, renderOriginY, renderOriginZ
                )
                : WorldChunkSnapshot.createAllAirSingleLayer(
                    renderOriginX + sec.originX, renderOriginY + sec.originY, renderOriginZ + sec.originZ,
                    ly, includeBelowY, includeAboveY
                );

            inFlightLayerCompiles.incrementAndGet();
            pool.execute(() -> {
                try {
                    WorldSectionCompiler.WorldSectionMeshData data = WorldSectionCompiler.compileSectionLayerTile(
                        grid, filteredAccess, machine, sec, snapshot, secIdx, targetGridY,
                        kind, verifyAgainstWorld, lGen, layerCacheGen
                    );
                    if (data != null && layerCacheGen.get() == lGen) {
                        completedLayerQueue.offer(new LayerTileCompileResult(kind, targetGridY, data));
                    }
                } finally {
                    inFlightLayerTileKeys.remove(tileKey);
                    inFlightLayerCompiles.decrementAndGet();
                }
            });

            dispatched++;
            if ((System.nanoTime() - snapStart) >= MAX_SNAPSHOT_NANOS_PER_FRAME) {
                break;
            }
        }
        return dispatched;
    }

    private static long packLayerTileKey(@Nonnull WorldPreviewRenderer.LayerCacheKind kind, int targetGridY, int secIdx) {
        return (((long) kind.ordinal() & 0x3L) << 56)
            | (((long) targetGridY & 0xFFFFFFL) << 32)
            | ((long) secIdx & 0xFFFFFFFFL);
    }

    private void drainPendingMainThreadTiles(PreviewVoxelGrid grid, PreviewBlockAccess access) {
        if (pendingMainThreadTiles.isEmpty() || placement == null) {
            return;
        }
        int drained = 0;
        while (drained < MAX_PENDING_TILES_PER_FRAME && !pendingMainThreadTiles.isEmpty()) {
            PreviewStructureBuilder.PendingTileInit init = pendingMainThreadTiles.poll();
            drained++;
            if (init == null) {
                break;
            }
            TileEntity te = PreviewStructureBuilder.createTileEntityOnMainThread(
                access, init.getWx(), init.getWy(), init.getWz(),
                init.getState(), init.getPreviewTag(), false, placement.getMachine(), init.isController()
            );
            if (te != null) {
                grid.putTileRecordWorld(
                    init.getWx(), init.getWy(), init.getWz(),
                    new PreviewSubChunk.TileRecord(te, init.getPreviewTag(), init.isController())
                );
                if (!(te instanceof TileMultiblockMachineController) && hasTesrMainThread(te)) {
                    int secIdx = grid.sectionGridIndex(
                        init.getWx() >> PreviewSubChunk.SECTION_SHIFT,
                        init.getWy() >> PreviewSubChunk.SECTION_SHIFT,
                        init.getWz() >> PreviewSubChunk.SECTION_SHIFT
                    );
                    renderer.addDeferredTesrPosition(secIdx, new BlockPos(init.getWx(), init.getWy(), init.getWz()));
                }
            }
        }
    }

    private void updatePlacingTarget(World world, EntityPlayer player) {
        if (placement == null) {
            return;
        }
        double range = placement.getPlacingDistance();
        RayTraceResult rtr = rayTraceLookBlock(player, range);

        if (rtr != null && rtr.typeOfHit == RayTraceResult.Type.BLOCK && rtr.getBlockPos() != null) {
            BlockPos hitPos = rtr.getBlockPos();
            IBlockState hitState = world.getBlockState(hitPos);
            Block hitBlock = hitState.getBlock();

            if (isCompatibleController(hitBlock, world, hitPos, placement.getMachine())) {
                EnumFacing ctrlFacing = resolveControllerFacing(world, hitPos, hitState);
                placement.setOriginPos(hitPos);
                placement.setSnappedToController(true);
                lastPlacingTargetBase = null;
                if (placement.getFacing() != ctrlFacing) {
                    placement.setFacing(ctrlFacing);
                    pendingRotateRebuildDeadlineMs = System.currentTimeMillis() + ROTATE_DEBOUNCE_MS;
                }
                return;
            }

            placement.setSnappedToController(false);
            BlockPos targetBase = hitPos.offset(rtr.sideHit);
            lastPlacingTargetBase = targetBase;
            if (activeGrid != null) {
                placement.setOriginPos(WorldPreviewPlacement.computeBottomCenterOrigin(targetBase, activeGrid, placement.getFacing()));
            } else {
                placement.setOriginPos(targetBase);
            }
        } else {
            placement.setSnappedToController(false);
            Vec3d eye = new Vec3d(player.posX, player.posY + player.getEyeHeight(), player.posZ);
            Vec3d look = player.getLook(1.0F);
            Vec3d end = eye.add(look.x * range, look.y * range, look.z * range);
            BlockPos airTarget = new BlockPos(MathHelper.floor(end.x), MathHelper.floor(end.y), MathHelper.floor(end.z));
            lastPlacingTargetBase = airTarget;
            if (activeGrid != null) {
                placement.setOriginPos(WorldPreviewPlacement.computeBottomCenterOrigin(airTarget, activeGrid, placement.getFacing()));
            } else {
                placement.setOriginPos(airTarget);
            }
        }
    }

    private void submitAsyncStructureBuild(@Nonnull DynamicMachine machine,
                                           int dynamicPatternSize,
                                           long tickSnap,
                                           @Nonnull EnumFacing rotation) {
        int gen = buildGeneration.incrementAndGet();
        PreviewStructureBuilder.BuildRequest req = new PreviewStructureBuilder.BuildRequest(
            machine, dynamicPatternSize, false, tickSnap, gen, rotation
        );
        this.pendingBuild = PreviewStructureBuilder.submitBuild(req, buildGeneration);
    }

    private void invalidateAllSectionsForVerification() {
        if (activeGrid == null) {
            return;
        }
        compileGeneration.incrementAndGet();
        layerCacheGen.incrementAndGet();
        completedSectionQueue.clear();
        completedLayerQueue.clear();
        inFlightLayerTileKeys.clear();
        currentVerifyEpoch++;
        dirtySections.clear();
        for (int idx : activeGrid.getNonEmptySectionIndices()) {
            dirtySections.add(idx);
        }
        renderer.markAllLayerCachesStale();
    }

    private boolean isEntireStructureVerifiedComplete() {
        if (activeGrid == null) {
            return false;
        }
        int[] nonEmpty = activeGrid.getNonEmptySectionIndices();
        if (nonEmpty.length == 0) {
            return false;
        }
        for (int i = 0; i < nonEmpty.length; i++) {
            int secIdx = nonEmpty[i];
            if (secIdx < 0 || secIdx >= verifiedEpochBySection.length) {
                return false;
            }
            if (verifiedEpochBySection[secIdx] != currentVerifyEpoch) {
                return false;
            }
            if (unloadedBySection[secIdx]) {
                return false;
            }
            if ((incompleteMaskBySection[secIdx] & 0xFFFF) != 0) {
                return false;
            }
        }
        return true;
    }

    private void clearInternal(boolean disposeGpuNow) {
        serverDiagnostic = null;
        buildGeneration.incrementAndGet();
        compileGeneration.incrementAndGet();
        layerCacheGen.incrementAndGet();
        pendingBuild = null;
        placement = null;
        activeGrid = null;
        activeBlockAccess = null;
        dirtySections.clear();
        completedSectionQueue.clear();
        completedLayerQueue.clear();
        inFlightLayerTileKeys.clear();
        pendingMainThreadTiles.clear();
        incompleteMaskBySection = new int[0];
        unloadedBySection = new boolean[0];
        verifiedEpochBySection = new int[0];
        lowestIncompletePatternY = Integer.MAX_VALUE;
        completionDirty = false;
        pendingMoveRefreshDeadlineMs = 0L;
        pendingRotateRebuildDeadlineMs = 0L;
        layerScrubCooldownDeadlineMs = 0L;
        transientMessageUntilMs = 0L;
        persistentHudTickCounter = 0;
        adaptDistanceOnFirstBuild = false;
        lastPlacingTargetBase = null;
        pendingConfirmTargetBase = null;

        if (disposeGpuNow) {
            if (Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
                renderer.disposeAllMeshes();
                pendingGpuDispose = false;
            } else {
                pendingGpuDispose = true;
            }
        }
    }

    // ---- Feedback & Helpers ----

    private void sendPersistentStatusActionBar() {
        if (placement == null) {
            return;
        }
        BlockPos o = placement.getOriginPos();
        Object facingText = facingDisplay(placement.getFacing());
        if (placement.isPlacing()) {
            if (placement.isSnappedToController()) {
                sendActionBar("mmce.world_preview.action.placing_snapped_persistent",
                    placement.getMachine().getLocalizedName(),
                    o.getX(), o.getY(), o.getZ(), facingText);
            } else {
                sendActionBar("mmce.world_preview.action.placing_persistent",
                    placement.getMachine().getLocalizedName(),
                    o.getX(), o.getY(), o.getZ(), facingText,
                    WorldPreviewInputHandler.getRotateKeyDisplayName());
            }
            return;
        }
        Object layerText = formatLayerStatus(placement);
        String clearKey = WorldPreviewInputHandler.getClearKeyDisplayName();
        if (placement.isLocked()) {
            sendActionBar("mmce.world_preview.action.status_locked",
                o.getX(), o.getY(), o.getZ(), facingText, layerText, clearKey);
        } else {
            sendActionBar("mmce.world_preview.action.status",
                o.getX(), o.getY(), o.getZ(), facingText, layerText,
                WorldPreviewInputHandler.getRotateKeyDisplayName(), clearKey);
        }
    }

    private void sendTransientActionBar(@Nonnull String translationKey, Object... args) {
        transientMessageUntilMs = System.currentTimeMillis() + TRANSIENT_TOAST_MS;
        persistentHudTickCounter = 0;
        sendActionBar(translationKey, args);
    }

    @Nonnull
    private Object formatLayerStatus(@Nonnull WorldPreviewPlacement p) {
        if (p.isAutoFollowLayer()) {
            int worldY = p.getOriginPos().getY() + p.getLayerPatternY();
            return new TextComponentTranslation("mmce.world_preview.layer_status.auto", worldY);
        }
        int worldY = p.getOriginPos().getY() + p.getLayerPatternY();
        return switch (p.getLayerMode()) {
            case ALL -> new TextComponentTranslation("mmce.world_preview.layer_mode.all");
            case ALL_BELOW -> new TextComponentTranslation("mmce.world_preview.layer_status.below", worldY);
            case SINGLE_LAYER -> new TextComponentTranslation("mmce.world_preview.layer_status.single", worldY);
            case ALL_ABOVE -> new TextComponentTranslation("mmce.world_preview.layer_status.above", worldY);
            case LAYER_RANGE -> new TextComponentTranslation("mmce.world_preview.layer_status.range",
                p.getOriginPos().getY() + p.getLayerRangeMinY(),
                p.getOriginPos().getY() + p.getLayerRangeMaxY());
        };
    }

    @Nonnull
    public static Object facingDisplay(@Nonnull EnumFacing facing) {
        return new TextComponentTranslation("mmce.world_preview.facing." + facing.getName());
    }

    public static void sendActionBar(@Nonnull String translationKey, Object... args) {
        EntityPlayer player = Minecraft.getMinecraft().player;
        if (player != null) {
            player.sendStatusMessage(new TextComponentTranslation(translationKey, args), true);
        }
    }

    public static boolean isCompatibleController(@Nonnull Block block,
                                                 @Nonnull World world,
                                                 @Nonnull BlockPos pos,
                                                 @Nonnull DynamicMachine targetMachine) {
        if (!(block instanceof BlockController ctrlBlock)) {
            return false;
        }
        boolean isFactoryBlock = (block instanceof BlockFactoryController);
        if (targetMachine.isFactoryOnly() && !isFactoryBlock) {
            return false;
        }
        if (isFactoryBlock && !targetMachine.isHasFactory() && !Config.enableFactoryControllerByDefault) {
            return false;
        }
        DynamicMachine parent = ctrlBlock.getParentMachine();
        if (parent != null) {
            return parent.equals(targetMachine);
        }
        TileEntity te = world.getTileEntity(pos);
        if (te instanceof TileMultiblockMachineController ctrlTe) {
            DynamicMachine bp = ctrlTe.getBlueprintMachine();
            if (targetMachine.isRequiresBlueprint()) {
                return bp != null && bp.equals(targetMachine);
            }
            return bp == null || bp.equals(targetMachine);
        }
        return !targetMachine.isRequiresBlueprint();
    }

    @Nonnull
    public static EnumFacing resolveControllerFacing(@Nonnull World world, @Nonnull BlockPos pos, @Nonnull IBlockState state) {
        TileEntity te = world.getTileEntity(pos);
        if (te instanceof TileMultiblockMachineController ctrl) {
            EnumFacing rot = ctrl.getControllerRotation();
            if (rot != null && rot.getAxis().isHorizontal()) {
                return rot;
            }
        }
        if (state.getBlock() instanceof BlockController) {
            EnumFacing f = state.getValue(BlockController.FACING);
            if (f != null && f.getAxis().isHorizontal()) {
                return f;
            }
        }
        return EnumFacing.NORTH;
    }

    @Nullable
    private static RayTraceResult rayTraceLookBlock(@Nonnull Entity e, double range) {
        float pitch = e.rotationPitch;
        float yaw = e.rotationYaw;
        Vec3d eyeVec = new Vec3d(e.posX, e.posY + e.getEyeHeight(), e.posZ);
        float f2 = MathHelper.cos(-yaw * 0.017453292F - (float) Math.PI);
        float f3 = MathHelper.sin(-yaw * 0.017453292F - (float) Math.PI);
        float f4 = -MathHelper.cos(-pitch * 0.017453292F);
        float f5 = MathHelper.sin(-pitch * 0.017453292F);
        Vec3d targetVec = eyeVec.add((double) (f3 * f4) * range, (double) f5 * range, (double) (f2 * f4) * range);
        RayTraceResult rtr = e.getEntityWorld().rayTraceBlocks(eyeVec, targetVec, false, true, false);
        if (rtr == null || rtr.typeOfHit != RayTraceResult.Type.BLOCK) {
            return null;
        }
        return rtr;
    }

    private static boolean hasTesrMainThread(TileEntity te) {
        try {
            return TileEntityRendererDispatcher.instance.getRenderer(te) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static float distSq(float dx, float dy, float dz) {
        return dx * dx + dy * dy + dz * dz;
    }
}
