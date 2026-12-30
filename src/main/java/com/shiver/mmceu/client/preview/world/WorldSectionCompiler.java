package com.shiver.mmceu.client.preview.world;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.client.preview.data.PreviewBlockAccess;
import com.shiver.mmceu.client.preview.data.PreviewSubChunk;
import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.client.preview.render.PreviewMeshBuffers;
import com.shiver.mmceu.client.preview.render.SectionMeshData;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.BufferBuilder;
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

public final class WorldSectionCompiler {

    public enum BlockMatchStatus {
        CORRECT,
        MISSING,
        WRONG_BLOCK,
        WRONG_STATE,
        WRONG_NBT,
        UNLOADED
    }

    public static final byte OVERLAY_NONE = 0;
    public static final byte OVERLAY_WRONG_BLOCK = 1;
    public static final byte OVERLAY_WRONG_STATE = 2;
    public static final byte OVERLAY_WRONG_NBT = 3;

    private static final float[] FILL_R = {0.0f, 1.00f, 1.00f, 0.80f};
    private static final float[] FILL_G = {0.0f, 0.20f, 0.60f, 0.20f};
    private static final float[] FILL_B = {0.0f, 0.20f, 0.00f, 1.00f};
    private static final float FILL_ALPHA = 0.36f;
    private static final float LINE_ALPHA = 0.95f;
    private static final double OVERLAY_EXPAND = 0.002;

    private static final int LAYER_COUNT = PreviewMeshBuffers.LAYERS.length;
    private static final int MAX_OVERLAY_QUADS = 48_000;
    private static final int MAX_OVERLAY_LINES = 64_000;

    private WorldSectionCompiler() {}

    public static final class WorldSectionMeshData {
        private final SectionMeshData blockMesh;
        private final SectionMeshData.HighlightMeshData overlayMesh;
        private final int incompleteMaskByY;
        private final int missingCount;
        private final int wrongBlockCount;
        private final int wrongStateCount;
        private final int wrongNbtCount;
        private final int correctCount;
        private final boolean hasUnloadedBlocks;
        private final int sectionGridIndex;
        private final int generation;

        public WorldSectionMeshData(
                @Nonnull SectionMeshData blockMesh,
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
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    false,
                    sectionGridIndex,
                    generation);
        }

        @Nonnull
        public SectionMeshData getBlockMesh() {
            return blockMesh;
        }

        @Nonnull
        public SectionMeshData.HighlightMeshData getOverlayMesh() {
            return overlayMesh;
        }

        public int getIncompleteMaskByY() {
            return incompleteMaskByY;
        }

        public int getMissingCount() {
            return missingCount;
        }

        public int getWrongBlockCount() {
            return wrongBlockCount;
        }

        public int getWrongStateCount() {
            return wrongStateCount;
        }

        public int getWrongNbtCount() {
            return wrongNbtCount;
        }

        public int getCorrectCount() {
            return correctCount;
        }

        public boolean hasUnloadedBlocks() {
            return hasUnloadedBlocks;
        }

        public int getSectionGridIndex() {
            return sectionGridIndex;
        }

        public int getGeneration() {
            return generation;
        }

        public int getErrorCount() {
            return wrongBlockCount + wrongStateCount + wrongNbtCount;
        }
    }

    @Nonnull
    public static BlockMatchStatus classifyBlock(
            @Nullable BlockMatcher primaryInfo,
            @Nullable List<BlockMatcher> modifierInfos,
            @Nullable IBlockState worldState,
            @Nullable NBTTagCompound worldTileNbt,
            @Nullable Boolean advancedCheckResult,
            boolean isControllerSlot,
            @Nullable MachineDefinition machine,
            @Nonnull EnumFacing expectedFacing) {
        if (worldState == null) {
            return BlockMatchStatus.UNLOADED;
        }
        Block worldBlock = worldState.getBlock();

        if (isControllerSlot) {
            if (WorldChunkSnapshot.isBlockStateConsideredEmpty(worldState)) return BlockMatchStatus.MISSING;
            if (!(worldBlock instanceof BlockController ctrlBlock) || machine != null && !ctrlBlock.supports(machine)) {
                return BlockMatchStatus.WRONG_BLOCK;
            }

            EnumFacing actualFacing = worldState.getValue(BlockController.FACING);
            if (actualFacing != expectedFacing) {
                return BlockMatchStatus.WRONG_STATE;
            }
            return BlockMatchStatus.CORRECT;
        }
        if (primaryInfo == null && (modifierInfos == null || modifierInfos.isEmpty())) {
            return BlockMatchStatus.CORRECT;
        }

        boolean anyBlockTypeMatched = false;
        boolean anyBlockAndMetaMatched = false;

        if (primaryInfo != null) {
            CandidateResult res = checkCandidate(primaryInfo, worldState, worldTileNbt, advancedCheckResult);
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
                BlockMatcher mod = modifierInfos.get(i);
                if (mod == null) {
                    continue;
                }
                CandidateResult res = checkCandidate(mod, worldState, worldTileNbt, advancedCheckResult);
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

    private static CandidateResult checkCandidate(
            BlockMatcher info, IBlockState state, NBTTagCompound tag, Boolean advanced) {
        if (info.hasPredicate()) {
            return Boolean.TRUE.equals(advanced) ? CandidateResult.EXACT_MATCH : CandidateResult.FAILED_NBT;
        }
        com.shiver.mmceu.api.structure.MatchFailure failure = info.match(state, tag);
        if (failure == null) {
            return CandidateResult.EXACT_MATCH;
        }
        switch (failure) {
            case WRONG_NBT:
                return CandidateResult.FAILED_NBT;
            case WRONG_STATE:
                return CandidateResult.FAILED_STATE;
            default:
                return CandidateResult.NO_MATCH;
        }
    }

    @Nullable
    public static WorldSectionMeshData compileSection(
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewBlockAccess blockAccess,
            @Nullable MachineDefinition machine,
            @Nonnull WorldChunkSnapshot snapshot,
            int sectionGridIndex,
            boolean verifyAgainstWorld,
            int generation,
            @Nonnull AtomicInteger activeGeneration) {
        if (PreviewMeshBuffers.isCancelled(generation, activeGeneration)) {
            return null;
        }
        PreviewSubChunk section = grid.getSectionByGridIndex(sectionGridIndex);
        if (section == null || (section.isEmpty() && section.getTileRecordCount() == 0)) {
            return WorldSectionMeshData.empty(sectionGridIndex, generation);
        }

        if (!verifyAgainstWorld
                && section.getTileRecordCount() == 0
                && grid.isSectionCompletelyOccluded(section.secX, section.secY, section.secZ)) {
            return WorldSectionMeshData.empty(sectionGridIndex, generation);
        }

        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        BufferBuilder[] builders = PreviewMeshBuffers.blockBuilders();
        boolean[] activeLayers = new boolean[LAYER_COUNT];
        int[] savedVerts = new int[LAYER_COUNT];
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
        final float ghostAlpha = MathHelper.clamp(MMCEUConfig.current.preview.worldPreviewGhostAlpha, 0.15F, 1.0F);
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

                    if ((++checked & 63) == 0 && PreviewMeshBuffers.isCancelled(generation, activeGeneration)) {
                        PreviewMeshBuffers.abortBuilders(builders, activeLayers);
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
                            BlockMatcher primary = grid.getPrimaryBlockInformationAtGridPos(gx, gy, gz, lookupPos);
                            List<BlockMatcher> modifiers = grid.getModifierReplacementsAtGridPos(gx, gy, gz, lookupPos);
                            boolean isCtrl = (gx == ctrlWorldPos.getX()
                                    && gy == ctrlWorldPos.getY()
                                    && gz == ctrlWorldPos.getZ());
                            status = classifyBlock(
                                    primary,
                                    modifiers,
                                    worldState,
                                    snapshot.getTileNbt(idx),
                                    snapshot.getAdvancedCheckResult(idx),
                                    isCtrl,
                                    machine,
                                    expectedFacing);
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
                            if (overlayGrid == null) {
                                overlayGrid = new byte[PreviewSubChunk.VOLUME];
                            }
                            overlayGrid[idx] = OVERLAY_WRONG_BLOCK;
                            continue;
                        }
                        case WRONG_STATE -> {
                            wrongStateCount++;
                            incompleteMaskByY |= (1 << ly);
                            if (overlayGrid == null) {
                                overlayGrid = new byte[PreviewSubChunk.VOLUME];
                            }
                            overlayGrid[idx] = OVERLAY_WRONG_STATE;
                            continue;
                        }
                        case WRONG_NBT -> {
                            wrongNbtCount++;
                            incompleteMaskByY |= (1 << ly);
                            if (overlayGrid == null) {
                                overlayGrid = new byte[PreviewSubChunk.VOLUME];
                            }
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

                    PreviewSubChunk.TileRecord tileRec = section.getTileRecordByIndex(idx);
                    if (tileRec != null) {
                        TileEntity te = tileRec.getTileEntity();
                        if (te != null && !(te instanceof TileController) && PreviewMeshBuffers.hasTesrSafe(te)) {
                            if (tesrPositions == null) {
                                tesrPositions = new ArrayList<>(4);
                            }
                            tesrPositions.add(new BlockPos(gx, gy, gz));
                        }
                    }

                    if (section.isOpaqueByIndex(idx)
                            && isOccludedByPreviewOrWorld(
                                    grid, section, snapshot, verifyAgainstWorld, lx, ly, lz, gx, gy, gz)) {
                        continue;
                    }

                    IBlockState state = section.getBlockStateByIndex(idx);
                    if (state.getBlock() == Blocks.AIR) {
                        continue;
                    }

                    mutablePos.setPos(gx, gy, gz);
                    if (!PreviewMeshBuffers.emitBlock(
                            dispatcher, blockAccess, state, mutablePos, builders, activeLayers, savedVerts)) {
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

        if (PreviewMeshBuffers.isCancelled(generation, activeGeneration)) {
            PreviewMeshBuffers.abortBuilders(builders, activeLayers);
            return null;
        }

        SectionMeshData blockMesh = PreviewMeshBuffers.finishToMeshData(
                sectionGridIndex,
                generation,
                builders,
                activeLayers,
                tesrPositions == null ? Collections.emptyList() : tesrPositions,
                fallbacks == null ? Collections.emptyList() : fallbacks,
                ghostAlpha);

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
                generation);
    }

    @Nullable
    public static WorldSectionMeshData compileSectionLayerTile(
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewBlockAccess filteredAccess,
            @Nullable MachineDefinition machine,
            @Nonnull PreviewSubChunk section,
            @Nonnull WorldChunkSnapshot snapshot,
            int sectionGridIndex,
            int targetGridY,
            @Nonnull WorldPreviewRenderer.LayerCacheKind kind,
            boolean verifyAgainstWorld,
            int generation,
            @Nonnull AtomicInteger activeGeneration) {
        if (PreviewMeshBuffers.isCancelled(generation, activeGeneration)) {
            return null;
        }
        int ly = targetGridY & PreviewSubChunk.SECTION_MASK;
        if (!section.hasAnyBlockInLocalY(ly)) {
            return WorldSectionMeshData.empty(sectionGridIndex, generation);
        }

        int startWord = ly << 2;
        int endWord = startWord + 4;

        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        BufferBuilder[] builders = PreviewMeshBuffers.blockBuilders();
        boolean[] activeLayers = new boolean[LAYER_COUNT];
        int[] savedVerts = new int[LAYER_COUNT];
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
        final float ghostAlpha = MathHelper.clamp(MMCEUConfig.current.preview.worldPreviewGhostAlpha, 0.15F, 1.0F);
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

                    if ((++checked & 63) == 0 && PreviewMeshBuffers.isCancelled(generation, activeGeneration)) {
                        PreviewMeshBuffers.abortBuilders(builders, activeLayers);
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
                            BlockMatcher primary =
                                    grid.getPrimaryBlockInformationAtGridPos(gx, targetGridY, gz, lookupPos);
                            List<BlockMatcher> modifiers =
                                    grid.getModifierReplacementsAtGridPos(gx, targetGridY, gz, lookupPos);
                            boolean isCtrl = (gx == ctrlWorldPos.getX()
                                    && targetGridY == ctrlWorldPos.getY()
                                    && gz == ctrlWorldPos.getZ());
                            status = classifyBlock(
                                    primary,
                                    modifiers,
                                    worldState,
                                    snapshot.getTileNbt(idx),
                                    snapshot.getAdvancedCheckResult(idx),
                                    isCtrl,
                                    machine,
                                    expectedFacing);
                        }
                    }

                    switch (status) {
                        case CORRECT -> {
                            correctCount++;
                            continue;
                        }
                        case WRONG_BLOCK -> {
                            wrongBlockCount++;
                            if (sliceOverlay == null) {
                                sliceOverlay = new byte[256];
                            }
                            sliceOverlay[(lz << 4) | lx] = OVERLAY_WRONG_BLOCK;
                            continue;
                        }
                        case WRONG_STATE -> {
                            wrongStateCount++;
                            if (sliceOverlay == null) {
                                sliceOverlay = new byte[256];
                            }
                            sliceOverlay[(lz << 4) | lx] = OVERLAY_WRONG_STATE;
                            continue;
                        }
                        case WRONG_NBT -> {
                            wrongNbtCount++;
                            if (sliceOverlay == null) {
                                sliceOverlay = new byte[256];
                            }
                            sliceOverlay[(lz << 4) | lx] = OVERLAY_WRONG_NBT;
                            continue;
                        }
                        case MISSING -> missingCount++;
                        case UNLOADED -> hasUnloaded = true;
                    }

                    PreviewSubChunk.TileRecord tileRec = section.getTileRecordByIndex(idx);
                    if (tileRec != null) {
                        TileEntity te = tileRec.getTileEntity();
                        if (te != null && !(te instanceof TileController) && PreviewMeshBuffers.hasTesrSafe(te)) {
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
                    if (!PreviewMeshBuffers.emitBlock(
                            dispatcher, filteredAccess, state, mutablePos, builders, activeLayers, savedVerts)) {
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

        if (PreviewMeshBuffers.isCancelled(generation, activeGeneration)) {
            PreviewMeshBuffers.abortBuilders(builders, activeLayers);
            return null;
        }

        SectionMeshData blockMesh = PreviewMeshBuffers.finishToMeshData(
                sectionGridIndex,
                generation,
                builders,
                activeLayers,
                tesrPositions == null ? Collections.emptyList() : tesrPositions,
                fallbacks == null ? Collections.emptyList() : fallbacks,
                ghostAlpha);

        SectionMeshData.HighlightMeshData overlayMesh;
        if (sliceOverlay == null) {
            overlayMesh = SectionMeshData.HighlightMeshData.empty(generation);
        } else {
            byte[] adjNegYOverlay = null;
            byte[] adjPosYOverlay = null;
            if (verifyAgainstWorld && kind == WorldPreviewRenderer.LayerCacheKind.TOP_CAP) {
                adjNegYOverlay = computeAdjacentSliceOverlay(
                        grid,
                        machine,
                        snapshot,
                        originX,
                        targetGridY - 1,
                        originZ,
                        ly - 1,
                        ctrlWorldPos,
                        expectedFacing,
                        lookupPos);
            } else if (verifyAgainstWorld && kind == WorldPreviewRenderer.LayerCacheKind.BOTTOM_CAP) {
                adjPosYOverlay = computeAdjacentSliceOverlay(
                        grid,
                        machine,
                        snapshot,
                        originX,
                        targetGridY + 1,
                        originZ,
                        ly + 1,
                        ctrlWorldPos,
                        expectedFacing,
                        lookupPos);
            }
            overlayMesh = compileLayerSliceOverlay(
                    sliceOverlay, adjNegYOverlay, adjPosYOverlay, originX, targetGridY, originZ, generation);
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
                generation);
    }

    @Nullable
    private static byte[] computeAdjacentSliceOverlay(
            @Nonnull PreviewVoxelGrid grid,
            @Nullable MachineDefinition machine,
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
                originZ >> PreviewSubChunk.SECTION_SHIFT);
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
                BlockMatcher primary = grid.getPrimaryBlockInformationAtGridPos(gx, adjGridY, gz, lookupPos);
                List<BlockMatcher> modifiers = grid.getModifierReplacementsAtGridPos(gx, adjGridY, gz, lookupPos);
                boolean isCtrl =
                        (gx == ctrlWorldPos.getX() && adjGridY == ctrlWorldPos.getY() && gz == ctrlWorldPos.getZ());
                BlockMatchStatus st = classifyBlock(
                        primary,
                        modifiers,
                        worldState,
                        snapshot.getNeighborTileNbt(lx, lz),
                        snapshot.getNeighborAdvancedCheckResult(lx, lz),
                        isCtrl,
                        machine,
                        expectedFacing);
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

    @Nonnull
    public static SectionMeshData.HighlightMeshData compileLayerSliceOverlay(
            @Nonnull byte[] sliceOverlay,
            @Nullable byte[] adjNegYOverlay,
            @Nullable byte[] adjPosYOverlay,
            int originX,
            int targetGridY,
            int originZ,
            int generation) {
        BufferBuilder[] pair = PreviewMeshBuffers.overlayBuilders();
        BufferBuilder quadBuf = PreviewMeshBuffers.acquireOverlayBuilder(pair, 0, GL11.GL_QUADS);
        BufferBuilder lineBuf = PreviewMeshBuffers.acquireOverlayBuilder(pair, 1, GL11.GL_LINES);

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
                boolean sameNegX = lx > 0 && sliceOverlay[(lz << 4) | (lx - 1)] == st;
                boolean samePosX = lx < 15 && sliceOverlay[(lz << 4) | (lx + 1)] == st;
                boolean sameNegZ = lz > 0 && sliceOverlay[((lz - 1) << 4) | lx] == st;
                boolean samePosZ = lz < 15 && sliceOverlay[((lz + 1) << 4) | lx] == st;
                boolean sameNegY = adjNegYOverlay != null && adjNegYOverlay[key] == st;
                boolean samePosY = adjPosYOverlay != null && adjPosYOverlay[key] == st;

                if (sameNegX && samePosX && sameNegY && samePosY && sameNegZ && samePosZ) {
                    continue;
                }

                overlayQuads += emitErrorOverlayFaces(
                        quadBuf,
                        originX + lx,
                        targetGridY,
                        originZ + lz,
                        st,
                        sameNegX,
                        samePosX,
                        sameNegY,
                        samePosY,
                        sameNegZ,
                        samePosZ);
                if (overlayLines < MAX_OVERLAY_LINES) {
                    overlayLines += emitErrorOverlayEdgesForSlice(
                            lineBuf,
                            originX + lx,
                            targetGridY,
                            originZ + lz,
                            st,
                            sameNegX,
                            samePosX,
                            sameNegY,
                            samePosY,
                            sameNegZ,
                            samePosZ);
                }
            }
        }
        return PreviewMeshBuffers.finishOverlayMesh(pair, errorBlocks, overlayTruncated, generation);
    }

    public static void scaleTranslucentVertexAlpha(@Nonnull SectionMeshData meshData, float ghostAlpha) {
        PreviewMeshBuffers.scaleTranslucentVertexAlpha(meshData, ghostAlpha);
    }

    @Nonnull
    public static SectionMeshData.HighlightMeshData compileErrorOverlayFromStatusGrid(
            @Nonnull byte[] statusGrid, int originX, int originY, int originZ, int generation) {
        BufferBuilder[] pair = PreviewMeshBuffers.overlayBuilders();
        BufferBuilder quadBuf = PreviewMeshBuffers.acquireOverlayBuilder(pair, 0, GL11.GL_QUADS);
        BufferBuilder lineBuf = PreviewMeshBuffers.acquireOverlayBuilder(pair, 1, GL11.GL_LINES);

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

            boolean sameNegX = lx > 0 && statusGrid[PreviewSubChunk.localIndex(lx - 1, ly, lz)] == st;
            boolean samePosX = lx < 15 && statusGrid[PreviewSubChunk.localIndex(lx + 1, ly, lz)] == st;
            boolean sameNegY = ly > 0 && statusGrid[PreviewSubChunk.localIndex(lx, ly - 1, lz)] == st;
            boolean samePosY = ly < 15 && statusGrid[PreviewSubChunk.localIndex(lx, ly + 1, lz)] == st;
            boolean sameNegZ = lz > 0 && statusGrid[PreviewSubChunk.localIndex(lx, ly, lz - 1)] == st;
            boolean samePosZ = lz < 15 && statusGrid[PreviewSubChunk.localIndex(lx, ly, lz + 1)] == st;

            if (sameNegX && samePosX && sameNegY && samePosY && sameNegZ && samePosZ) {
                continue;
            }

            int gx = originX + lx;
            int gy = originY + ly;
            int gz = originZ + lz;

            quadCount += emitErrorOverlayFaces(
                    quadBuf, gx, gy, gz, st, sameNegX, samePosX, sameNegY, samePosY, sameNegZ, samePosZ);

            if (lineCount < MAX_OVERLAY_LINES) {
                lineCount += emitErrorOverlayEdges(
                        lineBuf,
                        statusGrid,
                        lx,
                        ly,
                        lz,
                        gx,
                        gy,
                        gz,
                        st,
                        sameNegX,
                        samePosX,
                        sameNegY,
                        samePosY,
                        sameNegZ,
                        samePosZ);
            }
        }

        return PreviewMeshBuffers.finishOverlayMesh(pair, errorBlocks, truncated, generation);
    }

    private static int emitErrorOverlayFaces(
            BufferBuilder buf,
            int gx,
            int gy,
            int gz,
            byte status,
            boolean sameNegX,
            boolean samePosX,
            boolean sameNegY,
            boolean samePosY,
            boolean sameNegZ,
            boolean samePosZ) {
        return PreviewMeshBuffers.emitBoxFaces(
                buf,
                gx,
                gy,
                gz,
                OVERLAY_EXPAND,
                !sameNegX,
                !samePosX,
                !sameNegY,
                !samePosY,
                !sameNegZ,
                !samePosZ,
                FILL_R[status],
                FILL_G[status],
                FILL_B[status],
                FILL_ALPHA,
                0.84f,
                0.92f,
                0.72f);
    }

    private static boolean hasSameStatus(byte[] grid, int lx, int ly, int lz, byte st) {
        if (lx < 0 || lx > 15 || ly < 0 || ly > 15 || lz < 0 || lz > 15) {
            return false;
        }
        return grid[PreviewSubChunk.localIndex(lx, ly, lz)] == st;
    }

    private static int emitErrorOverlayEdges(
            BufferBuilder buf,
            byte[] grid,
            int lx,
            int ly,
            int lz,
            int gx,
            int gy,
            int gz,
            byte status,
            boolean sameNegX,
            boolean samePosX,
            boolean sameNegY,
            boolean samePosY,
            boolean sameNegZ,
            boolean samePosZ) {
        final float r = Math.min(1.0f, FILL_R[status] + 0.15f);
        final float g = Math.min(1.0f, FILL_G[status] + 0.15f);
        final float b = Math.min(1.0f, FILL_B[status] + 0.15f);
        final float a = LINE_ALPHA;

        final double e = OVERLAY_EXPAND + 0.001;
        final double x0 = gx - e, y0 = gy - e, z0 = gz - e;
        final double x1 = gx + 1.0 + e, y1 = gy + 1.0 + e, z1 = gz + 1.0 + e;
        int count = 0;

        if (!samePosY) {
            if (!sameNegX || hasSameStatus(grid, lx - 1, ly + 1, lz, status)) {
                emitEdge(buf, x0, y1, z0, x0, y1, z1, r, g, b, a);
                count++;
            }
            if (!samePosX || hasSameStatus(grid, lx + 1, ly + 1, lz, status)) {
                emitEdge(buf, x1, y1, z0, x1, y1, z1, r, g, b, a);
                count++;
            }
            if (!sameNegZ || hasSameStatus(grid, lx, ly + 1, lz - 1, status)) {
                emitEdge(buf, x0, y1, z0, x1, y1, z0, r, g, b, a);
                count++;
            }
            if (!samePosZ || hasSameStatus(grid, lx, ly + 1, lz + 1, status)) {
                emitEdge(buf, x0, y1, z1, x1, y1, z1, r, g, b, a);
                count++;
            }
        }
        if (!sameNegY) {
            if (!sameNegX || hasSameStatus(grid, lx - 1, ly - 1, lz, status)) {
                emitEdge(buf, x0, y0, z0, x0, y0, z1, r, g, b, a);
                count++;
            }
            if (!samePosX || hasSameStatus(grid, lx + 1, ly - 1, lz, status)) {
                emitEdge(buf, x1, y0, z0, x1, y0, z1, r, g, b, a);
                count++;
            }
            if (!sameNegZ || hasSameStatus(grid, lx, ly - 1, lz - 1, status)) {
                emitEdge(buf, x0, y0, z0, x1, y0, z0, r, g, b, a);
                count++;
            }
            if (!samePosZ || hasSameStatus(grid, lx, ly - 1, lz + 1, status)) {
                emitEdge(buf, x0, y0, z1, x1, y0, z1, r, g, b, a);
                count++;
            }
        }
        if (!sameNegX) {
            if (!sameNegZ || hasSameStatus(grid, lx - 1, ly, lz - 1, status)) {
                emitEdge(buf, x0, y0, z0, x0, y1, z0, r, g, b, a);
                count++;
            }
            if (!samePosZ || hasSameStatus(grid, lx - 1, ly, lz + 1, status)) {
                emitEdge(buf, x0, y0, z1, x0, y1, z1, r, g, b, a);
                count++;
            }
        }
        if (!samePosX) {
            if (!sameNegZ || hasSameStatus(grid, lx + 1, ly, lz - 1, status)) {
                emitEdge(buf, x1, y0, z0, x1, y1, z0, r, g, b, a);
                count++;
            }
            if (!samePosZ || hasSameStatus(grid, lx + 1, ly, lz + 1, status)) {
                emitEdge(buf, x1, y0, z1, x1, y1, z1, r, g, b, a);
                count++;
            }
        }
        return count;
    }

    private static int emitErrorOverlayEdgesForSlice(
            BufferBuilder buf,
            int gx,
            int gy,
            int gz,
            byte status,
            boolean sameNegX,
            boolean samePosX,
            boolean sameNegY,
            boolean samePosY,
            boolean sameNegZ,
            boolean samePosZ) {
        final float r = Math.min(1.0f, FILL_R[status] + 0.15f);
        final float g = Math.min(1.0f, FILL_G[status] + 0.15f);
        final float b = Math.min(1.0f, FILL_B[status] + 0.15f);
        final float a = LINE_ALPHA;

        final double e = OVERLAY_EXPAND + 0.001;
        final double x0 = gx - e, y0 = gy - e, z0 = gz - e;
        final double x1 = gx + 1.0 + e, y1 = gy + 1.0 + e, z1 = gz + 1.0 + e;
        int count = 0;

        if (!samePosY) {
            if (!sameNegX) {
                emitEdge(buf, x0, y1, z0, x0, y1, z1, r, g, b, a);
                count++;
            }
            if (!samePosX) {
                emitEdge(buf, x1, y1, z0, x1, y1, z1, r, g, b, a);
                count++;
            }
            if (!sameNegZ) {
                emitEdge(buf, x0, y1, z0, x1, y1, z0, r, g, b, a);
                count++;
            }
            if (!samePosZ) {
                emitEdge(buf, x0, y1, z1, x1, y1, z1, r, g, b, a);
                count++;
            }
        }
        if (!sameNegY) {
            if (!sameNegX) {
                emitEdge(buf, x0, y0, z0, x0, y0, z1, r, g, b, a);
                count++;
            }
            if (!samePosX) {
                emitEdge(buf, x1, y0, z0, x1, y0, z1, r, g, b, a);
                count++;
            }
            if (!sameNegZ) {
                emitEdge(buf, x0, y0, z0, x1, y0, z0, r, g, b, a);
                count++;
            }
            if (!samePosZ) {
                emitEdge(buf, x0, y0, z1, x1, y0, z1, r, g, b, a);
                count++;
            }
        }
        if (!sameNegX && !sameNegZ) {
            emitEdge(buf, x0, y0, z0, x0, y1, z0, r, g, b, a);
            count++;
        }
        if (!samePosX && !sameNegZ) {
            emitEdge(buf, x1, y0, z0, x1, y1, z0, r, g, b, a);
            count++;
        }
        if (!samePosX && !samePosZ) {
            emitEdge(buf, x1, y0, z1, x1, y1, z1, r, g, b, a);
            count++;
        }
        if (!sameNegX && !samePosZ) {
            emitEdge(buf, x0, y0, z1, x0, y1, z1, r, g, b, a);
            count++;
        }
        return count;
    }

    private static void emitEdge(
            BufferBuilder buf,
            double x0,
            double y0,
            double z0,
            double x1,
            double y1,
            double z1,
            float r,
            float g,
            float b,
            float a) {
        PreviewMeshBuffers.emitEdge(buf, x0, y0, z0, x1, y1, z1, r, g, b, a);
    }

    private static boolean isOccludedByPreviewOrWorld(
            PreviewVoxelGrid grid,
            PreviewSubChunk sec,
            WorldChunkSnapshot snapshot,
            boolean verifyAgainstWorld,
            int lx,
            int ly,
            int lz,
            int gx,
            int gy,
            int gz) {
        return isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx - 1, ly, lz, gx - 1, gy, gz)
                && isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx + 1, ly, lz, gx + 1, gy, gz)
                && isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx, ly - 1, lz, gx, gy - 1, gz)
                && isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx, ly + 1, lz, gx, gy + 1, gz)
                && isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx, ly, lz - 1, gx, gy, gz - 1)
                && isNeighborOccluding(grid, sec, snapshot, verifyAgainstWorld, lx, ly, lz + 1, gx, gy, gz + 1);
    }

    private static boolean isNeighborOccluding(
            PreviewVoxelGrid grid,
            PreviewSubChunk sec,
            WorldChunkSnapshot snapshot,
            boolean verifyAgainstWorld,
            int nlx,
            int nly,
            int nlz,
            int ngx,
            int ngy,
            int ngz) {
        if (verifyAgainstWorld && snapshot.isOpaque(nlx, nly, nlz)) {
            return true;
        }
        boolean previewOpaque;
        if (nlx >= 0 && nlx <= 15 && nly >= 0 && nly <= 15 && nlz >= 0 && nlz <= 15) {
            previewOpaque = sec.isOpaque(nlx, nly, nlz);
        } else {
            previewOpaque = grid.isOpaque(ngx, ngy, ngz);
        }
        if (!previewOpaque) {
            return false;
        }
        if (!verifyAgainstWorld) {
            return true;
        }
        return snapshot.isUnloaded(nlx, nly, nlz) || snapshot.isAirOrReplaceable(nlx, nly, nlz);
    }
}
