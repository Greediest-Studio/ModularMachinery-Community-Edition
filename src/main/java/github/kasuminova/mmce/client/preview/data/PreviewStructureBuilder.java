package github.kasuminova.mmce.client.preview.data;

import github.kasuminova.mmce.client.util.UpgradeIngredient;
import github.kasuminova.mmce.common.util.BlockPos2ValueMap;
import github.kasuminova.mmce.common.util.DynamicPattern;
import github.kasuminova.mmce.common.util.MaterialAggregator;
import hellfirepvp.modularmachinery.ModularMachinery;
import hellfirepvp.modularmachinery.common.block.BlockController;
import hellfirepvp.modularmachinery.common.block.BlockFactoryController;
import hellfirepvp.modularmachinery.common.lib.BlocksMM;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.tiles.base.ColorableMachineTile;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import hellfirepvp.modularmachinery.common.util.BlockArray;
import hellfirepvp.modularmachinery.common.util.BlockArrayCache;
import hellfirepvp.modularmachinery.common.util.IBlockStateDescriptor;
import hellfirepvp.modularmachinery.common.util.MiscUtils;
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
        private final DynamicMachine machine;
        private final int            dynamicPatternSize;
        private final boolean        structureFormed;
        private final long           tickSnap;
        private final int            generation;
        private final EnumFacing     rotation;

        public BuildRequest(@Nonnull DynamicMachine machine,
                            int dynamicPatternSize,
                            boolean structureFormed,
                            long tickSnap,
                            int generation) {
            this(machine, dynamicPatternSize, structureFormed, tickSnap, generation, EnumFacing.NORTH);
        }

        public BuildRequest(@Nonnull DynamicMachine machine,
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
        public DynamicMachine getMachine() {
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
        private final List<MaterialAggregator.MaterialEntry>                materials;
        private final Reference2IntOpenHashMap<BlockArray.BlockInformation> materialCounts;
        @Nullable
        private final BlockArray.BlockInformation                           controllerInfo;
        private final List<UpgradeIngredient>                               upgrades;
        private final List<PendingTileInit>                                 pendingMainThreadTiles;
        private final int                                                   resolvedDynamicPatternSize;
        private final int                                                   generation;
        private final long                                                  buildTimeNanos;
        private final boolean                                               hideControllerBlock;

        public BuildResult(@Nonnull PreviewVoxelGrid grid,
                           @Nonnull PreviewBlockAccess blockAccess,
                           @Nonnull List<MaterialAggregator.MaterialEntry> materials,
                           @Nonnull Reference2IntOpenHashMap<BlockArray.BlockInformation> materialCounts,
                           @Nullable BlockArray.BlockInformation controllerInfo,
                           @Nonnull List<UpgradeIngredient> upgrades,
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
        public List<MaterialAggregator.MaterialEntry> getMaterials() {
            return materials;
        }

        @Nonnull
        public Reference2IntOpenHashMap<BlockArray.BlockInformation> getMaterialCounts() {
            return materialCounts;
        }

        @Nullable
        public BlockArray.BlockInformation getControllerInfo() {
            return controllerInfo;
        }

        @Nonnull
        public List<UpgradeIngredient> getUpgrades() {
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

        DynamicMachine machine = request.machine;
        boolean structureFormed = request.structureFormed;
        boolean hideComponents = machine.isHideComponentsWhenFormed() && structureFormed;
        long tickSnap = request.tickSnap;
        EnumFacing rotation = request.rotation;

        // Resolve dynamic pattern size clamp
        int resolvedDynSize = request.dynamicPatternSize;
        Map<String, DynamicPattern> dynamicPatterns = machine.getDynamicPatterns();
        if (!dynamicPatterns.isEmpty()) {
            for (DynamicPattern dp : dynamicPatterns.values()) {
                resolvedDynSize = Math.max(resolvedDynSize, dp.getMinSize());
            }
        }

        BlockArray.BlockInformation controllerInfo = buildControllerInfo(machine, rotation);
        BlockArray baseArray = hideComponents ? null : resolveRotatedBasePattern(machine, rotation);
        Map<BlockPos, BlockArray.BlockInformation> baseMap = (baseArray == null)
            ? Collections.emptyMap()
            : baseArray.getPattern();

        // Build small override map ONLY for modifiers and dynamic patterns (never copying baseMap!)
        Map<BlockPos, BlockArray.BlockInformation> overrides = null;
        Map<BlockPos, BlockArray.BlockInformation> dynamicPatternInfos = null;
        DynamicMachine.ModifierReplacementMap rotatedModifiers = null;
        if (!hideComponents) {
            DynamicMachine.ModifierReplacementMap modifiers = rotateModifiers(machine.getModifiersAsMatchingReplacements(), rotation);
            if (!modifiers.isEmpty()) {
                rotatedModifiers = modifiers;
                overrides = new BlockPos2ValueMap<>();
                for (Map.Entry<BlockPos, List<BlockArray.BlockInformation>> entry : modifiers.entrySet()) {
                    BlockPos pos = entry.getKey();
                    BlockArray.BlockInformation base = baseMap.get(pos);
                    BlockArray.BlockInformation merged = base != null ? base.copy() : null;
                    for (BlockArray.BlockInformation modInfo : entry.getValue()) {
                        if (merged == null) {
                            merged = modInfo.copy();
                        } else {
                            merged.addMatchingStates(modInfo.getMatchingStates());
                        }
                    }
                    if (merged != null) {
                        overrides.put(pos, merged);
                    }
                }
            }

            if (!dynamicPatterns.isEmpty()) {
                BlockArray dynamicScratch = new BlockArray();
                for (DynamicPattern dp : dynamicPatterns.values()) {
                    if (dp.getFaces().isEmpty()) {
                        continue;
                    }
                    int clamped = Math.min(Math.max(dp.getMinSize(), resolvedDynSize), dp.getMaxSize());
                    dp.addPatternToBlockArray(dynamicScratch, clamped, dp.getFaces().iterator().next(), rotation);
                }
                if (!dynamicScratch.isEmpty()) {
                    dynamicPatternInfos = dynamicScratch.getPattern();
                    if (overrides == null) {
                        overrides = new BlockPos2ValueMap<>();
                    }
                    overrides.putAll(dynamicPatternInfos);
                }
            }
        }

        if (isCancelled(request.generation, activeGeneration)) {
            return null;
        }

        // Compute pattern bounds
        int minX = 0, minY = 0, minZ = 0;
        int maxX = 0, maxY = 0, maxZ = 0;
        if (baseArray != null && !baseArray.isEmpty()) {
            BlockPos pMin = baseArray.getMin();
            BlockPos pMax = baseArray.getMax();
            minX = Math.min(minX, pMin.getX());
            minY = Math.min(minY, pMin.getY());
            minZ = Math.min(minZ, pMin.getZ());
            maxX = Math.max(maxX, pMax.getX());
            maxY = Math.max(maxY, pMax.getY());
            maxZ = Math.max(maxZ, pMax.getZ());
        }
        if (overrides != null) {
            for (BlockPos pos : overrides.keySet()) {
                if (pos.getX() < minX) minX = pos.getX();
                if (pos.getY() < minY) minY = pos.getY();
                if (pos.getZ() < minZ) minZ = pos.getZ();
                if (pos.getX() > maxX) maxX = pos.getX();
                if (pos.getY() > maxY) maxY = pos.getY();
                if (pos.getZ() > maxZ) maxZ = pos.getZ();
            }
        }

        BlockPos patternMin = new BlockPos(minX, minY, minZ);
        BlockPos patternMax = new BlockPos(maxX, maxY, maxZ);
        int yOffset = minY < 0 ? -minY : 0;

        PreviewVoxelGrid grid = new PreviewVoxelGrid(
            patternMin, patternMax, yOffset,
            controllerInfo, overrides, baseMap,
            dynamicPatternInfos, rotatedModifiers, rotation
        );
        PreviewBlockAccess access = new PreviewBlockAccess(grid);
        Reference2IntOpenHashMap<BlockArray.BlockInformation> materialCounts = new Reference2IntOpenHashMap<>();
        materialCounts.defaultReturnValue(0);

        // Lazy world adapter only allocated if a block actually has a TileEntity
        World[] lazyWorldHolder = new World[1];
        @SuppressWarnings("unchecked")
        List<PendingTileInit>[] pendingTilesHolder = new List[1];
        boolean[] teFailedFlag = new boolean[1];

        // Fill base pattern entries (skipping origin and positions overridden by modifiers/dynamic patterns)
        int processed = 0;
        for (Map.Entry<BlockPos, BlockArray.BlockInformation> entry : baseMap.entrySet()) {
            if ((++processed & 4095) == 0 && isCancelled(request.generation, activeGeneration)) {
                return null;
            }
            BlockPos pos = entry.getKey();
            if (pos.getX() == 0 && pos.getY() == 0 && pos.getZ() == 0) {
                continue;
            }
            if (overrides != null && overrides.containsKey(pos)) {
                continue;
            }
            BlockArray.BlockInformation info = entry.getValue();
            if (info == null) {
                continue;
            }
            placeIntoGrid(grid, access, lazyWorldHolder, pendingTilesHolder, teFailedFlag,
                pos.getX(), pos.getY() + yOffset, pos.getZ(),
                info, tickSnap, structureFormed, machine, false, false);
            materialCounts.addTo(info, 1);
        }

        // Fill override entries (modifiers + dynamic patterns)
        if (overrides != null) {
            for (Map.Entry<BlockPos, BlockArray.BlockInformation> entry : overrides.entrySet()) {
                if ((++processed & 4095) == 0 && isCancelled(request.generation, activeGeneration)) {
                    return null;
                }
                BlockPos pos = entry.getKey();
                if (pos.getX() == 0 && pos.getY() == 0 && pos.getZ() == 0) {
                    continue;
                }
                BlockArray.BlockInformation info = entry.getValue();
                if (info == null) {
                    continue;
                }
                placeIntoGrid(grid, access, lazyWorldHolder, pendingTilesHolder, teFailedFlag,
                    pos.getX(), pos.getY() + yOffset, pos.getZ(),
                    info, tickSnap, structureFormed, machine, false, false);
                materialCounts.addTo(info, 1);
            }
        }

        // Place controller at (0, yOffset, 0)
        placeIntoGrid(grid, access, lazyWorldHolder, pendingTilesHolder, teFailedFlag,
            0, yOffset, 0,
            controllerInfo, tickSnap, structureFormed, machine, true, hideComponents);
        materialCounts.addTo(controllerInfo, 1);

        // Also mark sections whose modifier replacements carry NBT or AdvancedBlockChecker rules
        if (rotatedModifiers != null && !rotatedModifiers.isEmpty()) {
            for (Map.Entry<BlockPos, List<BlockArray.BlockInformation>> entry : rotatedModifiers.entrySet()) {
                BlockPos pos = entry.getKey();
                List<BlockArray.BlockInformation> mods = entry.getValue();
                if (mods == null) {
                    continue;
                }
                for (int i = 0, n = mods.size(); i < n; i++) {
                    if (infoRequiresNbtOrAdvancedCheck(mods.get(i))) {
                        grid.markRequiresNbtOrAdvancedCheckWorld(pos.getX(), pos.getY() + yOffset, pos.getZ());
                        break;
                    }
                }
            }
        }

        if (isCancelled(request.generation, activeGeneration)) {
            return null;
        }

        grid.finalizeGrid();

        // Aggregate materials in O(U)
        List<MaterialAggregator.MaterialEntry> materials = MaterialAggregator.aggregatePreviewMaterials(
            materialCounts, tickSnap, lazyWorldHolder[0], grid.getControllerWorldPos(), controllerInfo
        );

        // Collect upgrade ingredients
        List<UpgradeIngredient> upgrades = collectUpgrades(machine);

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
     * Pure grid builder from a raw block map (used by unit tests and benchmarks without full DynamicMachine).
     */
    @Nonnull
    public static PreviewVoxelGrid buildFromBlockMap(@Nonnull Map<BlockPos, BlockArray.BlockInformation> pattern,
                                                     @Nonnull BlockPos min,
                                                     @Nonnull BlockPos max,
                                                     long tickSnap) {
        int yOffset = min.getY() < 0 ? -min.getY() : 0;
        PreviewVoxelGrid grid = new PreviewVoxelGrid(min, max, yOffset, null, null, pattern);
        for (Map.Entry<BlockPos, BlockArray.BlockInformation> entry : pattern.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockArray.BlockInformation info = entry.getValue();
            if (info == null) {
                continue;
            }
            IBlockState state = info.getSampleState(tickSnap);
            if (state == null || state.getBlock() == Blocks.AIR) {
                continue;
            }
            int wx = pos.getX();
            int wy = pos.getY() + yOffset;
            int wz = pos.getZ();
            grid.setBlockWorld(wx, wy, wz, state);
            if (info.hasMultipleSamples()) {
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
                                      BlockArray.BlockInformation info,
                                      long tickSnap,
                                      boolean structureFormed,
                                      DynamicMachine machine,
                                      boolean isController,
                                      boolean hideBlockMesh) {
        IBlockState state = info.getSampleState(tickSnap);
        if (state == null) {
            state = Blocks.AIR.getDefaultState();
        }
        Block block = state.getBlock();

        if (!hideBlockMesh && block != Blocks.AIR) {
            grid.setBlockWorld(wx, wy, wz, state);
        }

        if (!hideBlockMesh && info.hasMultipleSamples()) {
            grid.markDynamicWorld(wx, wy, wz, info);
        }

        if (isController || infoRequiresNbtOrAdvancedCheck(info)) {
            grid.markRequiresNbtOrAdvancedCheckWorld(wx, wy, wz);
        }

        // Only allocate TileEntity when block actually declares one
        boolean needsTile = false;
        try {
            needsTile = block != Blocks.AIR && block.hasTileEntity(state);
        } catch (Throwable ignored) {
        }

        if (needsTile) {
            teFailedFlag[0] = false;
            TileEntity te = createTileEntitySafe(access, lazyWorldHolder, wx, wy, wz, block, state,
                info.getPreviewTag(), structureFormed, machine, isController, teFailedFlag);
            if (teFailedFlag[0]) {
                if (pendingTilesHolder[0] == null) {
                    pendingTilesHolder[0] = new ArrayList<>(4);
                }
                pendingTilesHolder[0].add(new PendingTileInit(wx, wy, wz, state, info.getPreviewTag(), isController));
            }
            if (te != null || info.getPreviewTag() != null || teFailedFlag[0]) {
                grid.putTileRecordWorld(wx, wy, wz, new PreviewSubChunk.TileRecord(te, info.getPreviewTag(), isController));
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
                                                          @Nullable DynamicMachine machine,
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
                                                   @Nullable DynamicMachine machine,
                                                   boolean isController,
                                                   @Nullable boolean[] failedOut) {
        try {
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
                    ModularMachinery.log.debug("Failed to apply preview NBT to TileEntity at ({},{},{}): {}", wx, wy, wz, e.getMessage());
                }
            }
            if (structureFormed && machine != null) {
                if (te instanceof ColorableMachineTile colorable) {
                    colorable.setMachineColor(machine.getMachineColor());
                }
                if (isController && te instanceof TileMultiblockMachineController controller) {
                    controller.setFoundMachine(machine);
                }
            }
            return te;
        } catch (Throwable e) {
            if (failedOut != null) {
                failedOut[0] = true;
            }
            ModularMachinery.log.debug("Deferring preview TileEntity creation for {} at ({},{},{}): {}",
                block.getRegistryName(), wx, wy, wz, e.getMessage());
            return null;
        }
    }

    @Nonnull
    public static BlockArray resolveRotatedBasePattern(@Nonnull DynamicMachine machine, @Nonnull EnumFacing rotation) {
        BlockArray base = machine.getPattern();
        if (rotation == EnumFacing.NORTH || !rotation.getAxis().isHorizontal()) {
            return base;
        }
        BlockArray cached = BlockArrayCache.getBlockArrayCache(base, rotation);
        if (cached != null) {
            return cached;
        }
        return MiscUtils.rotateYCCWNorthUntil(base, rotation);
    }

    @Nonnull
    public static DynamicMachine.ModifierReplacementMap rotateModifiers(@Nonnull DynamicMachine.ModifierReplacementMap modifiers,
                                                                        @Nonnull EnumFacing rotation) {
        if (modifiers.isEmpty() || rotation == EnumFacing.NORTH || !rotation.getAxis().isHorizontal()) {
            return modifiers;
        }
        DynamicMachine.ModifierReplacementMap current = modifiers;
        EnumFacing facing = EnumFacing.NORTH;
        while (facing != rotation) {
            facing = facing.rotateYCCW();
            current = current.rotateYCCW();
        }
        return current;
    }

    @Nonnull
    public static BlockArray.BlockInformation buildControllerInfo(@Nonnull DynamicMachine machine) {
        return buildControllerInfo(machine, EnumFacing.NORTH);
    }

    @Nonnull
    public static BlockArray.BlockInformation buildControllerInfo(@Nonnull DynamicMachine machine, @Nonnull EnumFacing rotation) {
        EnumFacing facing = rotation.getAxis().isHorizontal() ? rotation : EnumFacing.NORTH;
        if (machine.isHasFactory() && machine.isFactoryOnly()) {
            BlockFactoryController factory = BlockFactoryController.getControllerWithMachine(machine);
            if (factory == null) {
                factory = BlocksMM.blockFactoryController;
            }
            return new BlockArray.BlockInformation(
                Collections.singletonList(IBlockStateDescriptor.of(factory.getDefaultState().withProperty(BlockController.FACING, facing)))
            );
        }

        List<IBlockStateDescriptor> descriptors = new ArrayList<>(2);
        BlockController ctrl = BlockController.getControllerWithMachine(machine);
        if (ctrl == null) {
            ctrl = BlocksMM.blockController;
        }
        descriptors.add(IBlockStateDescriptor.of(ctrl.getDefaultState().withProperty(BlockController.FACING, facing)));

        if (machine.isHasFactory()) {
            BlockFactoryController factory = BlockFactoryController.getControllerWithMachine(machine);
            if (factory == null) {
                factory = BlocksMM.blockFactoryController;
            }
            descriptors.add(IBlockStateDescriptor.of(factory.getDefaultState().withProperty(BlockController.FACING, facing)));
        }

        return new BlockArray.BlockInformation(descriptors);
    }

    @Nonnull
    private static List<UpgradeIngredient> collectUpgrades(@Nonnull DynamicMachine machine) {
        if (machine.getModifiers().isEmpty() && machine.getMultiBlockModifiers().isEmpty()) {
            return Collections.emptyList();
        }
        List<UpgradeIngredient> upgrades = new ArrayList<>();
        // Use the exact map-key BlockPos for single-block modifiers so multi-coordinate JSON modifiers never clobber pos
        for (Map.Entry<BlockPos, List<hellfirepvp.modularmachinery.common.modifier.SingleBlockModifierReplacement>> entry : machine.getModifiers().entrySet()) {
            BlockPos exactPos = entry.getKey();
            for (hellfirepvp.modularmachinery.common.modifier.SingleBlockModifierReplacement replacement : entry.getValue()) {
                BlockPos targetPos = exactPos != null ? exactPos : replacement.getPos();
                Map<BlockPos, BlockArray.BlockInformation> pattern = targetPos != null
                    ? Collections.singletonMap(targetPos, replacement.getBlockInformation())
                    : Collections.emptyMap();
                upgrades.add(new UpgradeIngredient(replacement.getDescriptiveStack(), replacement, pattern));
            }
        }
        machine.getMultiBlockModifiers().stream()
               .map(replacement -> UpgradeIngredient.of(replacement.getDescriptiveStack(), replacement))
               .forEach(upgrades::add);
        return upgrades;
    }

    private static boolean infoRequiresNbtOrAdvancedCheck(@Nullable BlockArray.BlockInformation info) {
        if (info == null) {
            return false;
        }
        if (info.getNBTChecker() != null) {
            return true;
        }
        NBTTagCompound tag = info.getMatchingTag();
        return tag != null && tag.getSize() > 0;
    }

    private static boolean isCancelled(int generation, AtomicInteger activeGeneration) {
        return activeGeneration.get() != generation || Thread.currentThread().isInterrupted();
    }
}
