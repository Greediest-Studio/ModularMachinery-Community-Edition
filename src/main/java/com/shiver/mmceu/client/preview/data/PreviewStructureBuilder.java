package com.shiver.mmceu.client.preview.data;

import com.shiver.mmceu.structure.MachineDefinition;

import com.shiver.mmceu.structure.HorizontalRotation;

import com.shiver.mmceu.api.structure.FunctionalSlotKind;

import com.shiver.mmceu.api.structure.BlockMatcher;

import com.shiver.mmceu.machine.TileController;

import com.shiver.mmceu.machine.BlockController;

import com.shiver.mmceu.core.block.ModContent;

import com.shiver.mmceu.MMCEUMod;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Asynchronous snapshot builder for multiblock preview scenes.
 * <p>
 * Expands base pattern, controller, upgrade modifiers, and dynamic patterns directly into a
 * compact {@link PreviewVoxelGrid} without cloning the base {@link BlockArray}, while aggregating
 * materials in O(U) on a shared daemon worker pool.
 */
public final class PreviewStructureBuilder {

    private static final int WORKER_THREADS = Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors() - 2));
    private static final AtomicInteger THREAD_COUNTER = new AtomicInteger(1);

    private static final ExecutorService WORKER_POOL = Executors.newFixedThreadPool(WORKER_THREADS, r -> {
        Thread t = new Thread(r, "MMCE-PreviewWorker-" + THREAD_COUNTER.getAndIncrement());
        t.setDaemon(true);
        t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
        return t;
    });

    private PreviewStructureBuilder() {
    }

    public static ExecutorService getWorkerPool() {
        return WORKER_POOL;
    }

    public static int getWorkerThreadCount() {
        return WORKER_THREADS;
    }

    public static final class BuildRequest {
        private final MachineDefinition machine;
        private final int            dynamicPatternSize;
        private final boolean        structureFormed;
        private final long           tickSnap;
        private final int            generation;
        private final EnumFacing     rotation;

        public BuildRequest(@Nonnull MachineDefinition machine,
                            int dynamicPatternSize,
                            boolean structureFormed,
                            long tickSnap,
                            int generation) {
            this(machine, dynamicPatternSize, structureFormed, tickSnap, generation, EnumFacing.NORTH);
        }

        public BuildRequest(@Nonnull MachineDefinition machine,
                            int dynamicPatternSize,
                            boolean structureFormed,
                            long tickSnap,
                            int generation,
                            @Nullable EnumFacing rotation) {
            this.machine = machine;
            this.dynamicPatternSize = dynamicPatternSize;
            this.structureFormed = structureFormed;
            this.tickSnap = tickSnap;
            this.generation = generation;
            this.rotation = (rotation != null && rotation.getAxis().isHorizontal()) ? rotation : EnumFacing.NORTH;
        }

        @Nonnull
        public MachineDefinition getMachine() {
            return machine;
        }

        public int getDynamicPatternSize() {
            return dynamicPatternSize;
        }

        public boolean isStructureFormed() {
            return structureFormed;
        }

        public long getTickSnap() {
            return tickSnap;
        }

        public int getGeneration() {
            return generation;
        }

        @Nonnull
        public EnumFacing getRotation() {
            return rotation;
        }
    }

    /**
     * Deferred TileEntity initialization entry for rare modded blocks whose {@code createTileEntity}
     * or {@code readFromNBT} requires running on the Minecraft client main thread.
     */
    public static final class PendingTileInit {
        private final int            wx, wy, wz;
        private final IBlockState    state;
        @Nullable
        private final NBTTagCompound previewTag;
        private final boolean        controller;

        public PendingTileInit(int wx, int wy, int wz,
                               @Nonnull IBlockState state,
                               @Nullable NBTTagCompound previewTag,
                               boolean controller) {
            this.wx = wx;
            this.wy = wy;
            this.wz = wz;
            this.state = state;
            this.previewTag = previewTag;
            this.controller = controller;
        }

        public int getWx() { return wx; }
        public int getWy() { return wy; }
        public int getWz() { return wz; }
        @Nonnull public IBlockState getState() { return state; }
        @Nullable public NBTTagCompound getPreviewTag() { return previewTag; }
        public boolean isController() { return controller; }
    }

    public static final class BuildResult {
        private final PreviewVoxelGrid                                      grid;
        private final PreviewBlockAccess                                    blockAccess;
        private final List<PreviewMaterials.MaterialEntry>                materials;
        private final Reference2IntOpenHashMap<BlockMatcher> materialCounts;
        @Nullable
        private final BlockMatcher                           controllerInfo;
        private final List<PreviewUpgrade>                               upgrades;
        private final List<PendingTileInit>                                 pendingMainThreadTiles;
        private final int                                                   resolvedDynamicPatternSize;
        private final int                                                   generation;
        private final long                                                  buildTimeNanos;
        private final boolean                                               hideControllerBlock;

        public BuildResult(@Nonnull PreviewVoxelGrid grid,
                           @Nonnull PreviewBlockAccess blockAccess,
                           @Nonnull List<PreviewMaterials.MaterialEntry> materials,
                           @Nonnull Reference2IntOpenHashMap<BlockMatcher> materialCounts,
                           @Nullable BlockMatcher controllerInfo,
                           @Nonnull List<PreviewUpgrade> upgrades,
                           @Nonnull List<PendingTileInit> pendingMainThreadTiles,
                           int resolvedDynamicPatternSize,
                           int generation,
                           long buildTimeNanos,
                           boolean hideControllerBlock) {
            this.grid = grid;
            this.blockAccess = blockAccess;
            this.materials = materials;
            this.materialCounts = materialCounts;
            this.controllerInfo = controllerInfo;
            this.upgrades = upgrades;
            this.pendingMainThreadTiles = pendingMainThreadTiles;
            this.resolvedDynamicPatternSize = resolvedDynamicPatternSize;
            this.generation = generation;
            this.buildTimeNanos = buildTimeNanos;
            this.hideControllerBlock = hideControllerBlock;
        }

        @Nonnull
        public PreviewVoxelGrid getGrid() {
            return grid;
        }

        @Nonnull
        public PreviewBlockAccess getBlockAccess() {
            return blockAccess;
        }

        @Nonnull
        public List<PreviewMaterials.MaterialEntry> getMaterials() {
            return materials;
        }

        @Nonnull
        public Reference2IntOpenHashMap<BlockMatcher> getMaterialCounts() {
            return materialCounts;
        }

        @Nullable
        public BlockMatcher getControllerInfo() {
            return controllerInfo;
        }

        @Nonnull
        public List<PreviewUpgrade> getUpgrades() {
            return upgrades;
        }

        @Nonnull
        public List<PendingTileInit> getPendingMainThreadTiles() {
            return pendingMainThreadTiles;
        }

        public int getResolvedDynamicPatternSize() {
            return resolvedDynamicPatternSize;
        }

        public int getGeneration() {
            return generation;
        }

        public long getBuildTimeNanos() {
            return buildTimeNanos;
        }

        public boolean isHideControllerBlock() {
            return hideControllerBlock;
        }
    }

    @Nonnull
    public static CompletableFuture<BuildResult> submitBuild(@Nonnull BuildRequest request,
                                                             @Nonnull AtomicInteger activeGeneration) {
        return CompletableFuture.supplyAsync(() -> build(request, activeGeneration), WORKER_POOL);
    }

    @Nullable
    public static BuildResult build(@Nonnull BuildRequest request, @Nonnull AtomicInteger activeGeneration) {
        long startNanos = System.nanoTime();
        if (isCancelled(request.generation, activeGeneration)) {
            return null;
        }

        MachineDefinition machine = request.machine;
        boolean structureFormed = request.structureFormed;
        boolean hideComponents = machine.visual.hideStructure && structureFormed && machine.visual.modelId != null;
        long tickSnap = request.tickSnap;
        EnumFacing rotation = request.rotation;
        PreviewPattern pattern = new PreviewPattern(machine.compiled.get(rotation), request.dynamicPatternSize);
        int resolvedDynSize = pattern.size;
        BlockMatcher controllerInfo = buildControllerInfo(machine, rotation);
        BlockPos[] bounds = pattern.bounds();
        int yOffset = -bounds[0].getY();
        PreviewVoxelGrid grid = new PreviewVoxelGrid(bounds[0], bounds[1], yOffset,
                controllerInfo, null, null, null, null, rotation);
        grid.attachPattern(pattern);
        PreviewBlockAccess access = new PreviewBlockAccess(grid);
        Reference2IntOpenHashMap<BlockMatcher> materialCounts = new Reference2IntOpenHashMap<>();
        materialCounts.defaultReturnValue(0);

        // Lazy world adapter only allocated if a block actually has a TileEntity
        World[] lazyWorldHolder = new World[1];
        @SuppressWarnings("unchecked")
        List<PendingTileInit>[] pendingTilesHolder = new List[1];
        boolean[] teFailedFlag = new boolean[1];

        IBlockState[] samples = new IBlockState[pattern.structure.paletteSize()];
        boolean[] cycling = new boolean[samples.length];
        for (int i = 0; i < samples.length; i++) {
            BlockMatcher matcher = pattern.structure.matcher(i);
            samples[i] = PreviewMaterials.sample(matcher, tickSnap);
            cycling[i] = PreviewMaterials.variants(matcher).size() > 1;
        }
        if (!pattern.visit((x, y, z, id) -> {
            if (x == 0 && y == 0 && z == 0) return;
            BlockMatcher info = pattern.structure.matcher(id);
            if (!hideComponents) placeIntoGrid(grid, access, lazyWorldHolder, pendingTilesHolder, teFailedFlag,
                    x, y + yOffset, z, info, samples[id], cycling[id], structureFormed, machine, false, false);
            materialCounts.addTo(info, 1);
        }, () -> isCancelled(request.generation, activeGeneration))) return null;

        // Place controller at (0, yOffset, 0)
        placeIntoGrid(grid, access, lazyWorldHolder, pendingTilesHolder, teFailedFlag,
            0, yOffset, 0,
                controllerInfo, controllerInfo.representativeState(), false, structureFormed, machine, true, hideComponents);
        materialCounts.addTo(controllerInfo, 1);

        if (isCancelled(request.generation, activeGeneration)) {
            return null;
        }

        grid.finalizeGrid();

        // Aggregate materials in O(U)
        List<PreviewMaterials.MaterialEntry> materials = PreviewMaterials.aggregatePreviewMaterials(
            materialCounts, tickSnap, lazyWorldHolder[0], grid.getControllerWorldPos(), controllerInfo
        );

        // Collect upgrade ingredients
        List<PreviewUpgrade> upgrades = new ArrayList<>();
        for (com.shiver.mmceu.api.structure.FunctionalSlot slot : machine.blueprint.core.slots) {
            if (slot.kind != com.shiver.mmceu.api.structure.FunctionalSlotKind.MODIFIER) continue;
            BlockPos pos = com.shiver.mmceu.structure.HorizontalRotation.of(rotation).toWorld(BlockPos.ORIGIN, slot.rx, slot.ry, slot.rz);
            BlockMatcher matcher = pattern.at(pos.getX(), pos.getY(), pos.getZ());
            if (matcher != null) upgrades.add(new PreviewUpgrade(pos, matcher));
        }

        long elapsed = System.nanoTime() - startNanos;
        return new BuildResult(
            grid,
            access,
            materials,
            materialCounts,
            controllerInfo,
            upgrades,
            pendingTilesHolder[0] == null ? Collections.emptyList() : pendingTilesHolder[0],
            resolvedDynSize,
            request.generation,
            elapsed,
            hideComponents
        );
    }

    /**
     * Pure grid builder from a raw block map (used by unit tests and benchmarks without full MachineDefinition).
     */
    @Nonnull
    public static PreviewVoxelGrid buildFromBlockMap(@Nonnull Map<BlockPos, BlockMatcher> pattern,
                                                     @Nonnull BlockPos min,
                                                     @Nonnull BlockPos max,
                                                     long tickSnap) {
        int yOffset = min.getY() < 0 ? -min.getY() : 0;
        PreviewVoxelGrid grid = new PreviewVoxelGrid(min, max, yOffset, null, null, pattern);
        for (Map.Entry<BlockPos, BlockMatcher> entry : pattern.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockMatcher info = entry.getValue();
            if (info == null) {
                continue;
            }
            IBlockState state = PreviewMaterials.sample(info, tickSnap);
            if (state == null || state.getBlock() == Blocks.AIR) {
                continue;
            }
            int wx = pos.getX();
            int wy = pos.getY() + yOffset;
            int wz = pos.getZ();
            grid.setBlockWorld(wx, wy, wz, state);
            if (PreviewMaterials.variants(info).size() > 1) {
                grid.markDynamicWorld(wx, wy, wz, info);
            }
            if (infoRequiresNbtOrAdvancedCheck(info)) {
                grid.markRequiresNbtOrAdvancedCheckWorld(wx, wy, wz);
            }
        }
        grid.finalizeGrid();
        return grid;
    }

    private static void placeIntoGrid(PreviewVoxelGrid grid,
                                      PreviewBlockAccess access,
                                      World[] lazyWorldHolder,
                                      List<PendingTileInit>[] pendingTilesHolder,
                                      boolean[] teFailedFlag,
                                      int wx, int wy, int wz,
                                      BlockMatcher info,
                                      IBlockState state, boolean cycling,
                                      boolean structureFormed,
                                      MachineDefinition machine,
                                      boolean isController,
                                      boolean hideBlockMesh) {
        Block block = state.getBlock();

        if (!hideBlockMesh && block != Blocks.AIR) {
            grid.setBlockWorld(wx, wy, wz, state);
        }

        if (!hideBlockMesh && cycling) {
            grid.markDynamicWorld(wx, wy, wz, info);
        }

        if (isController || infoRequiresNbtOrAdvancedCheck(info)) {
            grid.markRequiresNbtOrAdvancedCheckWorld(wx, wy, wz);
        }

        // Only allocate TileEntity when block actually declares one
        boolean needsTile = false;
        try {
            needsTile = isController || (block != Blocks.AIR && block.hasTileEntity(state));
        } catch (Throwable ignored) {
        }

        if (needsTile) {
            NBTTagCompound previewNbt = info.previewNbt();
            teFailedFlag[0] = false;
            TileEntity te = createTileEntitySafe(access, lazyWorldHolder, wx, wy, wz, block, state,
                previewNbt, structureFormed, machine, isController, teFailedFlag);
            if (teFailedFlag[0]) {
                if (pendingTilesHolder[0] == null) {
                    pendingTilesHolder[0] = new ArrayList<>(4);
                }
                pendingTilesHolder[0].add(new PendingTileInit(wx, wy, wz, state, previewNbt, isController));
            }
            if (te != null || previewNbt != null || teFailedFlag[0]) {
                grid.putTileRecordWorld(wx, wy, wz, new PreviewSubChunk.TileRecord(te, previewNbt, isController));
            }
        }
    }

    /**
     * Safely initializes a preview {@link TileEntity} on the Minecraft main client thread
     * (used for main-thread TE recovery and cycling TE updates).
     */
    @Nullable
    public static TileEntity createTileEntityOnMainThread(@Nonnull PreviewBlockAccess access,
                                                          int wx, int wy, int wz,
                                                          @Nonnull IBlockState state,
                                                          @Nullable NBTTagCompound previewTag,
                                                          boolean structureFormed,
                                                          @Nullable MachineDefinition machine,
                                                          boolean isController) {
        World[] holder = {access.getOrCreateDummyWorld()};
        return createTileEntitySafe(access, holder, wx, wy, wz, state.getBlock(), state,
            previewTag, structureFormed, machine, isController, null);
    }

    @Nullable
    private static TileEntity createTileEntitySafe(PreviewBlockAccess access,
                                                   World[] lazyWorldHolder,
                                                   int wx, int wy, int wz,
                                                   Block block,
                                                   IBlockState state,
                                                   @Nullable NBTTagCompound previewTag,
                                                   boolean structureFormed,
                                                   @Nullable MachineDefinition machine,
                                                   boolean isController,
                                                   @Nullable boolean[] failedOut) {
        try {
            // The controller has no world-dependent constructor. The preview also works without a live client world.
            if (isController && machine != null && block instanceof BlockController) {
                com.shiver.mmceu.core.registry.ResourceTypeRegistry types = com.shiver.mmceu.core.registry.ResourceTypeRegistry.GLOBAL;
                TileController preview = new TileController(machine, state.getValue(BlockController.FACING), types,
                        new com.shiver.mmceu.recipe.CompiledRecipeDriver(new com.shiver.mmceu.recipe.CompiledRecipeBook(
                                types, machine.meta.id, Collections.emptyList())));
                preview.setPos(new BlockPos(wx, wy, wz));
                return preview;
            }
            World world = lazyWorldHolder[0];
            if (world == null) {
                world = access.getOrCreateDummyWorld();
                lazyWorldHolder[0] = world;
            }
            TileEntity te = block.createTileEntity(world, state);
            if (te == null) {
                return null;
            }
            te.setWorld(world);
            te.setPos(new BlockPos(wx, wy, wz));
            if (previewTag != null) {
                try {
                    te.readFromNBT(previewTag.copy());
                    te.setPos(new BlockPos(wx, wy, wz));
                } catch (Throwable e) {
                    if (failedOut != null) {
                        failedOut[0] = true;
                    }
                    MMCEUMod.LOG.debug("Failed to apply preview NBT to TileEntity at ({},{},{}): {}", wx, wy, wz, e.getMessage());
                }
            }
            if (structureFormed && machine != null) {
                if (te instanceof com.shiver.mmceu.hatch.TileHatch hatch) hatch.setColor(machine.visual.displayColor);
                if (te instanceof TileController controller) controller.setColor(machine.visual.displayColor);
            }
            return te;
        } catch (Throwable e) {
            if (failedOut != null) {
                failedOut[0] = true;
            }
            MMCEUMod.LOG.debug("Deferring preview TileEntity creation for {} at ({},{},{}): {}",
                block.getRegistryName(), wx, wy, wz, e.getMessage());
            return null;
        }
    }

    public static BlockMatcher buildControllerInfo(MachineDefinition machine, EnumFacing facing) {
        Block block = Block.REGISTRY.getObject(machine.meta.id);
        if (!(block instanceof BlockController)) block = com.shiver.mmceu.core.block.ModContent.CONTROLLER;
        return BlockMatcher.of(block.getDefaultState().withProperty(BlockController.FACING, facing));
    }

    private static boolean infoRequiresNbtOrAdvancedCheck(BlockMatcher info) {
        return info.requiresTileNbt() || info.hasPredicate();
    }
    private static boolean isCancelled(int generation, AtomicInteger activeGeneration) {
        return activeGeneration.get() != generation || Thread.currentThread().isInterrupted();
    }
}
