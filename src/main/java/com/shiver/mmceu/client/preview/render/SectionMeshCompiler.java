package com.shiver.mmceu.client.preview.render;

import com.shiver.mmceu.client.preview.data.PreviewBlockAccess;
import com.shiver.mmceu.client.preview.data.PreviewMaterials;
import com.shiver.mmceu.client.preview.data.PreviewSubChunk;
import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.machine.TileController;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;
import org.lwjgl.opengl.GL11;

public final class SectionMeshCompiler {

    private static final int LAYER_COUNT = PreviewMeshBuffers.LAYERS.length;
    private static final int MAX_HIGHLIGHT_QUADS = 200_000;
    private static final int MAX_HIGHLIGHT_LINES = 240_000;

    private SectionMeshCompiler() {}

    public static void clearStateCaches() {
        PreviewMeshBuffers.clearStateCaches();
    }

    public static byte getLayerMask(@Nonnull IBlockState state) {
        return PreviewMeshBuffers.getLayerMask(state);
    }

    @Nullable
    public static SectionMeshData compileSection(
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewBlockAccess blockAccess,
            int sectionGridIndex,
            int generation,
            @Nonnull AtomicInteger activeGeneration) {
        if (PreviewMeshBuffers.isCancelled(generation, activeGeneration)) {
            return null;
        }
        PreviewSubChunk section = grid.getSectionByGridIndex(sectionGridIndex);
        if (section == null || (section.isEmpty() && section.getTileRecordCount() == 0)) {
            return SectionMeshData.empty(sectionGridIndex, generation);
        }

        List<BlockPos> tesrPositions = collectSectionTesrs(section);

        if (grid.isSectionCompletelyOccluded(section.secX, section.secY, section.secZ)) {
            if (tesrPositions.isEmpty()) {
                return SectionMeshData.empty(sectionGridIndex, generation);
            }
            return new SectionMeshData(
                    sectionGridIndex,
                    generation,
                    new byte[LAYER_COUNT][],
                    new int[LAYER_COUNT],
                    tesrPositions,
                    Collections.emptyList());
        }

        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        BufferBuilder[] builders = PreviewMeshBuffers.blockBuilders();
        boolean[] activeLayers = new boolean[LAYER_COUNT];
        int[] savedVerts = new int[LAYER_COUNT];
        List<BlockPos> fallbacks = null;
        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
        BlockRenderLayer prevLayer = MinecraftForgeClient.getRenderLayer();

        final int originX = section.originX;
        final int originY = section.originY;
        final int originZ = section.originZ;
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
                    int wx = originX + lx;
                    int wy = originY + ly;
                    int wz = originZ + lz;

                    if (section.isOpaqueByIndex(idx) && isSurroundedByOpaque(grid, section, lx, ly, lz, wx, wy, wz)) {
                        continue;
                    }

                    IBlockState state = section.getBlockStateByIndex(idx);
                    if (state.getBlock() == Blocks.AIR) {
                        continue;
                    }

                    mutablePos.setPos(wx, wy, wz);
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

        return PreviewMeshBuffers.finishToMeshData(
                sectionGridIndex,
                generation,
                builders,
                activeLayers,
                tesrPositions,
                fallbacks == null ? Collections.emptyList() : fallbacks);
    }

    @Nullable
    public static SectionMeshData compileSingleLayer(
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewBlockAccess filteredAccess,
            int targetWorldY,
            int generation,
            @Nonnull AtomicInteger activeGeneration,
            int subGeneration,
            @Nullable AtomicInteger activeSubGeneration) {
        if (PreviewMeshBuffers.isCancelled(generation, activeGeneration, subGeneration, activeSubGeneration)) {
            return null;
        }
        int sy = targetWorldY >> PreviewSubChunk.SECTION_SHIFT;
        int ly = targetWorldY & PreviewSubChunk.SECTION_MASK;
        if (sy < grid.getSecMinY() || sy >= grid.getSecMinY() + grid.getSecSizeY()) {
            return SectionMeshData.empty(targetWorldY, generation);
        }

        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        BufferBuilder[] builders = PreviewMeshBuffers.blockBuilders();
        boolean[] activeLayers = new boolean[LAYER_COUNT];
        int[] savedVerts = new int[LAYER_COUNT];
        List<BlockPos> tesrPositions = null;
        List<BlockPos> fallbacks = null;
        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
        BlockRenderLayer prevLayer = MinecraftForgeClient.getRenderLayer();

        int startWord = ly << 2;
        int endWord = startWord + 4;
        int checked = 0;

        try {
            int secMinX = grid.getSecMinX();
            int secMaxX = secMinX + grid.getSecSizeX();
            int secMinZ = grid.getSecMinZ();
            int secMaxZ = secMinZ + grid.getSecSizeZ();

            for (int sz = secMinZ; sz < secMaxZ; sz++) {
                for (int sx = secMinX; sx < secMaxX; sx++) {
                    PreviewSubChunk section = grid.getSection(sx, sy, sz);
                    if (section == null || !section.hasAnyBlockInLocalY(ly)) {
                        continue;
                    }

                    Int2ObjectOpenHashMap<PreviewSubChunk.TileRecord> tiles = section.getTileRecords();
                    if (tiles != null && !tiles.isEmpty()) {
                        for (Int2ObjectMap.Entry<PreviewSubChunk.TileRecord> entry : tiles.int2ObjectEntrySet()) {
                            int idx = entry.getIntKey();
                            if (PreviewSubChunk.localY(idx) != ly) {
                                continue;
                            }
                            PreviewSubChunk.TileRecord rec = entry.getValue();
                            TileEntity te = rec.getTileEntity();
                            if (te != null && !(te instanceof TileController) && PreviewMeshBuffers.hasTesrSafe(te)) {
                                if (tesrPositions == null) {
                                    tesrPositions = new ArrayList<>(4);
                                }
                                tesrPositions.add(new BlockPos(
                                        section.originX + PreviewSubChunk.localX(idx),
                                        targetWorldY,
                                        section.originZ + PreviewSubChunk.localZ(idx)));
                            }
                        }
                    }

                    int originX = section.originX;
                    int originZ = section.originZ;
                    for (int wordIdx = startWord; wordIdx < endWord; wordIdx++) {
                        long mask = section.getNonEmptyMaskWord(wordIdx);
                        if (mask == 0L) {
                            continue;
                        }
                        int baseIdx = wordIdx << 6;
                        while (mask != 0L) {
                            int bit = Long.numberOfTrailingZeros(mask);
                            mask &= (mask - 1L);

                            if ((++checked & 63) == 0
                                    && PreviewMeshBuffers.isCancelled(
                                            generation, activeGeneration, subGeneration, activeSubGeneration)) {
                                PreviewMeshBuffers.abortBuilders(builders, activeLayers);
                                return null;
                            }

                            int idx = baseIdx + bit;
                            IBlockState state = section.getBlockStateByIndex(idx);
                            if (state.getBlock() == Blocks.AIR) {
                                continue;
                            }
                            mutablePos.setPos(
                                    originX + PreviewSubChunk.localX(idx),
                                    targetWorldY,
                                    originZ + PreviewSubChunk.localZ(idx));
                            if (!PreviewMeshBuffers.emitBlock(
                                    dispatcher,
                                    filteredAccess,
                                    state,
                                    mutablePos,
                                    builders,
                                    activeLayers,
                                    savedVerts)) {
                                if (fallbacks == null) {
                                    fallbacks = new ArrayList<>(4);
                                }
                                fallbacks.add(mutablePos.toImmutable());
                            }
                        }
                    }
                }
            }
        } finally {
            ForgeHooksClient.setRenderLayer(prevLayer);
        }

        if (PreviewMeshBuffers.isCancelled(generation, activeGeneration, subGeneration, activeSubGeneration)) {
            PreviewMeshBuffers.abortBuilders(builders, activeLayers);
            return null;
        }

        return PreviewMeshBuffers.finishToMeshData(
                targetWorldY,
                generation,
                builders,
                activeLayers,
                tesrPositions == null ? Collections.emptyList() : tesrPositions,
                fallbacks == null ? Collections.emptyList() : fallbacks);
    }

    @Nonnull
    public static SectionMeshData compileFallbackBatchMainThread(
            @Nonnull PreviewBlockAccess blockAccess, @Nonnull Collection<BlockPos> positions, int generation) {
        if (positions.isEmpty()) {
            return SectionMeshData.empty(-1, generation);
        }
        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        BufferBuilder[] builders = PreviewMeshBuffers.blockBuilders();
        boolean[] activeLayers = new boolean[LAYER_COUNT];
        BlockRenderLayer prevLayer = MinecraftForgeClient.getRenderLayer();

        try {
            for (BlockPos pos : positions) {
                IBlockState state = blockAccess.getBlockState(pos);
                if (state.getBlock() == Blocks.AIR) {
                    continue;
                }
                PreviewMeshBuffers.emitBlockWithWorldFallback(
                        dispatcher, blockAccess, state, pos, builders, activeLayers);
            }
        } finally {
            ForgeHooksClient.setRenderLayer(prevLayer);
        }

        return PreviewMeshBuffers.finishToMeshData(
                -1, generation, builders, activeLayers, Collections.emptyList(), Collections.emptyList());
    }

    @Nonnull
    public static SectionMeshData.HighlightMeshData compileMaterialHighlight(
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewMaterials.ItemStackKey targetMaterial,
            int minVisibleY,
            int maxVisibleY,
            float r,
            float g,
            float b,
            float a) {
        return compileMaterialHighlight(grid, targetMaterial, null, minVisibleY, maxVisibleY, r, g, b, a);
    }

    @Nonnull
    public static SectionMeshData.HighlightMeshData compileMaterialHighlight(
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewMaterials.ItemStackKey targetMaterial,
            @Nullable java.util.Set<IBlockState> exactTargetStates,
            int minVisibleY,
            int maxVisibleY,
            float r,
            float g,
            float b,
            float a) {
        SectionMeshData.HighlightMeshData res = compileMaterialHighlight(
                grid, targetMaterial, exactTargetStates, minVisibleY, maxVisibleY, r, g, b, a, 0, null, 0, null);
        return res == null ? SectionMeshData.HighlightMeshData.empty() : res;
    }

    @Nullable
    public static SectionMeshData.HighlightMeshData compileMaterialHighlight(
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewMaterials.ItemStackKey targetMaterial,
            @Nullable java.util.Set<IBlockState> exactTargetStates,
            int minVisibleY,
            int maxVisibleY,
            float r,
            float g,
            float b,
            float a,
            int sceneGen,
            @Nullable AtomicInteger activeSceneGen,
            int highlightGen,
            @Nullable AtomicInteger activeHighlightGen) {
        if (PreviewMeshBuffers.isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
            return null;
        }
        BufferBuilder[] pair = PreviewMeshBuffers.overlayBuilders();
        BufferBuilder quadBuf = PreviewMeshBuffers.acquireOverlayBuilder(pair, 0, GL11.GL_QUADS);
        BufferBuilder lineBuf = PreviewMeshBuffers.acquireOverlayBuilder(pair, 1, GL11.GL_LINES);

        float lr = Math.min(1.0f, r + 0.30f);
        float lg = Math.min(1.0f, g + 0.15f);
        float lb = Math.min(1.0f, b + 0.10f);
        float la = 1.0f;

        int quadCount = 0;
        int lineCount = 0;
        int matchedBlocks = 0;
        boolean truncated = false;
        int checked = 0;

        int[] nonEmpty = grid.getNonEmptySectionIndices();
        boolean[][] sectionPaletteMatches = new boolean[grid.getSectionSlotCount()][];
        for (int gridIdx : nonEmpty) {
            if ((++checked & 31) == 0
                    && PreviewMeshBuffers.isCancelledOptional(
                            sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
                PreviewMeshBuffers.abortOverlayBuilders(pair);
                return null;
            }
            PreviewSubChunk section = grid.getSectionByGridIndex(gridIdx);
            if (section == null || section.originY + 15 < minVisibleY || section.originY > maxVisibleY) {
                continue;
            }
            int paletteSize = section.getPaletteSize();
            boolean[] matches = null;
            for (int p = 1; p < paletteSize; p++) {
                IBlockState state = section.getPaletteState(p);
                boolean hit = exactTargetStates != null && exactTargetStates.contains(state);
                if (!hit) {
                    ItemStack stack = PreviewMaterials.stack(state);
                    hit = !stack.isEmpty() && targetMaterial.equals(new PreviewMaterials.ItemStackKey(stack));
                }
                if (hit) {
                    if (matches == null) {
                        matches = new boolean[paletteSize];
                    }
                    matches[p] = true;
                }
            }
            sectionPaletteMatches[gridIdx] = matches;
        }

        for (int gridIdx : nonEmpty) {
            boolean[] paletteMatches = sectionPaletteMatches[gridIdx];
            if (paletteMatches == null) {
                continue;
            }
            PreviewSubChunk section = grid.getSectionByGridIndex(gridIdx);
            if (section == null) {
                continue;
            }

            int originX = section.originX;
            int originY = section.originY;
            int originZ = section.originZ;

            for (int wordIdx = 0; wordIdx < 64; wordIdx++) {
                long mask = section.getNonEmptyMaskWord(wordIdx);
                if (mask == 0L) {
                    continue;
                }
                int baseIdx = wordIdx << 6;
                while (mask != 0L) {
                    int bit = Long.numberOfTrailingZeros(mask);
                    mask &= (mask - 1L);
                    if ((++checked & 127) == 0
                            && PreviewMeshBuffers.isCancelledOptional(
                                    sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
                        PreviewMeshBuffers.abortOverlayBuilders(pair);
                        return null;
                    }
                    int idx = baseIdx + bit;
                    int pid = section.getPaletteId(idx);
                    if (!paletteMatches[pid]) {
                        continue;
                    }
                    int wy = originY + PreviewSubChunk.localY(idx);
                    if (wy < minVisibleY || wy > maxVisibleY) {
                        continue;
                    }
                    matchedBlocks++;
                    if (quadCount >= MAX_HIGHLIGHT_QUADS) {
                        truncated = true;
                        continue;
                    }
                    int wx = originX + PreviewSubChunk.localX(idx);
                    int wz = originZ + PreviewSubChunk.localZ(idx);
                    quadCount += PreviewMeshBuffers.emitBoxFaces(
                            quadBuf,
                            wx,
                            wy,
                            wz,
                            0.004,
                            !grid.isOpaque(wx - 1, wy, wz),
                            !grid.isOpaque(wx + 1, wy, wz),
                            wy - 1 < minVisibleY || !grid.isOpaque(wx, wy - 1, wz),
                            wy + 1 > maxVisibleY || !grid.isOpaque(wx, wy + 1, wz),
                            !grid.isOpaque(wx, wy, wz - 1),
                            !grid.isOpaque(wx, wy, wz + 1),
                            r,
                            g,
                            b,
                            a,
                            0.80f,
                            0.90f,
                            0.68f);
                    if (lineCount < MAX_HIGHLIGHT_LINES) {
                        lineCount += emitExposedBoundaryEdges(
                                lineBuf,
                                grid,
                                sectionPaletteMatches,
                                wx,
                                wy,
                                wz,
                                minVisibleY,
                                maxVisibleY,
                                lr,
                                lg,
                                lb,
                                la);
                    }
                }
            }
        }

        if (PreviewMeshBuffers.isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
            PreviewMeshBuffers.abortOverlayBuilders(pair);
            return null;
        }

        return PreviewMeshBuffers.finishOverlayMesh(pair, matchedBlocks, truncated, highlightGen);
    }

    @Nonnull
    public static SectionMeshData.HighlightMeshData compilePositionHighlight(
            @Nonnull Collection<BlockPos> worldPositions,
            int minVisibleY,
            int maxVisibleY,
            float r,
            float g,
            float b,
            float a) {
        SectionMeshData.HighlightMeshData res =
                compilePositionHighlight(worldPositions, minVisibleY, maxVisibleY, r, g, b, a, 0, null, 0, null);
        return res == null ? SectionMeshData.HighlightMeshData.empty() : res;
    }

    @Nullable
    public static SectionMeshData.HighlightMeshData compilePositionHighlight(
            @Nonnull Collection<BlockPos> worldPositions,
            int minVisibleY,
            int maxVisibleY,
            float r,
            float g,
            float b,
            float a,
            int sceneGen,
            @Nullable AtomicInteger activeSceneGen,
            int highlightGen,
            @Nullable AtomicInteger activeHighlightGen) {
        if (PreviewMeshBuffers.isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
            return null;
        }
        if (worldPositions.isEmpty()) {
            return SectionMeshData.HighlightMeshData.empty(highlightGen);
        }
        BufferBuilder[] pair = PreviewMeshBuffers.overlayBuilders();
        BufferBuilder quadBuf = PreviewMeshBuffers.acquireOverlayBuilder(pair, 0, GL11.GL_QUADS);
        BufferBuilder lineBuf = PreviewMeshBuffers.acquireOverlayBuilder(pair, 1, GL11.GL_LINES);

        float lr = Math.min(1.0f, r + 0.35f);
        float lg = Math.min(1.0f, g + 0.10f);
        float lb = Math.min(1.0f, b + 0.20f);
        float la = 1.0f;

        int quadCount = 0;
        int lineCount = 0;
        int matched = 0;
        boolean truncated = false;
        int checked = 0;
        for (BlockPos pos : worldPositions) {
            if ((++checked & 127) == 0
                    && PreviewMeshBuffers.isCancelledOptional(
                            sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
                PreviewMeshBuffers.abortOverlayBuilders(pair);
                return null;
            }
            int wy = pos.getY();
            if (wy < minVisibleY || wy > maxVisibleY) {
                continue;
            }
            matched++;
            if (quadCount >= MAX_HIGHLIGHT_QUADS) {
                truncated = true;
                continue;
            }
            PreviewMeshBuffers.emitBoxFaces(
                    quadBuf,
                    pos.getX(),
                    wy,
                    pos.getZ(),
                    0.005,
                    true,
                    true,
                    true,
                    true,
                    true,
                    true,
                    r,
                    g,
                    b,
                    a,
                    0.80f,
                    0.90f,
                    0.68f);
            quadCount += 6;
            if (lineCount < MAX_HIGHLIGHT_LINES) {
                PreviewMeshBuffers.emitBoxWireframeEdges(lineBuf, pos.getX(), wy, pos.getZ(), 0.008, lr, lg, lb, la);
                lineCount += 12;
            }
        }

        if (PreviewMeshBuffers.isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
            PreviewMeshBuffers.abortOverlayBuilders(pair);
            return null;
        }

        return PreviewMeshBuffers.finishOverlayMesh(pair, matched, truncated, highlightGen);
    }

    private static boolean isVoxelMaterialMatch(
            PreviewVoxelGrid grid,
            boolean[][] sectionPaletteMatches,
            int wx,
            int wy,
            int wz,
            int minVisibleY,
            int maxVisibleY) {
        if (wy < minVisibleY || wy > maxVisibleY) {
            return false;
        }
        int gridIdx = grid.sectionGridIndex(
                wx >> PreviewSubChunk.SECTION_SHIFT,
                wy >> PreviewSubChunk.SECTION_SHIFT,
                wz >> PreviewSubChunk.SECTION_SHIFT);
        if (gridIdx < 0 || gridIdx >= sectionPaletteMatches.length) {
            return false;
        }
        boolean[] matches = sectionPaletteMatches[gridIdx];
        if (matches == null) {
            return false;
        }
        PreviewSubChunk sec = grid.getSectionByGridIndex(gridIdx);
        if (sec == null) {
            return false;
        }
        int idx = PreviewSubChunk.localIndex(
                wx & PreviewSubChunk.SECTION_MASK,
                wy & PreviewSubChunk.SECTION_MASK,
                wz & PreviewSubChunk.SECTION_MASK);
        return matches[sec.getPaletteId(idx)];
    }

    private static int emitExposedBoundaryEdges(
            BufferBuilder buf,
            PreviewVoxelGrid grid,
            boolean[][] matches,
            int wx,
            int wy,
            int wz,
            int minY,
            int maxY,
            float r,
            float g,
            float b,
            float a) {
        final double e = 0.008;
        final double x0 = wx - e, y0 = wy - e, z0 = wz - e;
        final double x1 = wx + 1.0 + e, y1 = wy + 1.0 + e, z1 = wz + 1.0 + e;
        int count = 0;

        if (wy + 1 > maxY || !grid.isOpaque(wx, wy + 1, wz)) {
            if (!isVoxelMaterialMatch(grid, matches, wx - 1, wy, wz, minY, maxY) || grid.isOpaque(wx - 1, wy + 1, wz)) {
                emitEdge(buf, x0, y1, z0, x0, y1, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx + 1, wy, wz, minY, maxY) || grid.isOpaque(wx + 1, wy + 1, wz)) {
                emitEdge(buf, x1, y1, z0, x1, y1, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz - 1, minY, maxY) || grid.isOpaque(wx, wy + 1, wz - 1)) {
                emitEdge(buf, x0, y1, z0, x1, y1, z0, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz + 1, minY, maxY) || grid.isOpaque(wx, wy + 1, wz + 1)) {
                emitEdge(buf, x0, y1, z1, x1, y1, z1, r, g, b, a);
                count++;
            }
        }
        if (wy - 1 < minY || !grid.isOpaque(wx, wy - 1, wz)) {
            if (!isVoxelMaterialMatch(grid, matches, wx - 1, wy, wz, minY, maxY) || grid.isOpaque(wx - 1, wy - 1, wz)) {
                emitEdge(buf, x0, y0, z0, x0, y0, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx + 1, wy, wz, minY, maxY) || grid.isOpaque(wx + 1, wy - 1, wz)) {
                emitEdge(buf, x1, y0, z0, x1, y0, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz - 1, minY, maxY) || grid.isOpaque(wx, wy - 1, wz - 1)) {
                emitEdge(buf, x0, y0, z0, x1, y0, z0, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz + 1, minY, maxY) || grid.isOpaque(wx, wy - 1, wz + 1)) {
                emitEdge(buf, x0, y0, z1, x1, y0, z1, r, g, b, a);
                count++;
            }
        }
        if (!grid.isOpaque(wx - 1, wy, wz)) {
            if (!isVoxelMaterialMatch(grid, matches, wx, wy - 1, wz, minY, maxY) || grid.isOpaque(wx - 1, wy - 1, wz)) {
                emitEdge(buf, x0, y0, z0, x0, y0, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy + 1, wz, minY, maxY) || grid.isOpaque(wx - 1, wy + 1, wz)) {
                emitEdge(buf, x0, y1, z0, x0, y1, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz - 1, minY, maxY) || grid.isOpaque(wx - 1, wy, wz - 1)) {
                emitEdge(buf, x0, y0, z0, x0, y1, z0, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz + 1, minY, maxY) || grid.isOpaque(wx - 1, wy, wz + 1)) {
                emitEdge(buf, x0, y0, z1, x0, y1, z1, r, g, b, a);
                count++;
            }
        }
        if (!grid.isOpaque(wx + 1, wy, wz)) {
            if (!isVoxelMaterialMatch(grid, matches, wx, wy - 1, wz, minY, maxY) || grid.isOpaque(wx + 1, wy - 1, wz)) {
                emitEdge(buf, x1, y0, z0, x1, y0, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy + 1, wz, minY, maxY) || grid.isOpaque(wx + 1, wy + 1, wz)) {
                emitEdge(buf, x1, y1, z0, x1, y1, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz - 1, minY, maxY) || grid.isOpaque(wx + 1, wy, wz - 1)) {
                emitEdge(buf, x1, y0, z0, x1, y1, z0, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz + 1, minY, maxY) || grid.isOpaque(wx + 1, wy, wz + 1)) {
                emitEdge(buf, x1, y0, z1, x1, y1, z1, r, g, b, a);
                count++;
            }
        }
        if (!grid.isOpaque(wx, wy, wz - 1)) {
            if (!isVoxelMaterialMatch(grid, matches, wx - 1, wy, wz, minY, maxY) || grid.isOpaque(wx - 1, wy, wz - 1)) {
                emitEdge(buf, x0, y0, z0, x0, y1, z0, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx + 1, wy, wz, minY, maxY) || grid.isOpaque(wx + 1, wy, wz - 1)) {
                emitEdge(buf, x1, y0, z0, x1, y1, z0, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy - 1, wz, minY, maxY) || grid.isOpaque(wx, wy - 1, wz - 1)) {
                emitEdge(buf, x0, y0, z0, x1, y0, z0, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy + 1, wz, minY, maxY) || grid.isOpaque(wx, wy + 1, wz - 1)) {
                emitEdge(buf, x0, y1, z0, x1, y1, z0, r, g, b, a);
                count++;
            }
        }
        if (!grid.isOpaque(wx, wy, wz + 1)) {
            if (!isVoxelMaterialMatch(grid, matches, wx - 1, wy, wz, minY, maxY) || grid.isOpaque(wx - 1, wy, wz + 1)) {
                emitEdge(buf, x0, y0, z1, x0, y1, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx + 1, wy, wz, minY, maxY) || grid.isOpaque(wx + 1, wy, wz + 1)) {
                emitEdge(buf, x1, y0, z1, x1, y1, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy - 1, wz, minY, maxY) || grid.isOpaque(wx, wy - 1, wz + 1)) {
                emitEdge(buf, x0, y0, z1, x1, y0, z1, r, g, b, a);
                count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy + 1, wz, minY, maxY) || grid.isOpaque(wx, wy + 1, wz + 1)) {
                emitEdge(buf, x0, y1, z1, x1, y1, z1, r, g, b, a);
                count++;
            }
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

    private static boolean isSurroundedByOpaque(
            PreviewVoxelGrid grid, PreviewSubChunk sec, int lx, int ly, int lz, int wx, int wy, int wz) {
        if (lx > 0 && lx < 15 && ly > 0 && ly < 15 && lz > 0 && lz < 15) {
            return sec.isOpaque(lx - 1, ly, lz)
                    && sec.isOpaque(lx + 1, ly, lz)
                    && sec.isOpaque(lx, ly - 1, lz)
                    && sec.isOpaque(lx, ly + 1, lz)
                    && sec.isOpaque(lx, ly, lz - 1)
                    && sec.isOpaque(lx, ly, lz + 1);
        }
        return grid.areAllSixNeighborsOpaque(wx, wy, wz);
    }

    private static List<BlockPos> collectSectionTesrs(PreviewSubChunk section) {
        Int2ObjectOpenHashMap<PreviewSubChunk.TileRecord> tiles = section.getTileRecords();
        if (tiles == null || tiles.isEmpty()) {
            return Collections.emptyList();
        }
        List<BlockPos> result = null;
        for (Int2ObjectMap.Entry<PreviewSubChunk.TileRecord> entry : tiles.int2ObjectEntrySet()) {
            PreviewSubChunk.TileRecord record = entry.getValue();
            TileEntity te = record.getTileEntity();
            if (te == null || te instanceof TileController) {
                continue;
            }
            if (PreviewMeshBuffers.hasTesrSafe(te)) {
                if (result == null) {
                    result = new ArrayList<>(4);
                }
                int idx = entry.getIntKey();
                result.add(new BlockPos(
                        section.originX + PreviewSubChunk.localX(idx),
                        section.originY + PreviewSubChunk.localY(idx),
                        section.originZ + PreviewSubChunk.localZ(idx)));
            }
        }
        return result == null ? Collections.emptyList() : result;
    }
}
