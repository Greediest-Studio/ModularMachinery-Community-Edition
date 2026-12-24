package github.kasuminova.mmce.client.preview.world;

import github.kasuminova.mmce.client.preview.data.PreviewBlockAccess;
import github.kasuminova.mmce.client.preview.data.PreviewSubChunk;
import github.kasuminova.mmce.client.preview.data.PreviewVoxelGrid;
import github.kasuminova.mmce.client.preview.render.SectionMeshCompiler;
import github.kasuminova.mmce.client.preview.render.SectionMeshData;
import hellfirepvp.modularmachinery.common.block.BlockController;
import hellfirepvp.modularmachinery.common.block.BlockFactoryController;
import hellfirepvp.modularmachinery.common.data.Config;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import hellfirepvp.modularmachinery.common.util.BlockArray;
import hellfirepvp.modularmachinery.common.util.IBlockStateDescriptor;
import hellfirepvp.modularmachinery.common.util.nbt.NBTMatchingHelper;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Background section compiler for in-world structure previews.
 * <p>
 * Performs single-pass 5-state world verification ({@link BlockMatchStatus}),
 * two-layer 6-neighbor occlusion culling (blueprint opaque + real-world opaque),
 * 4-layer ghost block VBO generation (with per-vertex alpha scaling on {@code TRANSLUCENT}),
 * and batched same-status face-culled error overlay compilation.
 */
public final class WorldSectionCompiler {

    public enum BlockMatchStatus {
        CORRECT,
        MISSING,
        WRONG_BLOCK,
        WRONG_STATE,
        WRONG_NBT,
        UNLOADED
    }

    // Status grid byte codes for fast overlay face culling
    public static final byte OVERLAY_NONE        = 0;
    public static final byte OVERLAY_WRONG_BLOCK = 1;
    public static final byte OVERLAY_WRONG_STATE = 2;
    public static final byte OVERLAY_WRONG_NBT   = 3;

    // Litematica-inspired verification colors: Red (#FF3333), Orange (#FF9900), Magenta (#CC33FF)
    private static final float[] FILL_R = {0.0f, 1.00f, 1.00f, 0.80f};
    private static final float[] FILL_G = {0.0f, 0.20f, 0.60f, 0.20f};
    private static final float[] FILL_B = {0.0f, 0.20f, 0.00f, 1.00f};
    private static final float   FILL_ALPHA = 0.36f;
    private static final float   LINE_ALPHA = 0.95f;
    private static final double  OVERLAY_EXPAND = 0.002;

    private static final BlockRenderLayer[] LAYERS             = BlockRenderLayer.values();
    private static final int                TRANSLUCENT_IDX    = BlockRenderLayer.TRANSLUCENT.ordinal();
    private static final int                BLOCK_VERTEX_BYTES = DefaultVertexFormats.BLOCK.getSize();
    private static final int                BLOCK_ALPHA_OFFSET = 15; // POSITION_3F (12) + R,G,B (3) -> A byte at +15
    private static final int                INIT_BUILDER_INTS  = 4096;
    private static final int                MAX_RETAINED_BYTES = 4 * 1024 * 1024;
    private static final int                MAX_OVERLAY_QUADS  = 48_000;
    private static final int                MAX_OVERLAY_LINES  = 64_000;

    private static final ThreadLocal<BufferBuilder[]> WORKER_BUILDERS  = ThreadLocal.withInitial(() -> new BufferBuilder[LAYERS.length]);
    private static final ThreadLocal<BufferBuilder[]> OVERLAY_BUILDERS = ThreadLocal.withInitial(() -> new BufferBuilder[2]);

    private WorldSectionCompiler() {
    }

    /**
     * Compiled output for a single {@code 16x16x16} world preview section (or single-section Y-layer tile).
     */
    public static final class WorldSectionMeshData {
        private final SectionMeshData                   blockMesh;
        private final SectionMeshData.HighlightMeshData overlayMesh;
        private final int                               incompleteMaskByY;
        private final int                               missingCount;
        private final int                               wrongBlockCount;
        private final int                               wrongStateCount;
        private final int                               wrongNbtCount;
        private final int                               correctCount;
        private final boolean                           hasUnloadedBlocks;
        private final int                               sectionGridIndex;
        private final int                               generation;

        public WorldSectionMeshData(@Nonnull SectionMeshData blockMesh,
                                    @Nonnull SectionMeshData.HighlightMeshData overlayMesh,
                                    int incompleteMaskByY,
                                    int missingCount,
                                    int wrongBlockCount,
                                    int wrongStateCount,
                                    int wrongNbtCount,
                                    int correctCount,
                                    boolean hasUnloadedBlocks,
                                    int sectionGridIndex,
                                    int generation) {
            this.blockMesh = blockMesh;
            this.overlayMesh = overlayMesh;
            this.incompleteMaskByY = incompleteMaskByY;
            this.missingCount = missingCount;
            this.wrongBlockCount = wrongBlockCount;
            this.wrongStateCount = wrongStateCount;
            this.wrongNbtCount = wrongNbtCount;
            this.correctCount = correctCount;
            this.hasUnloadedBlocks = hasUnloadedBlocks;
            this.sectionGridIndex = sectionGridIndex;
            this.generation = generation;
        }

        public static WorldSectionMeshData empty(int sectionGridIndex, int generation) {
            return new WorldSectionMeshData(
                SectionMeshData.empty(sectionGridIndex, generation),
                SectionMeshData.HighlightMeshData.empty(generation),
                0, 0, 0, 0, 0, 0, false, sectionGridIndex, generation
            );
        }

        @Nonnull public SectionMeshData getBlockMesh() { return blockMesh; }
        @Nonnull public SectionMeshData.HighlightMeshData getOverlayMesh() { return overlayMesh; }
        public int getIncompleteMaskByY() { return incompleteMaskByY; }
        public int getMissingCount() { return missingCount; }
        public int getWrongBlockCount() { return wrongBlockCount; }
        public int getWrongStateCount() { return wrongStateCount; }
        public int getWrongNbtCount() { return wrongNbtCount; }
        public int getCorrectCount() { return correctCount; }
        public boolean hasUnloadedBlocks() { return hasUnloadedBlocks; }
        public int getSectionGridIndex() { return sectionGridIndex; }
        public int getGeneration() { return generation; }
        public int getErrorCount() { return wrongBlockCount + wrongStateCount + wrongNbtCount; }
    }

    /**
     * Classifies a single blueprint slot against real-world state and optional TE NBT / AdvancedBlockChecker result.
     */
    @Nonnull
    public static BlockMatchStatus classifyBlock(@Nullable BlockArray.BlockInformation primaryInfo,
                                                 @Nullable List<BlockArray.BlockInformation> modifierInfos,
                                                 @Nullable IBlockState worldState,
                                                 @Nullable NBTTagCompound worldTileNbt,
                                                 @Nullable Boolean advancedCheckResult,
                                                 boolean isControllerSlot,
                                                 @Nullable DynamicMachine machine,
                                                 @Nonnull EnumFacing expectedFacing) {
        return classifyBlock(
            primaryInfo, modifierInfos, worldState, worldTileNbt, advancedCheckResult,
            isControllerSlot, machine, expectedFacing, null
        );
    }

    /**
     * Classifies a single blueprint slot against real-world state, TE NBT, AdvancedBlockChecker,
     * and optional generic-controller blueprint verification result.
     */
    @Nonnull
    public static BlockMatchStatus classifyBlock(@Nullable BlockArray.BlockInformation primaryInfo,
                                                 @Nullable List<BlockArray.BlockInformation> modifierInfos,
                                                 @Nullable IBlockState worldState,
                                                 @Nullable NBTTagCompound worldTileNbt,
                                                 @Nullable Boolean advancedCheckResult,
                                                 boolean isControllerSlot,
                                                 @Nullable DynamicMachine machine,
                                                 @Nonnull EnumFacing expectedFacing,
                                                 @Nullable Boolean controllerBlueprintMatches) {
        if (worldState == null) {
            return BlockMatchStatus.UNLOADED;
        }
        if (primaryInfo == null && (modifierInfos == null || modifierInfos.isEmpty())) {
            return BlockMatchStatus.CORRECT;
        }

        Block worldBlock = worldState.getBlock();
        int worldMeta = worldBlock.getMetaFromState(worldState);

        // Strict bidirectional controller validation: machine identity, factory eligibility, facing, and generic blueprint
        if (isControllerSlot && worldBlock instanceof BlockController ctrlBlock) {
            DynamicMachine parent = ctrlBlock.getParentMachine();
            boolean machineOk = (parent == null || machine == null || parent.equals(machine));
            boolean isFactoryBlock = (worldBlock instanceof BlockFactoryController);
            boolean factoryOk;
            if (machine == null) {
                factoryOk = true;
            } else if (machine.isFactoryOnly()) {
                factoryOk = isFactoryBlock;
            } else if (isFactoryBlock) {
                factoryOk = machine.isHasFactory() || Config.enableFactoryControllerByDefault;
            } else {
                factoryOk = true;
            }

            if (!machineOk || !factoryOk) {
                return BlockMatchStatus.WRONG_BLOCK;
            }

            EnumFacing actualFacing = worldState.getValue(BlockController.FACING);
            if (actualFacing != expectedFacing) {
                return BlockMatchStatus.WRONG_STATE;
            }
            if (parent == null && Boolean.FALSE.equals(controllerBlueprintMatches)) {
                return BlockMatchStatus.WRONG_NBT;
            }
            return BlockMatchStatus.CORRECT;
        }

        boolean anyBlockTypeMatched = false;
        boolean anyBlockAndMetaMatched = false;

        if (primaryInfo != null) {
            CandidateResult res = checkCandidate(primaryInfo, worldBlock, worldMeta, worldTileNbt, advancedCheckResult);
            if (res == CandidateResult.EXACT_MATCH) {
                return BlockMatchStatus.CORRECT;
            }
            if (res == CandidateResult.FAILED_NBT) {
                anyBlockAndMetaMatched = true;
                anyBlockTypeMatched = true;
            } else if (res == CandidateResult.FAILED_STATE) {
                anyBlockTypeMatched = true;
            }
        }

        if (modifierInfos != null) {
            for (int i = 0, n = modifierInfos.size(); i < n; i++) {
                BlockArray.BlockInformation mod = modifierInfos.get(i);
                if (mod == null) {
                    continue;
                }
                CandidateResult res = checkCandidate(mod, worldBlock, worldMeta, worldTileNbt, advancedCheckResult);
                if (res == CandidateResult.EXACT_MATCH) {
                    return BlockMatchStatus.CORRECT;
                }
                if (res == CandidateResult.FAILED_NBT) {
                    anyBlockAndMetaMatched = true;
                    anyBlockTypeMatched = true;
                } else if (res == CandidateResult.FAILED_STATE) {
                    anyBlockTypeMatched = true;
                }
            }
        }

        if (anyBlockAndMetaMatched) {
            return BlockMatchStatus.WRONG_NBT;
        }
        if (anyBlockTypeMatched) {
            return BlockMatchStatus.WRONG_STATE;
        }
        if (WorldChunkSnapshot.isBlockStateConsideredEmpty(worldState)) {
            return BlockMatchStatus.MISSING;
        }
        return BlockMatchStatus.WRONG_BLOCK;
    }

    private static byte statusToOverlayCode(@Nonnull BlockMatchStatus status) {
        return switch (status) {
            case WRONG_BLOCK -> OVERLAY_WRONG_BLOCK;
            case WRONG_STATE -> OVERLAY_WRONG_STATE;
            case WRONG_NBT -> OVERLAY_WRONG_NBT;
            default -> OVERLAY_NONE;
        };
    }

    private enum CandidateResult {
        NO_MATCH,
        FAILED_STATE,
        FAILED_NBT,
        EXACT_MATCH
    }

    private static CandidateResult checkCandidate(BlockArray.BlockInformation info,
                                                  Block worldBlock,
                                                  int worldMeta,
                                                  @Nullable NBTTagCompound worldTileNbt,
                                                  @Nullable Boolean advancedCheckResult) {
        boolean blockMatched = false;
        boolean metaMatched = false;

        for (IBlockStateDescriptor descriptor : info.getMatchingStates()) {
            for (IBlockState applicable : descriptor.getApplicable()) {
                Block reqBlock = applicable.getBlock();
                if (!reqBlock.equals(worldBlock)) {
                    continue;
                }
                blockMatched = true;
                int reqMeta = reqBlock.getMetaFromState(applicable);
                if (reqMeta != worldMeta) {
                    continue;
                }
                metaMatched = true;

                // Verify custom AdvancedBlockChecker (pre-evaluated on main thread)
                if (info.getNBTChecker() != null && !Boolean.TRUE.equals(advancedCheckResult)) {
                    continue;
                }

                // Verify declarative NBT matchingTag
                NBTTagCompound matchingTag = info.getMatchingTag();
                if (matchingTag != null && matchingTag.getSize() > 0) {
                    if (worldTileNbt == null || !NBTMatchingHelper.matchNBTCompound(matchingTag, worldTileNbt)) {
                        continue;
                    }
                }
                return CandidateResult.EXACT_MATCH;
            }
        }

        if (metaMatched) {
            return CandidateResult.FAILED_NBT;
        }
        if (blockMatched) {
            return CandidateResult.FAILED_STATE;
        }
        return CandidateResult.NO_MATCH;
    }

    /**
     * Compiles one {@code 16x16x16} preview section against its immutable real-world {@link WorldChunkSnapshot}.
     *
     * @param verifyAgainstWorld if {@code false} (e.g., PLACING mode), renders all blueprint blocks without error overlays.
     */
    @Nullable
    public static WorldSectionMeshData compileSection(@Nonnull PreviewVoxelGrid grid,
                                                      @Nonnull PreviewBlockAccess blockAccess,
                                                      @Nullable DynamicMachine machine,
                                                      @Nonnull WorldChunkSnapshot snapshot,
                                                      int sectionGridIndex,
                                                      boolean verifyAgainstWorld,
                                                      int generation,
                                                      @Nonnull AtomicInteger activeGeneration) {
        if (isCancelled(generation, activeGeneration)) {
            return null;
        }
        PreviewSubChunk section = grid.getSectionByGridIndex(sectionGridIndex);
        if (section == null || (section.isEmpty() && section.getTileRecordCount() == 0)) {
            return WorldSectionMeshData.empty(sectionGridIndex, generation);
        }

        // Level-1 full-occlusion shortcut for PLACING mode: completely buried opaque interior sections emit 0 faces
        if (!verifyAgainstWorld
            && section.getTileRecordCount() == 0
            && grid.isSectionCompletelyOccluded(section.secX, section.secY, section.secZ)) {
            return WorldSectionMeshData.empty(sectionGridIndex, generation);
        }

        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        BufferBuilder[] builders = WORKER_BUILDERS.get();
        boolean[] activeLayers = new boolean[LAYERS.length];
        int[] savedVerts = new int[LAYERS.length];
        List<BlockPos> tesrPositions = null;
        List<BlockPos> fallbacks = null;
        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos lookupPos = new BlockPos.MutableBlockPos();
        BlockRenderLayer prevLayer = MinecraftForgeClient.getRenderLayer();

        byte[] overlayGrid = null;
        int incompleteMaskByY = 0;
        int missingCount = 0;
        int wrongBlockCount = 0;
        int wrongStateCount = 0;
        int wrongNbtCount = 0;
        int correctCount = 0;
        boolean hasUnloaded = snapshot.hasUnloadedInnerBlocks();

        final int originX = section.originX;
        final int originY = section.originY;
        final int originZ = section.originZ;
        final BlockPos ctrlWorldPos = grid.getControllerWorldPos();
        final EnumFacing expectedFacing = grid.getRotation();
        final float ghostAlpha = MathHelper.clamp(Config.worldPreviewGhostAlpha, 0.15F, 1.0F);
        int checked = 0;

        try {
            for (int wordIdx = 0; wordIdx < 64; wordIdx++) {
                long mask = section.getNonEmptyMaskWord(wordIdx);
                if (mask == 0L) {
                    continue;
                }
                int baseIdx = wordIdx << 6;
                while (mask != 0L) {
                    int bit = Long.numberOfTrailingZeros(mask);
                    mask &= (mask - 1L);

                    if ((++checked & 63) == 0 && isCancelled(generation, activeGeneration)) {
                        abortBuilders(builders, activeLayers);
                        return null;
                    }

                    int idx = baseIdx + bit;
                    int lx = PreviewSubChunk.localX(idx);
                    int ly = PreviewSubChunk.localY(idx);
                    int lz = PreviewSubChunk.localZ(idx);
                    int gx = originX + lx;
                    int gy = originY + ly;
                    int gz = originZ + lz;

                    BlockMatchStatus status;
                    if (!verifyAgainstWorld) {
                        status = BlockMatchStatus.MISSING;
                    } else {
                        IBlockState worldState = snapshot.getState(lx, ly, lz);
                        if (worldState == null) {
                            status = BlockMatchStatus.UNLOADED;
                            hasUnloaded = true;
                        } else {
                            BlockArray.BlockInformation primary = grid.getPrimaryBlockInformationAtGridPos(gx, gy, gz, lookupPos);
                            List<BlockArray.BlockInformation> modifiers = grid.getModifierReplacementsAtGridPos(gx, gy, gz, lookupPos);
                            boolean isCtrl = (gx == ctrlWorldPos.getX() && gy == ctrlWorldPos.getY() && gz == ctrlWorldPos.getZ());
                            status = classifyBlock(
                                primary,
                                modifiers,
                                worldState,
                                snapshot.getTileNbt(idx),
                                snapshot.getAdvancedCheckResult(idx),
                                isCtrl,
                                machine,
                                expectedFacing,
                                isCtrl ? snapshot.getControllerBlueprintMatches() : null
                            );
                        }
                    }

                    switch (status) {
                        case CORRECT -> {
                            correctCount++;
                            continue;
                        }
                        case WRONG_BLOCK -> {
                            wrongBlockCount++;
                            incompleteMaskByY |= (1 << ly);
                            if (overlayGrid == null) overlayGrid = new byte[PreviewSubChunk.VOLUME];
                            overlayGrid[idx] = OVERLAY_WRONG_BLOCK;
                            continue;
                        }
                        case WRONG_STATE -> {
                            wrongStateCount++;
                            incompleteMaskByY |= (1 << ly);
                            if (overlayGrid == null) overlayGrid = new byte[PreviewSubChunk.VOLUME];
                            overlayGrid[idx] = OVERLAY_WRONG_STATE;
                            continue;
                        }
                        case WRONG_NBT -> {
                            wrongNbtCount++;
                            incompleteMaskByY |= (1 << ly);
                            if (overlayGrid == null) overlayGrid = new byte[PreviewSubChunk.VOLUME];
                            overlayGrid[idx] = OVERLAY_WRONG_NBT;
                            continue;
                        }
                        case MISSING -> {
                            missingCount++;
                            incompleteMaskByY |= (1 << ly);
                        }
                        case UNLOADED -> {
                            hasUnloaded = true;
                        }
                    }

                    // Collect TESR only for MISSING / UNLOADED blocks
                    PreviewSubChunk.TileRecord tileRec = section.getTileRecordByIndex(idx);
                    if (tileRec != null) {
                        TileEntity te = tileRec.getTileEntity();
                        if (te != null && !(te instanceof TileMultiblockMachineController) && hasTesrSafe(te)) {
                            if (tesrPositions == null) {
                                tesrPositions = new ArrayList<>(4);
                            }
                            tesrPositions.add(new BlockPos(gx, gy, gz));
                        }
                    }

                    // Two-layer 6-neighbor occlusion culling (blueprint opaque + real-world opaque)
                    if (section.isOpaqueByIndex(idx)
                        && isOccludedByBlueprintOrWorld(grid, section, snapshot, verifyAgainstWorld, lx, ly, lz, gx, gy, gz)) {
                        continue;
                    }

                    IBlockState state = section.getBlockStateByIndex(idx);
                    if (state.getBlock() == Blocks.AIR) {
                        continue;
                    }

                    mutablePos.setPos(gx, gy, gz);
                    if (!emitBlock(dispatcher, blockAccess, state, mutablePos, builders, activeLayers, savedVerts)) {
                        if (fallbacks == null) {
                            fallbacks = new ArrayList<>(4);
                        }
                        fallbacks.add(mutablePos.toImmutable());
                    }
                }
            }
        } finally {
            ForgeHooksClient.setRenderLayer(prevLayer);
        }

        if (isCancelled(generation, activeGeneration)) {
            abortBuilders(builders, activeLayers);
            return null;
        }

        SectionMeshData blockMesh = finishToMeshData(
            sectionGridIndex,
            generation,
            builders,
            activeLayers,
            tesrPositions == null ? Collections.emptyList() : tesrPositions,
            fallbacks == null ? Collections.emptyList() : fallbacks,
            ghostAlpha
        );

        SectionMeshData.HighlightMeshData overlayMesh = (overlayGrid == null)
            ? SectionMeshData.HighlightMeshData.empty(generation)
            : compileErrorOverlayFromStatusGrid(overlayGrid, originX, originY, originZ, generation);

        return new WorldSectionMeshData(
            blockMesh,
            overlayMesh,
            incompleteMaskByY,
            missingCount,
            wrongBlockCount,
            wrongStateCount,
            wrongNbtCount,
            correctCount,
            hasUnloaded,
            sectionGridIndex,
            generation
        );
    }

    /**
     * Compiles a single {@code 16x1x16} section tile on {@code gridY == targetGridY} for
     * {@code SINGLE_LAYER}, {@code TOP_CAP}, or {@code BOTTOM_CAP} rendering.
     * <p>
     * For {@code TOP_CAP} / {@code BOTTOM_CAP}, also checks the adjacent vertical layer
     * ({@code targetGridY - 1} / {@code targetGridY + 1}) so shared interior overlay faces
     * between adjacent same-status error blocks are culled cleanly.
     */
    @Nullable
    public static WorldSectionMeshData compileSectionLayerTile(@Nonnull PreviewVoxelGrid grid,
                                                               @Nonnull PreviewBlockAccess filteredAccess,
                                                               @Nullable DynamicMachine machine,
                                                               @Nonnull PreviewSubChunk section,
                                                               @Nonnull WorldChunkSnapshot snapshot,
                                                               int sectionGridIndex,
                                                               int targetGridY,
                                                               @Nonnull WorldPreviewRenderer.LayerCacheKind kind,
                                                               boolean verifyAgainstWorld,
                                                               int generation,
                                                               @Nonnull AtomicInteger activeGeneration) {
        if (isCancelled(generation, activeGeneration)) {
            return null;
        }
        int ly = targetGridY & PreviewSubChunk.SECTION_MASK;
        if (!section.hasAnyBlockInLocalY(ly)) {
            return WorldSectionMeshData.empty(sectionGridIndex, generation);
        }

        int startWord = ly << 2;
        int endWord = startWord + 4;

        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        BufferBuilder[] builders = WORKER_BUILDERS.get();
        boolean[] activeLayers = new boolean[LAYERS.length];
        int[] savedVerts = new int[LAYERS.length];
        List<BlockPos> tesrPositions = null;
        List<BlockPos> fallbacks = null;
        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos lookupPos = new BlockPos.MutableBlockPos();
        BlockRenderLayer prevLayer = MinecraftForgeClient.getRenderLayer();

        byte[] sliceOverlay = null;
        int missingCount = 0;
        int wrongBlockCount = 0;
        int wrongStateCount = 0;
        int wrongNbtCount = 0;
        int correctCount = 0;
        boolean hasUnloaded = snapshot.hasUnloadedInnerBlocks();

        final int originX = section.originX;
        final int originZ = section.originZ;
        final BlockPos ctrlWorldPos = grid.getControllerWorldPos();
        final EnumFacing expectedFacing = grid.getRotation();
        final float ghostAlpha = MathHelper.clamp(Config.worldPreviewGhostAlpha, 0.15F, 1.0F);
        int checked = 0;

        try {
            for (int wordIdx = startWord; wordIdx < endWord; wordIdx++) {
                long mask = section.getNonEmptyMaskWord(wordIdx);
                if (mask == 0L) {
                    continue;
                }
                int baseIdx = wordIdx << 6;
                while (mask != 0L) {
                    int bit = Long.numberOfTrailingZeros(mask);
                    mask &= (mask - 1L);

                    if ((++checked & 63) == 0 && isCancelled(generation, activeGeneration)) {
                        abortBuilders(builders, activeLayers);
                        return null;
                    }

                    int idx = baseIdx + bit;
                    int lx = PreviewSubChunk.localX(idx);
                    int lz = PreviewSubChunk.localZ(idx);
                    int gx = originX + lx;
                    int gz = originZ + lz;

                    BlockMatchStatus status;
                    if (!verifyAgainstWorld) {
                        status = BlockMatchStatus.MISSING;
                    } else {
                        IBlockState worldState = snapshot.getState(lx, ly, lz);
                        if (worldState == null) {
                            status = BlockMatchStatus.UNLOADED;
                            hasUnloaded = true;
                        } else {
                            BlockArray.BlockInformation primary = grid.getPrimaryBlockInformationAtGridPos(gx, targetGridY, gz, lookupPos);
                            List<BlockArray.BlockInformation> modifiers = grid.getModifierReplacementsAtGridPos(gx, targetGridY, gz, lookupPos);
                            boolean isCtrl = (gx == ctrlWorldPos.getX() && targetGridY == ctrlWorldPos.getY() && gz == ctrlWorldPos.getZ());
                            status = classifyBlock(
                                primary, modifiers, worldState,
                                snapshot.getTileNbt(idx), snapshot.getAdvancedCheckResult(idx),
                                isCtrl, machine, expectedFacing,
                                isCtrl ? snapshot.getControllerBlueprintMatches() : null
                            );
                        }
                    }

                    switch (status) {
                        case CORRECT -> {
                            correctCount++;
                            continue;
                        }
                        case WRONG_BLOCK -> {
                            wrongBlockCount++;
                            if (sliceOverlay == null) sliceOverlay = new byte[256];
                            sliceOverlay[(lz << 4) | lx] = OVERLAY_WRONG_BLOCK;
                            continue;
                        }
                        case WRONG_STATE -> {
                            wrongStateCount++;
                            if (sliceOverlay == null) sliceOverlay = new byte[256];
                            sliceOverlay[(lz << 4) | lx] = OVERLAY_WRONG_STATE;
                            continue;
                        }
                        case WRONG_NBT -> {
                            wrongNbtCount++;
                            if (sliceOverlay == null) sliceOverlay = new byte[256];
                            sliceOverlay[(lz << 4) | lx] = OVERLAY_WRONG_NBT;
                            continue;
                        }
                        case MISSING -> missingCount++;
                        case UNLOADED -> hasUnloaded = true;
                    }

                    PreviewSubChunk.TileRecord tileRec = section.getTileRecordByIndex(idx);
                    if (tileRec != null) {
                        TileEntity te = tileRec.getTileEntity();
                        if (te != null && !(te instanceof TileMultiblockMachineController) && hasTesrSafe(te)) {
                            if (tesrPositions == null) {
                                tesrPositions = new ArrayList<>(4);
                            }
                            tesrPositions.add(new BlockPos(gx, targetGridY, gz));
                        }
                    }

                    IBlockState state = section.getBlockStateByIndex(idx);
                    if (state.getBlock() == Blocks.AIR) {
                        continue;
                    }
                    mutablePos.setPos(gx, targetGridY, gz);
                    if (!emitBlock(dispatcher, filteredAccess, state, mutablePos, builders, activeLayers, savedVerts)) {
                        if (fallbacks == null) {
                            fallbacks = new ArrayList<>(4);
                        }
                        fallbacks.add(mutablePos.toImmutable());
                    }
                }
            }
        } finally {
            ForgeHooksClient.setRenderLayer(prevLayer);
        }

        if (isCancelled(generation, activeGeneration)) {
            abortBuilders(builders, activeLayers);
            return null;
        }

        SectionMeshData blockMesh = finishToMeshData(
            sectionGridIndex,
            generation,
            builders,
            activeLayers,
            tesrPositions == null ? Collections.emptyList() : tesrPositions,
            fallbacks == null ? Collections.emptyList() : fallbacks,
            ghostAlpha
        );

        SectionMeshData.HighlightMeshData overlayMesh;
        if (sliceOverlay == null) {
            overlayMesh = SectionMeshData.HighlightMeshData.empty(generation);
        } else {
            byte[] adjNegYOverlay = null;
            byte[] adjPosYOverlay = null;
            if (verifyAgainstWorld && kind == WorldPreviewRenderer.LayerCacheKind.TOP_CAP) {
                adjNegYOverlay = computeAdjacentSliceOverlay(
                    grid, machine, snapshot, originX, targetGridY - 1, originZ, ly - 1, ctrlWorldPos, expectedFacing, lookupPos
                );
            } else if (verifyAgainstWorld && kind == WorldPreviewRenderer.LayerCacheKind.BOTTOM_CAP) {
                adjPosYOverlay = computeAdjacentSliceOverlay(
                    grid, machine, snapshot, originX, targetGridY + 1, originZ, ly + 1, ctrlWorldPos, expectedFacing, lookupPos
                );
            }
            overlayMesh = compileLayerSliceOverlay(
                sliceOverlay, adjNegYOverlay, adjPosYOverlay, originX, targetGridY, originZ, generation
            );
        }

        return new WorldSectionMeshData(
            blockMesh,
            overlayMesh,
            (missingCount + wrongBlockCount + wrongStateCount + wrongNbtCount) > 0 ? (1 << ly) : 0,
            missingCount,
            wrongBlockCount,
            wrongStateCount,
            wrongNbtCount,
            correctCount,
            hasUnloaded,
            sectionGridIndex,
            generation
        );
    }

    @Nullable
    private static byte[] computeAdjacentSliceOverlay(@Nonnull PreviewVoxelGrid grid,
                                                      @Nullable DynamicMachine machine,
                                                      @Nonnull WorldChunkSnapshot snapshot,
                                                      int originX,
                                                      int adjGridY,
                                                      int originZ,
                                                      int adjLocalYInSnapshot,
                                                      @Nonnull BlockPos ctrlWorldPos,
                                                      @Nonnull EnumFacing expectedFacing,
                                                      @Nonnull BlockPos.MutableBlockPos lookupPos) {
        PreviewSubChunk adjSec = grid.getSection(
            originX >> PreviewSubChunk.SECTION_SHIFT,
            adjGridY >> PreviewSubChunk.SECTION_SHIFT,
            originZ >> PreviewSubChunk.SECTION_SHIFT
        );
        int adjLy = adjGridY & PreviewSubChunk.SECTION_MASK;
        if (adjSec == null || !adjSec.hasAnyBlockInLocalY(adjLy)) {
            return null;
        }

        byte[] adjOverlay = null;
        int startWord = adjLy << 2;
        int endWord = startWord + 4;
        for (int wordIdx = startWord; wordIdx < endWord; wordIdx++) {
            long mask = adjSec.getNonEmptyMaskWord(wordIdx);
            if (mask == 0L) {
                continue;
            }
            int baseIdx = wordIdx << 6;
            while (mask != 0L) {
                int bit = Long.numberOfTrailingZeros(mask);
                mask &= (mask - 1L);

                int idx = baseIdx + bit;
                int lx = PreviewSubChunk.localX(idx);
                int lz = PreviewSubChunk.localZ(idx);
                IBlockState worldState = snapshot.getState(lx, adjLocalYInSnapshot, lz);
                if (worldState == null) {
                    continue;
                }
                int gx = originX + lx;
                int gz = originZ + lz;
                BlockArray.BlockInformation primary = grid.getPrimaryBlockInformationAtGridPos(gx, adjGridY, gz, lookupPos);
                List<BlockArray.BlockInformation> modifiers = grid.getModifierReplacementsAtGridPos(gx, adjGridY, gz, lookupPos);
                boolean isCtrl = (gx == ctrlWorldPos.getX() && adjGridY == ctrlWorldPos.getY() && gz == ctrlWorldPos.getZ());
                BlockMatchStatus st = classifyBlock(
                    primary, modifiers, worldState,
                    snapshot.getNeighborTileNbt(lx, lz),
                    snapshot.getNeighborAdvancedCheckResult(lx, lz),
                    isCtrl, machine, expectedFacing,
                    isCtrl ? snapshot.getNeighborControllerBlueprintMatches() : null
                );
                byte code = statusToOverlayCode(st);
                if (code != OVERLAY_NONE) {
                    if (adjOverlay == null) {
                        adjOverlay = new byte[256];
                    }
                    adjOverlay[(lz << 4) | lx] = code;
                }
            }
        }
        return adjOverlay;
    }

    /**
     * Builds an exposed-face {@code POSITION_COLOR} overlay mesh for a single 16x16 horizontal slice,
     * optionally culling shared bottom ({@code adjNegYOverlay}, for {@code TOP_CAP}) or top
     * ({@code adjPosYOverlay}, for {@code BOTTOM_CAP}) interior faces against the adjacent layer.
     * Public for pure-Java unit testing without OpenGL context.
     */
    @Nonnull
    public static SectionMeshData.HighlightMeshData compileLayerSliceOverlay(@Nonnull byte[] sliceOverlay,
                                                                             @Nullable byte[] adjNegYOverlay,
                                                                             @Nullable byte[] adjPosYOverlay,
                                                                             int originX,
                                                                             int targetGridY,
                                                                             int originZ,
                                                                             int generation) {
        BufferBuilder[] pair = OVERLAY_BUILDERS.get();
        BufferBuilder quadBuf = acquireOverlayBuilder(pair, 0, GL11.GL_QUADS);
        BufferBuilder lineBuf = acquireOverlayBuilder(pair, 1, GL11.GL_LINES);

        int overlayQuads = 0;
        int overlayLines = 0;
        int errorBlocks = 0;
        boolean overlayTruncated = false;

        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                int key = (lz << 4) | lx;
                byte st = sliceOverlay[key];
                if (st == OVERLAY_NONE) {
                    continue;
                }
                errorBlocks++;
                if (overlayQuads >= MAX_OVERLAY_QUADS) {
                    overlayTruncated = true;
                    continue;
                }
                boolean sameNegX = lx > 0  && sliceOverlay[(lz << 4) | (lx - 1)] == st;
                boolean samePosX = lx < 15 && sliceOverlay[(lz << 4) | (lx + 1)] == st;
                boolean sameNegZ = lz > 0  && sliceOverlay[((lz - 1) << 4) | lx] == st;
                boolean samePosZ = lz < 15 && sliceOverlay[((lz + 1) << 4) | lx] == st;
                boolean sameNegY = adjNegYOverlay != null && adjNegYOverlay[key] == st;
                boolean samePosY = adjPosYOverlay != null && adjPosYOverlay[key] == st;

                if (sameNegX && samePosX && sameNegY && samePosY && sameNegZ && samePosZ) {
                    continue;
                }

                overlayQuads += emitErrorOverlayFaces(
                    quadBuf, originX + lx, targetGridY, originZ + lz, st,
                    sameNegX, samePosX, sameNegY, samePosY, sameNegZ, samePosZ
                );
                if (overlayLines < MAX_OVERLAY_LINES) {
                    overlayLines += emitErrorOverlayEdgesForSlice(
                        lineBuf, originX + lx, targetGridY, originZ + lz, st,
                        sameNegX, samePosX, sameNegY, samePosY, sameNegZ, samePosZ
                    );
                }
            }
        }
        return finishOverlayMesh(pair, errorBlocks, overlayTruncated, generation);
    }

    /**
     * Scales the per-vertex alpha channel of the {@code TRANSLUCENT} layer inside {@code meshData}
     * by {@code ghostAlpha} so translucent blocks render cleanly via standard {@code SRC_ALPHA} blending
     * without ignoring texture alpha.
     */
    public static void scaleTranslucentVertexAlpha(@Nonnull SectionMeshData meshData, float ghostAlpha) {
        if (ghostAlpha >= 0.99F) {
            return;
        }
        byte[] data = meshData.getLayerBytes(TRANSLUCENT_IDX);
        if (data == null || data.length < BLOCK_VERTEX_BYTES) {
            return;
        }
        scaleTranslucentAlphaBytes(data, ghostAlpha);
    }

    private static void scaleTranslucentAlphaBytes(@Nonnull byte[] data, float ghostAlpha) {
        for (int off = BLOCK_ALPHA_OFFSET; off < data.length; off += BLOCK_VERTEX_BYTES) {
            int rawA = data[off] & 0xFF;
            if (rawA > 0) {
                int scaled = Math.max(1, Math.min(255, Math.round(rawA * ghostAlpha)));
                data[off] = (byte) scaled;
            }
        }
    }

    /**
     * Builds a batched exposed-face {@code POSITION_COLOR} overlay mesh from a 4096-byte status grid,
     * culling shared interior faces between adjacent voxels of the same error status.
     * Public for pure-Java unit testing without OpenGL context.
     */
    @Nonnull
    public static SectionMeshData.HighlightMeshData compileErrorOverlayFromStatusGrid(@Nonnull byte[] statusGrid,
                                                                                      int originX,
                                                                                      int originY,
                                                                                      int originZ,
                                                                                      int generation) {
        BufferBuilder[] pair = OVERLAY_BUILDERS.get();
        BufferBuilder quadBuf = acquireOverlayBuilder(pair, 0, GL11.GL_QUADS);
        BufferBuilder lineBuf = acquireOverlayBuilder(pair, 1, GL11.GL_LINES);

        int quadCount = 0;
        int lineCount = 0;
        int errorBlocks = 0;
        boolean truncated = false;

        for (int idx = 0; idx < PreviewSubChunk.VOLUME; idx++) {
            byte st = statusGrid[idx];
            if (st == OVERLAY_NONE) {
                continue;
            }
            errorBlocks++;
            if (quadCount >= MAX_OVERLAY_QUADS) {
                truncated = true;
                continue;
            }

            int lx = PreviewSubChunk.localX(idx);
            int ly = PreviewSubChunk.localY(idx);
            int lz = PreviewSubChunk.localZ(idx);

            boolean sameNegX = lx > 0  && statusGrid[PreviewSubChunk.localIndex(lx - 1, ly, lz)] == st;
            boolean samePosX = lx < 15 && statusGrid[PreviewSubChunk.localIndex(lx + 1, ly, lz)] == st;
            boolean sameNegY = ly > 0  && statusGrid[PreviewSubChunk.localIndex(lx, ly - 1, lz)] == st;
            boolean samePosY = ly < 15 && statusGrid[PreviewSubChunk.localIndex(lx, ly + 1, lz)] == st;
            boolean sameNegZ = lz > 0  && statusGrid[PreviewSubChunk.localIndex(lx, ly, lz - 1)] == st;
            boolean samePosZ = lz < 15 && statusGrid[PreviewSubChunk.localIndex(lx, ly, lz + 1)] == st;

            if (sameNegX && samePosX && sameNegY && samePosY && sameNegZ && samePosZ) {
                continue; // Fully interior error voxel -> 0 quads, 0 edges
            }

            int gx = originX + lx;
            int gy = originY + ly;
            int gz = originZ + lz;

            quadCount += emitErrorOverlayFaces(
                quadBuf, gx, gy, gz, st,
                sameNegX, samePosX, sameNegY, samePosY, sameNegZ, samePosZ
            );

            if (lineCount < MAX_OVERLAY_LINES) {
                lineCount += emitErrorOverlayEdges(
                    lineBuf, statusGrid, lx, ly, lz, gx, gy, gz, st,
                    sameNegX, samePosX, sameNegY, samePosY, sameNegZ, samePosZ
                );
            }
        }

        return finishOverlayMesh(pair, errorBlocks, truncated, generation);
    }

    private static int emitErrorOverlayFaces(BufferBuilder buf,
                                             int gx, int gy, int gz,
                                             byte status,
                                             boolean sameNegX, boolean samePosX,
                                             boolean sameNegY, boolean samePosY,
                                             boolean sameNegZ, boolean samePosZ) {
        final float r = FILL_R[status];
        final float g = FILL_G[status];
        final float b = FILL_B[status];
        final float a = FILL_ALPHA;

        final float rx = r * 0.84f, gxC = g * 0.84f, bx = b * 0.84f;
        final float rz = r * 0.92f, gzC = g * 0.92f, bz = b * 0.92f;
        final float rb = r * 0.72f, gb = g * 0.72f, bb = b * 0.72f;

        final double e = OVERLAY_EXPAND;
        final double x0 = gx - e, y0 = gy - e, z0 = gz - e;
        final double x1 = gx + 1.0 + e, y1 = gy + 1.0 + e, z1 = gz + 1.0 + e;
        int emitted = 0;

        if (!sameNegX) {
            buf.pos(x0, y0, z0).color(rx, gxC, bx, a).endVertex();
            buf.pos(x0, y0, z1).color(rx, gxC, bx, a).endVertex();
            buf.pos(x0, y1, z1).color(rx, gxC, bx, a).endVertex();
            buf.pos(x0, y1, z0).color(rx, gxC, bx, a).endVertex();
            emitted++;
        }
        if (!samePosX) {
            buf.pos(x1, y0, z0).color(rx, gxC, bx, a).endVertex();
            buf.pos(x1, y1, z0).color(rx, gxC, bx, a).endVertex();
            buf.pos(x1, y1, z1).color(rx, gxC, bx, a).endVertex();
            buf.pos(x1, y0, z1).color(rx, gxC, bx, a).endVertex();
            emitted++;
        }
        if (!sameNegY) {
            buf.pos(x0, y0, z0).color(rb, gb, bb, a).endVertex();
            buf.pos(x1, y0, z0).color(rb, gb, bb, a).endVertex();
            buf.pos(x1, y0, z1).color(rb, gb, bb, a).endVertex();
            buf.pos(x0, y0, z1).color(rb, gb, bb, a).endVertex();
            emitted++;
        }
        if (!samePosY) {
            buf.pos(x0, y1, z0).color(r, g, b, a).endVertex();
            buf.pos(x0, y1, z1).color(r, g, b, a).endVertex();
            buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
            buf.pos(x1, y1, z0).color(r, g, b, a).endVertex();
            emitted++;
        }
        if (!sameNegZ) {
            buf.pos(x0, y0, z0).color(rz, gzC, bz, a).endVertex();
            buf.pos(x0, y1, z0).color(rz, gzC, bz, a).endVertex();
            buf.pos(x1, y1, z0).color(rz, gzC, bz, a).endVertex();
            buf.pos(x1, y0, z0).color(rz, gzC, bz, a).endVertex();
            emitted++;
        }
        if (!samePosZ) {
            buf.pos(x0, y0, z1).color(rz, gzC, bz, a).endVertex();
            buf.pos(x1, y0, z1).color(rz, gzC, bz, a).endVertex();
            buf.pos(x1, y1, z1).color(rz, gzC, bz, a).endVertex();
            buf.pos(x0, y1, z1).color(rz, gzC, bz, a).endVertex();
            emitted++;
        }
        return emitted;
    }

    private static boolean hasSameStatus(byte[] grid, int lx, int ly, int lz, byte st) {
        if (lx < 0 || lx > 15 || ly < 0 || ly > 15 || lz < 0 || lz > 15) {
            return false;
        }
        return grid[PreviewSubChunk.localIndex(lx, ly, lz)] == st;
    }

    private static int emitErrorOverlayEdges(BufferBuilder buf,
                                             byte[] grid,
                                             int lx, int ly, int lz,
                                             int gx, int gy, int gz,
                                             byte status,
                                             boolean sameNegX, boolean samePosX,
                                             boolean sameNegY, boolean samePosY,
                                             boolean sameNegZ, boolean samePosZ) {
        final float r = Math.min(1.0f, FILL_R[status] + 0.15f);
        final float g = Math.min(1.0f, FILL_G[status] + 0.15f);
        final float b = Math.min(1.0f, FILL_B[status] + 0.15f);
        final float a = LINE_ALPHA;

        final double e = OVERLAY_EXPAND + 0.001;
        final double x0 = gx - e, y0 = gy - e, z0 = gz - e;
        final double x1 = gx + 1.0 + e, y1 = gy + 1.0 + e, z1 = gz + 1.0 + e;
        int count = 0;

        if (!samePosY) {
            if (!sameNegX || hasSameStatus(grid, lx - 1, ly + 1, lz, status)) { emitEdge(buf, x0, y1, z0, x0, y1, z1, r, g, b, a); count++; }
            if (!samePosX || hasSameStatus(grid, lx + 1, ly + 1, lz, status)) { emitEdge(buf, x1, y1, z0, x1, y1, z1, r, g, b, a); count++; }
            if (!sameNegZ || hasSameStatus(grid, lx, ly + 1, lz - 1, status)) { emitEdge(buf, x0, y1, z0, x1, y1, z0, r, g, b, a); count++; }
            if (!samePosZ || hasSameStatus(grid, lx, ly + 1, lz + 1, status)) { emitEdge(buf, x0, y1, z1, x1, y1, z1, r, g, b, a); count++; }
        }
        if (!sameNegY) {
            if (!sameNegX || hasSameStatus(grid, lx - 1, ly - 1, lz, status)) { emitEdge(buf, x0, y0, z0, x0, y0, z1, r, g, b, a); count++; }
            if (!samePosX || hasSameStatus(grid, lx + 1, ly - 1, lz, status)) { emitEdge(buf, x1, y0, z0, x1, y0, z1, r, g, b, a); count++; }
            if (!sameNegZ || hasSameStatus(grid, lx, ly - 1, lz - 1, status)) { emitEdge(buf, x0, y0, z0, x1, y0, z0, r, g, b, a); count++; }
            if (!samePosZ || hasSameStatus(grid, lx, ly - 1, lz + 1, status)) { emitEdge(buf, x0, y0, z1, x1, y0, z1, r, g, b, a); count++; }
        }
        if (!sameNegX) {
            if (!sameNegZ || hasSameStatus(grid, lx - 1, ly, lz - 1, status)) { emitEdge(buf, x0, y0, z0, x0, y1, z0, r, g, b, a); count++; }
            if (!samePosZ || hasSameStatus(grid, lx - 1, ly, lz + 1, status)) { emitEdge(buf, x0, y0, z1, x0, y1, z1, r, g, b, a); count++; }
        }
        if (!samePosX) {
            if (!sameNegZ || hasSameStatus(grid, lx + 1, ly, lz - 1, status)) { emitEdge(buf, x1, y0, z0, x1, y1, z0, r, g, b, a); count++; }
            if (!samePosZ || hasSameStatus(grid, lx + 1, ly, lz + 1, status)) { emitEdge(buf, x1, y0, z1, x1, y1, z1, r, g, b, a); count++; }
        }
        return count;
    }

    private static int emitErrorOverlayEdgesForSlice(BufferBuilder buf,
                                                     int gx, int gy, int gz,
                                                     byte status,
                                                     boolean sameNegX, boolean samePosX,
                                                     boolean sameNegY, boolean samePosY,
                                                     boolean sameNegZ, boolean samePosZ) {
        final float r = Math.min(1.0f, FILL_R[status] + 0.15f);
        final float g = Math.min(1.0f, FILL_G[status] + 0.15f);
        final float b = Math.min(1.0f, FILL_B[status] + 0.15f);
        final float a = LINE_ALPHA;

        final double e = OVERLAY_EXPAND + 0.001;
        final double x0 = gx - e, y0 = gy - e, z0 = gz - e;
        final double x1 = gx + 1.0 + e, y1 = gy + 1.0 + e, z1 = gz + 1.0 + e;
        int count = 0;

        if (!samePosY) {
            if (!sameNegX) { emitEdge(buf, x0, y1, z0, x0, y1, z1, r, g, b, a); count++; }
            if (!samePosX) { emitEdge(buf, x1, y1, z0, x1, y1, z1, r, g, b, a); count++; }
            if (!sameNegZ) { emitEdge(buf, x0, y1, z0, x1, y1, z0, r, g, b, a); count++; }
            if (!samePosZ) { emitEdge(buf, x0, y1, z1, x1, y1, z1, r, g, b, a); count++; }
        }
        if (!sameNegY) {
            if (!sameNegX) { emitEdge(buf, x0, y0, z0, x0, y0, z1, r, g, b, a); count++; }
            if (!samePosX) { emitEdge(buf, x1, y0, z0, x1, y0, z1, r, g, b, a); count++; }
            if (!sameNegZ) { emitEdge(buf, x0, y0, z0, x1, y0, z0, r, g, b, a); count++; }
            if (!samePosZ) { emitEdge(buf, x0, y0, z1, x1, y0, z1, r, g, b, a); count++; }
        }
        if (!sameNegX && !sameNegZ) { emitEdge(buf, x0, y0, z0, x0, y1, z0, r, g, b, a); count++; }
        if (!samePosX && !sameNegZ) { emitEdge(buf, x1, y0, z0, x1, y1, z0, r, g, b, a); count++; }
        if (!samePosX && !samePosZ) { emitEdge(buf, x1, y0, z1, x1, y1, z1, r, g, b, a); count++; }
        if (!sameNegX && !samePosZ) { emitEdge(buf, x0, y0, z1, x0, y1, z1, r, g, b, a); count++; }
        return count;
    }

    private static void emitEdge(BufferBuilder buf, double x0, double y0, double z0,
                                 double x1, double y1, double z1,
                                 float r, float g, float b, float a) {
        buf.pos(x0, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
    }

    /**
     * Two-layer occlusion check: a ghost opaque cube is completely invisible if every one of its
     * 6 neighbors is either opaque in the real world OR an opaque blueprint ghost block (in an empty/unloaded slot).
     */
    private static boolean isOccludedByBlueprintOrWorld(PreviewVoxelGrid grid,
                                                        PreviewSubChunk sec,
                                                        WorldChunkSnapshot snapshot,
                                                        boolean verifyAgainstWorld,
                                                        int lx, int ly, int lz,
                                                        int gx, int gy, int gz) {
        return isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx - 1, ly, lz, gx - 1, gy, gz)
            && isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx + 1, ly, lz, gx + 1, gy, gz)
            && isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx, ly - 1, lz, gx, gy - 1, gz)
            && isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx, ly + 1, lz, gx, gy + 1, gz)
            && isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx, ly, lz - 1, gx, gy, gz - 1)
            && isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx, ly, lz + 1, gx, gy, gz + 1);
    }

    private static boolean isNeighborOccluding(PreviewVoxelGrid grid,
                                               PreviewSubChunk sec,
                                               WorldChunkSnapshot snapshot,
                                               boolean verifyAgainstWorld,
                                               int nlx, int nly, int nlz,
                                               int ngx, int ngy, int ngz) {
        if (verifyAgainstWorld && snapshot.isOpaque(nlx, nly, nlz)) {
            return true;
        }
        boolean blueprintOpaque;
        if (nlx >= 0 && nlx <= 15 && nly >= 0 && nly <= 15 && nlz >= 0 && nlz <= 15) {
            blueprintOpaque = sec.isOpaque(nlx, nly, nlz);
        } else {
            blueprintOpaque = grid.isOpaque(ngx, ngy, ngz);
        }
        if (!blueprintOpaque) {
            return false;
        }
        if (!verifyAgainstWorld) {
            return true;
        }
        // Blueprint neighbor only occludes if it is actually drawn as a ghost (empty/unloaded world slot)
        return snapshot.isUnloaded(nlx, nly, nlz) || snapshot.isAirOrReplaceable(nlx, nly, nlz);
    }

    private static boolean emitBlock(BlockRendererDispatcher dispatcher,
                                     PreviewBlockAccess access,
                                     IBlockState state,
                                     BlockPos pos,
                                     BufferBuilder[] builders,
                                     boolean[] activeLayers,
                                     int[] savedVerts) {
        IBlockState actualState;
        try {
            actualState = state.getActualState(access, pos);
        } catch (Throwable ignored) {
            return false;
        }
        byte mask = SectionMeshCompiler.getLayerMask(actualState);
        if (mask == 0) {
            return true;
        }

        for (int i = 0; i < LAYERS.length; i++) {
            savedVerts[i] = (activeLayers[i] && builders[i] != null) ? builders[i].getVertexCount() : 0;
        }

        for (int i = 0; i < LAYERS.length; i++) {
            if ((mask & (1 << i)) == 0) {
                continue;
            }
            BufferBuilder builder = getOrBeginBuilder(builders, activeLayers, i);
            int before = builder.getVertexCount();
            ForgeHooksClient.setRenderLayer(LAYERS[i]);
            boolean failed = false;
            try {
                dispatcher.renderBlock(actualState, pos, access, builder);
            } catch (Throwable ignored) {
                failed = true;
            }
            int after = builder.getVertexCount();
            if (failed || ((after - before) & 3) != 0) {
                padToQuadAlignment(builder);
                for (int j = 0; j <= i; j++) {
                    if (activeLayers[j] && builders[j] != null) {
                        zeroOutVertexRange(builders[j], savedVerts[j], builders[j].getVertexCount());
                    }
                }
                return false;
            }
        }
        return true;
    }

    private static void padToQuadAlignment(BufferBuilder builder) {
        int rem = builder.getVertexCount() & 3;
        if (rem != 0) {
            for (int k = 4 - rem; k > 0; k--) {
                builder.pos(0.0, 0.0, 0.0).color(0, 0, 0, 0).tex(0.0, 0.0).lightmap(0, 0).endVertex();
            }
        }
    }

    private static void zeroOutVertexRange(BufferBuilder builder, int startVert, int endVert) {
        if (endVert <= startVert) {
            return;
        }
        ByteBuffer bb = builder.getByteBuffer();
        int byteStart = startVert * BLOCK_VERTEX_BYTES;
        int byteEnd = Math.min(bb.capacity(), endVert * BLOCK_VERTEX_BYTES);
        for (int off = byteStart; off + 4 <= byteEnd; off += 4) {
            bb.putInt(off, 0);
        }
    }

    private static BufferBuilder getOrBeginBuilder(BufferBuilder[] builders, boolean[] activeLayers, int layerIdx) {
        BufferBuilder builder = builders[layerIdx];
        if (builder == null) {
            builder = new BufferBuilder(INIT_BUILDER_INTS);
            builders[layerIdx] = builder;
        }
        if (!activeLayers[layerIdx]) {
            builder.begin(GL11.GL_QUADS, DefaultVertexFormats.BLOCK);
            activeLayers[layerIdx] = true;
        }
        return builder;
    }

    private static void abortBuilders(BufferBuilder[] builders, boolean[] activeLayers) {
        for (int i = 0; i < LAYERS.length; i++) {
            if (activeLayers[i] && builders[i] != null) {
                try {
                    builders[i].finishDrawing();
                    builders[i].reset();
                } catch (Throwable ignored) {
                    builders[i] = null;
                }
                activeLayers[i] = false;
            }
        }
    }

    private static SectionMeshData finishToMeshData(int sectionGridIndex,
                                                    int generation,
                                                    BufferBuilder[] builders,
                                                    boolean[] activeLayers,
                                                    List<BlockPos> tesrPositions,
                                                    List<BlockPos> fallbackPositions,
                                                    float ghostAlpha) {
        byte[][] layerData = new byte[LAYERS.length][];
        int[] vertexCounts = new int[LAYERS.length];

        for (int i = 0; i < LAYERS.length; i++) {
            if (!activeLayers[i] || builders[i] == null) {
                continue;
            }
            BufferBuilder builder = builders[i];
            builder.finishDrawing();
            ByteBuffer bb = builder.getByteBuffer();
            int len = bb.limit();
            if (len > 0) {
                byte[] copy = new byte[len];
                bb.position(0);
                bb.get(copy, 0, len);
                if (i == TRANSLUCENT_IDX && ghostAlpha < 0.99F) {
                    scaleTranslucentAlphaBytes(copy, ghostAlpha);
                }
                layerData[i] = copy;
                vertexCounts[i] = len / BLOCK_VERTEX_BYTES;
            }
            builder.reset();
            if (bb.capacity() > MAX_RETAINED_BYTES) {
                builders[i] = null;
            }
            activeLayers[i] = false;
        }

        return new SectionMeshData(sectionGridIndex, generation, layerData, vertexCounts, tesrPositions, fallbackPositions);
    }

    private static BufferBuilder acquireOverlayBuilder(BufferBuilder[] pair, int index, int glMode) {
        BufferBuilder buf = pair[index];
        if (buf == null) {
            buf = new BufferBuilder(INIT_BUILDER_INTS);
            pair[index] = buf;
        }
        buf.begin(glMode, DefaultVertexFormats.POSITION_COLOR);
        return buf;
    }

    private static void abortOverlayBuilders(BufferBuilder[] pair) {
        for (int i = 0; i < pair.length; i++) {
            BufferBuilder buf = pair[i];
            if (buf != null) {
                try {
                    buf.finishDrawing();
                    buf.reset();
                    if (buf.getByteBuffer().capacity() > MAX_RETAINED_BYTES) {
                        pair[i] = null;
                    }
                } catch (Throwable ignored) {
                    pair[i] = null;
                }
            }
        }
    }

    private static SectionMeshData.HighlightMeshData finishOverlayMesh(BufferBuilder[] pair,
                                                                       int errorBlocks,
                                                                       boolean truncated,
                                                                       int generation) {
        BufferBuilder quadBuf = pair[0];
        BufferBuilder lineBuf = pair[1];
        quadBuf.finishDrawing();
        lineBuf.finishDrawing();

        ByteBuffer rawQ = quadBuf.getByteBuffer();
        int qLen = rawQ.limit();
        byte[] qCopy = new byte[qLen];
        if (qLen > 0) {
            rawQ.position(0);
            rawQ.get(qCopy, 0, qLen);
        }
        quadBuf.reset();
        if (rawQ.capacity() > MAX_RETAINED_BYTES) {
            pair[0] = null;
        }

        ByteBuffer rawL = lineBuf.getByteBuffer();
        int lLen = rawL.limit();
        byte[] lCopy = new byte[lLen];
        if (lLen > 0) {
            rawL.position(0);
            rawL.get(lCopy, 0, lLen);
        }
        lineBuf.reset();
        if (rawL.capacity() > MAX_RETAINED_BYTES) {
            pair[1] = null;
        }

        int vertSize = DefaultVertexFormats.POSITION_COLOR.getSize();
        int qVerts = qLen / vertSize;
        int lVerts = lLen / vertSize;
        if (qVerts <= 0 && lVerts <= 0) {
            return SectionMeshData.HighlightMeshData.empty(generation);
        }
        return new SectionMeshData.HighlightMeshData(qCopy, qVerts, lCopy, lVerts, errorBlocks, truncated, generation);
    }

    private static boolean hasTesrSafe(TileEntity te) {
        try {
            return TileEntityRendererDispatcher.instance.getRenderer(te) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isCancelled(int generation, AtomicInteger activeGeneration) {
        return activeGeneration.get() != generation || Thread.currentThread().isInterrupted();
    }
}
