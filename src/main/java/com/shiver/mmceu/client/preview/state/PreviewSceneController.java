package com.shiver.mmceu.client.preview.state;

import com.shiver.mmceu.structure.DynamicPatternSpec;

import com.shiver.mmceu.structure.CompiledStructure;

import com.shiver.mmceu.structure.MachineDefinition;

import com.shiver.mmceu.api.structure.BlockMatcher;

import com.shiver.mmceu.machine.BlockController;

import com.shiver.mmceu.core.block.ModContent;

import com.shiver.mmceu.MMCEUMod;

import com.shiver.mmceu.client.preview.ClientClock;

import com.shiver.mmceu.client.preview.data.PreviewUpgrade;

import com.shiver.mmceu.client.preview.data.PreviewMaterials;

import com.shiver.mmceu.client.preview.data.PreviewBlockAccess;
import com.shiver.mmceu.client.preview.data.PreviewStructureBuilder;
import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.client.preview.render.PreviewRenderEngine;
import com.shiver.mmceu.client.preview.render.VoxelRaycaster;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.World;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Shared state and lifecycle controller for a single {@link MachineDefinition} structure preview.
 * <p>
 * Shared seamlessly between the compact JEI embedded panel and the fullscreen Blueprint Inspector
 * so toggling fullscreen preserves camera, slice layer, highlights, and GPU meshes with zero recompilation.
 */
public final class PreviewSceneController {
    private static final long CYCLE_INTERVAL_MS          = 1500L;
    private static final long DRAG_HIGHLIGHT_DEBOUNCE_MS = 140L;

    public static final class SelectedBlockInfo {
        private final BlockPos        worldPos;
        private final BlockPos        relativePos;
        private final ItemStack       mainStack;
        private final String          displayName;
        private final List<ItemStack> replaceableVariants;

        public SelectedBlockInfo(@Nonnull BlockPos worldPos,
                                 @Nonnull BlockPos relativePos,
                                 @Nonnull ItemStack mainStack,
                                 @Nonnull String displayName,
                                 @Nonnull List<ItemStack> replaceableVariants) {
            this.worldPos = worldPos;
            this.relativePos = relativePos;
            this.mainStack = mainStack;
            this.displayName = displayName;
            this.replaceableVariants = replaceableVariants;
        }

        @Nonnull public BlockPos getWorldPos() { return worldPos; }
        @Nonnull public BlockPos getRelativePos() { return relativePos; }
        @Nonnull public ItemStack getMainStack() { return mainStack; }
        @Nonnull public String getDisplayName() { return displayName; }
        @Nonnull public List<ItemStack> getReplaceableVariants() { return replaceableVariants; }
    }

    private final MachineDefinition      machine;
    private final PreviewCamera       camera = new PreviewCamera();
    private final PreviewRenderEngine engine = new PreviewRenderEngine();
    private final AtomicInteger       buildGeneration = new AtomicInteger(0);

    @Nullable
    private CompletableFuture<PreviewStructureBuilder.BuildResult> pendingBuild;
    @Nullable
    private PreviewStructureBuilder.BuildResult                    activeBuild;

    private PreviewViewMode viewMode            = PreviewViewMode.FULL_3D;
    private int             currentLayerPatternY = 0;
    private boolean         layerSliderDragging = false;
    private boolean         highlightsDirtyAfterDrag = false;
    private long            lastDragLayerChangeMs    = 0L;

    private boolean highlightController = true;
    private boolean structureFormed     = false;
    private boolean cycleBlocks         = true;
    private int     dynamicPatternSize  = 0;
    private long    tickSnap            = ClientClock.ticks();
    private long    lastCycleMs         = System.currentTimeMillis();
    private boolean resetCameraOnNextBuild = true;

    @Nullable
    private SelectedBlockInfo selectedBlock;
    private List<PreviewMaterials.MaterialEntry> currentMaterials = Collections.emptyList();
    @Nullable
    private PreviewMaterials.ItemStackKey highlightedMaterialKey;
    @Nullable
    private Set<BlockMatcher> highlightedMaterialSourceInfos;
    private final IntOpenHashSet activeUpgradeIndices = new IntOpenHashSet();

    private ItemStack controllerIconStack = ItemStack.EMPTY;
    private long lastAccessMs = System.currentTimeMillis();
    private boolean disposed = false;

    public PreviewSceneController(@Nonnull MachineDefinition machine) {
        this.machine = machine;
        this.controllerIconStack = resolveControllerIcon(machine);
        for (DynamicPatternSpec dp : machine.blueprint.patterns) {
            this.dynamicPatternSize = Math.max(this.dynamicPatternSize, dp.minRepeats);
        }
        triggerAsyncRebuild(true);
    }

    public void touch() {
        this.lastAccessMs = System.currentTimeMillis();
    }

    public long getLastAccessMs() {
        return lastAccessMs;
    }

    public void triggerAsyncRebuild(boolean resetCamera) {
        if (disposed) {
            return;
        }
        this.resetCameraOnNextBuild = this.resetCameraOnNextBuild || resetCamera;
        int gen = buildGeneration.incrementAndGet();
        PreviewStructureBuilder.BuildRequest req = new PreviewStructureBuilder.BuildRequest(
            machine, dynamicPatternSize, structureFormed, tickSnap, gen
        );
        this.pendingBuild = PreviewStructureBuilder.submitBuild(req, buildGeneration);
    }

    /**
     * Per-frame update on the Minecraft render thread: consumes finished async snapshots,
     * processes time-sliced VBO uploads, updates smooth camera, and performs incremental block cycling.
     */
    public void tickRenderFrame() {
        if (disposed) {
            return;
        }
        touch();

        // 1. Poll async structure snapshot completion
        CompletableFuture<PreviewStructureBuilder.BuildResult> future = this.pendingBuild;
        if (future != null && future.isDone()) {
            this.pendingBuild = null;
            try {
                PreviewStructureBuilder.BuildResult res = future.getNow(null);
                if (res != null && res.getGeneration() == buildGeneration.get()) {
                    applyBuildResult(res);
                }
            } catch (Throwable ignored) {
            }
        }

        // 2. Drain time-sliced GPU VBO uploads (<= 2.5 ms / 8 MiB per frame) and enforce VRAM budget
        if (engine.processUploads()) {
            PreviewSceneCache.enforceBudget(machine);
        }

        // 3. Smooth camera damping
        if (camera.updateSmooth(System.nanoTime())) {
            engine.markDirty();
        }

        // 3b. Flush debounced highlight refresh once Y-slider drag settles
        if (highlightsDirtyAfterDrag
            && (!layerSliderDragging || System.currentTimeMillis() - lastDragLayerChangeMs >= DRAG_HIGHLIGHT_DEBOUNCE_MS)) {
            highlightsDirtyAfterDrag = false;
            refreshActiveHighlightsForCurrentLayer();
        }

        // 4. Incremental replaceable-block cycling (zero cost for static structures!)
        long nowMs = System.currentTimeMillis();
        if (cycleBlocks && activeBuild != null && nowMs - lastCycleMs >= CYCLE_INTERVAL_MS) {
            lastCycleMs = nowMs;
            PreviewVoxelGrid grid = activeBuild.getGrid();
            if (grid.hasDynamicSections()) {
                tickSnap = ClientClock.ticks();
                int[] dirty = grid.updateCyclingTick(tickSnap, activeBuild.getBlockAccess(), structureFormed, machine);
                if (dirty.length > 0) {
                    engine.recompileSections(dirty);
                    // Re-aggregate materials in O(U) (< 0.1 ms) so the Materials tab stays in sync with cycling blocks
                    refreshMaterialsForCurrentTick();
                    if (highlightedMaterialKey != null || highlightedMaterialSourceInfos != null) {
                        syncHighlightedKeyAfterCycle();
                        rebuildMaterialHighlight();
                    }
                    if (selectedBlock != null) {
                        refreshSelectedBlockInfo(selectedBlock.getWorldPos());
                    }
                }
            }
        }
    }

    private void applyBuildResult(@Nonnull PreviewStructureBuilder.BuildResult res) {
        this.activeBuild = res;
        this.currentMaterials = res.getMaterials();
        this.dynamicPatternSize = res.getResolvedDynamicPatternSize();

        PreviewVoxelGrid grid = res.getGrid();
        int minY = grid.getPatternMin().getY();
        int maxY = grid.getPatternMax().getY();
        if (resetCameraOnNextBuild) {
            camera.fitToBounds(grid.getWorldMin(), grid.getWorldMax(), true);
            this.currentLayerPatternY = maxY;
            this.resetCameraOnNextBuild = false;
        } else {
            this.currentLayerPatternY = clamp(this.currentLayerPatternY, minY, maxY);
        }

        engine.loadScene(machine, grid, res.getBlockAccess(), structureFormed, camera, res.getPendingMainThreadTiles());

        // Re-apply active highlights on rebuilt scene
        if (highlightedMaterialKey != null || highlightedMaterialSourceInfos != null) {
            syncHighlightedKeyAfterCycle();
            rebuildMaterialHighlight();
        }
        if (!activeUpgradeIndices.isEmpty()) {
            rebuildUpgradeHighlight();
        }
        if (viewMode == PreviewViewMode.SINGLE_SLICE) {
            engine.requestSingleSlice(getCurrentWorldY());
        } else if (viewMode == PreviewViewMode.BUILD_UP && currentLayerPatternY < maxY) {
            engine.requestBuildUpCap(getCurrentWorldY());
        }
        if (selectedBlock != null) {
            refreshSelectedBlockInfo(selectedBlock.getWorldPos());
        }
    }

    public void renderViewport(int absGuiX, int absGuiY, int drawX, int drawY, int width, int height) {
        if (disposed) {
            return;
        }
        engine.renderViewport(
            absGuiX, absGuiY, drawX, drawY, width, height,
            camera,
            viewMode,
            getCurrentWorldY(),
            highlightController,
            selectedBlock == null ? null : selectedBlock.getWorldPos(),
            false
        );
    }

    /**
     * Pure CPU two-level 3D-DDA raycast from local viewport coordinates.
     * Selects the hit block (or clears selection if clicked empty space).
     *
     * @return newly selected block info, or {@code null} if nothing was hit.
     */
    @Nullable
    public SelectedBlockInfo pickBlockAt(double localX, double localY, int viewportW, int viewportH) {
        if (activeBuild == null) {
            return null;
        }
        long t0 = PreviewRenderEngine.PROFILE_ENABLED ? System.nanoTime() : 0L;

        VoxelRaycaster.Ray ray = VoxelRaycaster.screenToWorldRay(
            localX, localY, viewportW, viewportH,
            engine.getProjMatrix(), engine.getModelViewMatrix()
        );
        if (ray == null) {
            clearSelection();
            return null;
        }

        PreviewVoxelGrid grid = activeBuild.getGrid();
        int minY = getMinVisibleWorldY(grid);
        int maxY = getMaxVisibleWorldY(grid);
        RayTraceResult hit = VoxelRaycaster.raycast(grid, activeBuild.getBlockAccess(), ray, minY, maxY, true);

        if (PreviewRenderEngine.PROFILE_ENABLED) {
            double us = (System.nanoTime() - t0) / 1000.0;
            MMCEUMod.LOG.info("[MMCE-PreviewProfile] CPU 3D-DDA raycast: {} us -> {}",
                String.format("%.1f", us), hit == null ? "MISS" : hit.getBlockPos());
        }

        if (hit == null || hit.getBlockPos() == null) {
            clearSelection();
            return null;
        }
        return refreshSelectedBlockInfo(hit.getBlockPos());
    }

    @Nullable
    private SelectedBlockInfo refreshSelectedBlockInfo(@Nonnull BlockPos worldPos) {
        if (activeBuild == null) {
            return null;
        }
        PreviewVoxelGrid grid = activeBuild.getGrid();
        PreviewBlockAccess access = activeBuild.getBlockAccess();
        IBlockState state = grid.getBlockState(worldPos.getX(), worldPos.getY(), worldPos.getZ());
        if (state.getBlock() == net.minecraft.init.Blocks.AIR) {
            clearSelection();
            return null;
        }

        BlockPos relativePos = new BlockPos(
            worldPos.getX(),
            worldPos.getY() - grid.getYOffset(),
            worldPos.getZ()
        );

        ItemStack mainStack = ItemStack.EMPTY;
        try {
            World dummyWorld = access.getOrCreateDummyWorld();
            mainStack = state.getBlock().getPickBlock(
                state,
                new RayTraceResult(new net.minecraft.util.math.Vec3d(worldPos.getX() + 0.5, worldPos.getY() + 0.5, worldPos.getZ() + 0.5),
                    net.minecraft.util.EnumFacing.UP, worldPos),
                dummyWorld,
                worldPos,
                Minecraft.getMinecraft().player
            );
        } catch (Throwable ignored) {
        }
        if (mainStack == null || mainStack.isEmpty()) {
            mainStack = PreviewMaterials.stack(state);
        }

        List<ItemStack> variants = Collections.emptyList();
        BlockMatcher info = grid.getBlockInformationAtWorldPos(worldPos);
        if (info != null) {
            try {
                final ItemStack mainFinal = mainStack;
                variants = PreviewMaterials.variants(info).stream().map(PreviewMaterials::stack)
                               .filter(s -> !s.isEmpty() && !ItemStack.areItemsEqual(mainFinal, s))
                               .collect(Collectors.toList());
            } catch (Throwable ignored) {
            }
        }

        String displayName = mainStack.isEmpty()
            ? state.getBlock().getLocalizedName()
            : mainStack.getDisplayName();

        this.selectedBlock = new SelectedBlockInfo(worldPos, relativePos, mainStack, displayName, variants);
        engine.markDirty();
        return this.selectedBlock;
    }

    public void clearSelection() {
        if (this.selectedBlock != null) {
            this.selectedBlock = null;
            engine.markDirty();
        }
    }

    // ---- View Mode & Layer Controls ----

    public PreviewViewMode getViewMode() {
        return viewMode;
    }

    public void setViewMode(@Nonnull PreviewViewMode mode) {
        if (this.viewMode == mode) {
            return;
        }
        this.viewMode = mode;
        if (activeBuild != null) {
            PreviewVoxelGrid grid = activeBuild.getGrid();
            int minY = grid.getPatternMin().getY();
            int maxY = grid.getPatternMax().getY();
            if (mode == PreviewViewMode.SINGLE_SLICE) {
                currentLayerPatternY = clamp(currentLayerPatternY, minY, maxY);
                engine.requestSingleSlice(getCurrentWorldY());
            } else if (mode == PreviewViewMode.BUILD_UP) {
                currentLayerPatternY = clamp(currentLayerPatternY, minY, maxY);
                engine.requestBuildUpCap(getCurrentWorldY());
            }
            refreshActiveHighlightsForCurrentLayer();
        }
        engine.markDirty();
    }

    public void cycleViewMode() {
        setViewMode(viewMode.next());
    }

    public int getCurrentLayerPatternY() {
        return currentLayerPatternY;
    }

    public int getCurrentWorldY() {
        if (activeBuild == null) {
            return Math.max(0, currentLayerPatternY);
        }
        return currentLayerPatternY + activeBuild.getGrid().getYOffset();
    }

    /**
     * Returns 1-indexed human-friendly layer number [1..totalLayers].
     */
    public int getCurrentLayerDisplayIndex() {
        int minY = getMinPatternY();
        return Math.max(1, currentLayerPatternY - minY + 1);
    }

    public int getTotalLayers() {
        return Math.max(1, getMaxPatternY() - getMinPatternY() + 1);
    }

    public int getMinPatternY() {
        if (activeBuild != null) {
            return activeBuild.getGrid().getPatternMin().getY();
        }
        return machine.compiled.get(net.minecraft.util.EnumFacing.NORTH).minY;
    }

    public int getMaxPatternY() {
        if (activeBuild != null) {
            return activeBuild.getGrid().getPatternMax().getY();
        }
        return machine.compiled.get(net.minecraft.util.EnumFacing.NORTH).maxY;
    }

    public void setCurrentLayerPatternY(int patternY, boolean fromDragging) {
        int clamped = clamp(patternY, getMinPatternY(), getMaxPatternY());
        boolean modeChanged = false;
        if (viewMode == PreviewViewMode.FULL_3D) {
            // Dragging the Y slider from FULL_3D automatically enters BUILD_UP for intuitive instant slicing!
            viewMode = PreviewViewMode.BUILD_UP;
            modeChanged = true;
        }
        this.layerSliderDragging = fromDragging;
        if (this.currentLayerPatternY == clamped && !modeChanged) {
            return;
        }
        this.currentLayerPatternY = clamped;

        if (viewMode == PreviewViewMode.SINGLE_SLICE) {
            engine.requestSingleSlice(getCurrentWorldY());
        } else if (viewMode == PreviewViewMode.BUILD_UP) {
            engine.requestBuildUpCap(getCurrentWorldY());
        }
        if (fromDragging) {
            if (highlightedMaterialKey != null || highlightedMaterialSourceInfos != null || !activeUpgradeIndices.isEmpty()) {
                highlightsDirtyAfterDrag = true;
                lastDragLayerChangeMs = System.currentTimeMillis();
            }
        } else {
            highlightsDirtyAfterDrag = false;
            refreshActiveHighlightsForCurrentLayer();
        }
        engine.markDirty();
    }

    public void setLayerSliderDragging(boolean dragging) {
        boolean wasDragging = this.layerSliderDragging;
        this.layerSliderDragging = dragging;
        if (wasDragging && !dragging) {
            if (viewMode == PreviewViewMode.BUILD_UP) {
                engine.requestBuildUpCap(getCurrentWorldY());
            }
            if (highlightsDirtyAfterDrag) {
                highlightsDirtyAfterDrag = false;
                refreshActiveHighlightsForCurrentLayer();
            }
            engine.markDirty();
        }
    }

    public void stepLayer(int delta) {
        setCurrentLayerPatternY(currentLayerPatternY + delta, false);
    }

    // ---- Toggles & Actions ----

    public boolean isHighlightController() {
        return highlightController;
    }

    public void setHighlightController(boolean highlightController) {
        if (this.highlightController != highlightController) {
            this.highlightController = highlightController;
            engine.markDirty();
        }
    }

    public boolean isStructureFormed() {
        return structureFormed;
    }

    public void setStructureFormed(boolean structureFormed) {
        if (this.structureFormed != structureFormed) {
            this.structureFormed = structureFormed;
            triggerAsyncRebuild(false);
        }
    }

    public boolean isCycleBlocks() {
        return cycleBlocks;
    }

    public void setCycleBlocks(boolean cycleBlocks) {
        this.cycleBlocks = cycleBlocks;
        if (cycleBlocks) {
            lastCycleMs = System.currentTimeMillis();
        }
    }

    public boolean hasDynamicPatterns() {
        return !machine.blueprint.patterns.isEmpty();
    }

    public int getDynamicPatternSize() {
        return dynamicPatternSize;
    }

    public int getDynamicPatternMinSize() {
        int min = 0;
        for (DynamicPatternSpec dp : machine.blueprint.patterns) {
            min = Math.max(min, dp.minRepeats);
        }
        return min;
    }

    public int getDynamicPatternMaxSize() {
        int max = 0;
        for (DynamicPatternSpec dp : machine.blueprint.patterns) {
            max = Math.max(max, dp.maxRepeats);
        }
        return max;
    }

    public void adjustDynamicPatternSize(int delta) {
        if (!hasDynamicPatterns()) {
            return;
        }
        int next = clamp(dynamicPatternSize + delta, getDynamicPatternMinSize(), getDynamicPatternMaxSize());
        if (next != dynamicPatternSize) {
            dynamicPatternSize = next;
            triggerAsyncRebuild(true);
        }
    }

    public void resetCamera() {
        camera.resetView();
        engine.markDirty();
    }

    public void projectToWorld() {
        com.shiver.mmceu.client.preview.world.WorldPreviewManager.INSTANCE.startPreview(machine, dynamicPatternSize, tickSnap);
        Minecraft.getMinecraft().displayGuiScreen(null);
    }

    // ---- Material & Upgrade Highlighting ----

    @Nullable
    public PreviewMaterials.ItemStackKey getHighlightedMaterialKey() {
        return highlightedMaterialKey;
    }

    public void toggleMaterialHighlight(@Nonnull PreviewMaterials.MaterialEntry entry) {
        if (isMaterialEntryHighlighted(entry)) {
            highlightedMaterialKey = null;
            highlightedMaterialSourceInfos = null;
        } else {
            highlightedMaterialKey = entry.getKey();
            highlightedMaterialSourceInfos = entry.getSourceInfos().isEmpty()
                ? null : new HashSet<>(entry.getSourceInfos());
        }
        rebuildMaterialHighlight();
    }

    public boolean isMaterialEntryHighlighted(@Nonnull PreviewMaterials.MaterialEntry entry) {
        if (highlightedMaterialKey != null && entry.getKey().equals(highlightedMaterialKey)) {
            return true;
        }
        if (highlightedMaterialSourceInfos != null && !entry.getSourceInfos().isEmpty()) {
            for (BlockMatcher info : entry.getSourceInfos()) {
                if (highlightedMaterialSourceInfos.contains(info)) {
                    return true;
                }
            }
        }
        return false;
    }

    public void clearMaterialHighlight() {
        if (highlightedMaterialKey != null || highlightedMaterialSourceInfos != null) {
            highlightedMaterialKey = null;
            highlightedMaterialSourceInfos = null;
            rebuildMaterialHighlight();
        }
    }

    private void refreshMaterialsForCurrentTick() {
        if (activeBuild == null) {
            return;
        }
        this.currentMaterials = PreviewMaterials.aggregatePreviewMaterials(
            activeBuild.getMaterialCounts(),
            tickSnap,
            null,
            activeBuild.getGrid().getControllerWorldPos(),
            activeBuild.getControllerInfo()
        );
    }

    private void syncHighlightedKeyAfterCycle() {
        if (highlightedMaterialSourceInfos == null || highlightedMaterialSourceInfos.isEmpty()) {
            return;
        }
        for (PreviewMaterials.MaterialEntry entry : currentMaterials) {
            for (BlockMatcher info : entry.getSourceInfos()) {
                if (highlightedMaterialSourceInfos.contains(info)) {
                    highlightedMaterialKey = entry.getKey();
                    return;
                }
            }
        }
    }

    public boolean isUpgradeHighlighted(int upgradeIndex) {
        return activeUpgradeIndices.contains(upgradeIndex);
    }

    public void toggleUpgradeHighlight(int upgradeIndex) {
        if (!activeUpgradeIndices.remove(upgradeIndex)) {
            activeUpgradeIndices.add(upgradeIndex);
        }
        rebuildUpgradeHighlight();
    }

    private void refreshActiveHighlightsForCurrentLayer() {
        if (highlightedMaterialKey != null || highlightedMaterialSourceInfos != null) {
            rebuildMaterialHighlight();
        }
        if (!activeUpgradeIndices.isEmpty()) {
            rebuildUpgradeHighlight();
        }
    }

    private void rebuildMaterialHighlight() {
        if (activeBuild == null) {
            return;
        }
        PreviewVoxelGrid grid = activeBuild.getGrid();
        Set<IBlockState> targetStates = null;
        if (highlightedMaterialSourceInfos != null && !highlightedMaterialSourceInfos.isEmpty()) {
            targetStates = new HashSet<>();
            for (BlockMatcher info : highlightedMaterialSourceInfos) {
                try {
                    IBlockState s = PreviewMaterials.sample(info, tickSnap);
                    if (s != null) {
                        targetStates.add(s);
                    }
                } catch (Throwable ignored) {
                }
            }
        } else if (highlightedMaterialKey != null) {
            for (PreviewMaterials.MaterialEntry entry : currentMaterials) {
                if (entry.getKey().equals(highlightedMaterialKey)) {
                    targetStates = entry.getCurrentStates();
                    break;
                }
            }
        }
        engine.rebuildMaterialHighlight(highlightedMaterialKey, targetStates, getMinVisibleWorldY(grid), getMaxVisibleWorldY(grid));
    }

    private void rebuildUpgradeHighlight() {
        if (activeBuild == null) {
            return;
        }
        PreviewVoxelGrid grid = activeBuild.getGrid();
        List<PreviewUpgrade> upgrades = activeBuild.getUpgrades();
        int minY = viewMode == PreviewViewMode.SINGLE_SLICE ? getCurrentWorldY() : Integer.MIN_VALUE;
        int maxY = (viewMode == PreviewViewMode.SINGLE_SLICE || viewMode == PreviewViewMode.BUILD_UP)
            ? getCurrentWorldY() : Integer.MAX_VALUE;
        if (activeUpgradeIndices.isEmpty() || upgrades.isEmpty()) {
            engine.rebuildUpgradeHighlight(Collections.emptyList(), minY, maxY);
            return;
        }
        Set<BlockPos> worldPositions = new HashSet<>();
        int yOff = grid.getYOffset();
        for (int idx : activeUpgradeIndices) {
            if (idx >= 0 && idx < upgrades.size()) {
                for (BlockPos pPos : Collections.singleton(upgrades.get(idx).position)) {
                    if (pPos != null) {
                        worldPositions.add(new BlockPos(pPos.getX(), pPos.getY() + yOff, pPos.getZ()));
                    }
                }
            }
        }
        engine.rebuildUpgradeHighlight(worldPositions, minY, maxY);
    }

    private int getMinVisibleWorldY(PreviewVoxelGrid grid) {
        return viewMode == PreviewViewMode.SINGLE_SLICE ? getCurrentWorldY() : grid.getWorldMin().getY();
    }

    private int getMaxVisibleWorldY(PreviewVoxelGrid grid) {
        if (viewMode == PreviewViewMode.SINGLE_SLICE || viewMode == PreviewViewMode.BUILD_UP) {
            return getCurrentWorldY();
        }
        return grid.getWorldMax().getY();
    }

    // ---- Info & Getters ----

    @Nonnull
    public MachineDefinition getMachine() {
        return machine;
    }

    @Nonnull
    public PreviewCamera getCamera() {
        return camera;
    }

    @Nonnull
    public PreviewRenderEngine getEngine() {
        return engine;
    }

    @Nonnull
    public ItemStack getControllerIconStack() {
        return controllerIconStack;
    }

    @Nonnull
    public BlockPos getStructureSize() {
        if (activeBuild != null) {
            return activeBuild.getGrid().getSize();
        }
        com.shiver.mmceu.structure.CompiledStructure c = machine.compiled.get(net.minecraft.util.EnumFacing.NORTH);
        BlockPos s = new BlockPos(c.maxX-c.minX+1, c.maxY-c.minY+1, c.maxZ-c.minZ+1);
        return (s.getX() <= 0 || s.getY() <= 0 || s.getZ() <= 0) ? new BlockPos(1, 1, 1) : s;
    }

    @Nonnull
    public String getDimensionBadgeText() {
        BlockPos s = getStructureSize();
        return s.getX() + "x" + s.getY() + "x" + s.getZ();
    }

    @Nonnull
    public List<PreviewMaterials.MaterialEntry> getMaterials() {
        return currentMaterials;
    }

    @Nonnull
    public List<PreviewUpgrade> getUpgrades() {
        return activeBuild == null ? Collections.emptyList() : activeBuild.getUpgrades();
    }

    public boolean hasUpgrades() {
        return !getUpgrades().isEmpty();
    }

    @Nullable
    public SelectedBlockInfo getSelectedBlock() {
        return selectedBlock;
    }

    public boolean isBuildingSnapshot() {
        return pendingBuild != null && !pendingBuild.isDone();
    }

    public boolean isBusyCompiling() {
        return isBuildingSnapshot() || engine.isCompiling();
    }

    public float getOverallProgress() {
        if (isBuildingSnapshot()) {
            return 0.15f;
        }
        return engine.getCompileProgress();
    }

    public long getEstimatedGpuBytes() {
        return engine.getSceneGpuBytes();
    }

    public long getTickSnap() {
        return tickSnap;
    }

    @Nonnull
    public List<String> getMachineExtraInfoTooltip() {
        BlockPos size = getStructureSize();
        List<String> tips = new ArrayList<>();
        tips.add(I18n.format("gui.preview.button.machine_info"));
        tips.add(I18n.format("gui.preview.button.machine_info.xyz.0"));
        tips.add(I18n.format("gui.preview.button.machine_info.xyz.1", size.getX(), size.getY(), size.getZ()));
        tips.add(I18n.format("gui.preview.button.machine_info.controller_y_pos", Math.abs(getMinPatternY())));
        if (activeBuild != null) {
            tips.add(I18n.format("gui.preview.info.total_blocks", activeBuild.getGrid().getTotalNonEmptyBlocks()));
        }
        tips.add(I18n.format("gui.preview.button.machine_info.max_parallelism", machine.behavior.defaultParallelLimit));
        tips.add(I18n.format("gui.preview.button.machine_info.max_threads", machine.meta.maxExecutionSlots));
        if (hasDynamicPatterns()) {
            tips.add(I18n.format("gui.preview.button.machine_info.dynamic_pattern"));
        }
        if (machine.meta.requiresBlueprint) {
            tips.add(I18n.format("gui.preview.button.machine_info.requires_blueprint"));
        }
        return tips;
    }

    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        buildGeneration.incrementAndGet();
        pendingBuild = null;
        engine.dispose();
        activeBuild = null;
    }

    public boolean isDisposed() {
        return disposed;
    }

    private static ItemStack resolveControllerIcon(MachineDefinition machine) {
        net.minecraft.block.Block block = net.minecraft.block.Block.REGISTRY.getObject(machine.meta.id);
        return new ItemStack(block instanceof BlockController ? block : com.shiver.mmceu.core.block.ModContent.CONTROLLER);
    }
    private static int clamp(int val, int min, int max) {
        return val < min ? min : Math.min(val, max);
    }
}
