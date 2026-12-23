package github.kasuminova.mmce.client.preview.render;

import github.kasuminova.mmce.common.util.MaterialAggregator;
import github.kasuminova.mmce.client.preview.data.PreviewBlockAccess;
import github.kasuminova.mmce.client.preview.data.PreviewSubChunk;
import github.kasuminova.mmce.client.preview.data.PreviewVoxelGrid;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import ink.ikx.mmce.common.utils.StackUtils;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Single-pass multi-layer mesh compiler for 16x16x16 sections, single Y-slices, build-up cap layers,
 * and batched exposed-face 3D highlights.
 */
public final class SectionMeshCompiler {

    private static final BlockRenderLayer[] LAYERS             = BlockRenderLayer.values();
    private static final int                BLOCK_VERTEX_BYTES = DefaultVertexFormats.BLOCK.getSize(); // 28
    private static final int                INIT_BUILDER_INTS  = 4096; // 16 KB
    private static final int                MAX_RETAINED_BYTES  = 4 * 1024 * 1024; // 4 MB cap per thread-local builder
    private static final int                MAX_HIGHLIGHT_QUADS = 200_000;
    private static final int                MAX_HIGHLIGHT_LINES = 240_000;

    private static final ConcurrentHashMap<IBlockState, Byte> LAYER_MASK_CACHE = new ConcurrentHashMap<>(512);

    private static final ThreadLocal<BufferBuilder[]> WORKER_BUILDERS    = ThreadLocal.withInitial(() -> new BufferBuilder[LAYERS.length]);
    private static final ThreadLocal<BufferBuilder[]> HIGHLIGHT_BUILDERS = ThreadLocal.withInitial(() -> new BufferBuilder[2]);

    private SectionMeshCompiler() {
    }

    public static void clearStateCaches() {
        LAYER_MASK_CACHE.clear();
    }

    public static byte getLayerMask(@Nonnull IBlockState state) {
        Byte cached = LAYER_MASK_CACHE.get(state);
        if (cached != null) {
            return cached;
        }
        Block block = state.getBlock();
        int mask = 0;
        for (int i = 0; i < LAYERS.length; i++) {
            try {
                if (block.canRenderInLayer(state, LAYERS[i])) {
                    mask |= (1 << i);
                }
            } catch (Throwable ignored) {
                if (i == 0) {
                    mask |= 1;
                }
            }
        }
        byte result = (byte) mask;
        LAYER_MASK_CACHE.put(state, result);
        return result;
    }

    /**
     * Compiles a full 16x16x16 {@link PreviewSubChunk} in a single voxel pass with two-level occlusion culling.
     *
     * @return compiled mesh data, or {@code null} if cancelled by generation mismatch.
     */
    @Nullable
    public static SectionMeshData compileSection(@Nonnull PreviewVoxelGrid grid,
                                                 @Nonnull PreviewBlockAccess blockAccess,
                                                 int sectionGridIndex,
                                                 int generation,
                                                 @Nonnull AtomicInteger activeGeneration) {
        if (isCancelled(generation, activeGeneration)) {
            return null;
        }
        PreviewSubChunk section = grid.getSectionByGridIndex(sectionGridIndex);
        if (section == null || (section.isEmpty() && section.getTileRecordCount() == 0)) {
            return SectionMeshData.empty(sectionGridIndex, generation);
        }

        List<BlockPos> tesrPositions = collectSectionTesrs(section);

        // Level-1 occlusion culling: entire 16x16x16 section surrounded by 6 fully opaque neighbor sections
        if (grid.isSectionCompletelyOccluded(section.secX, section.secY, section.secZ)) {
            if (tesrPositions.isEmpty()) {
                return SectionMeshData.empty(sectionGridIndex, generation);
            }
            return new SectionMeshData(
                sectionGridIndex,
                generation,
                new byte[LAYERS.length][],
                new int[LAYERS.length],
                tesrPositions,
                Collections.emptyList()
            );
        }

        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        BufferBuilder[] builders = WORKER_BUILDERS.get();
        boolean[] activeLayers = new boolean[LAYERS.length];
        int[] savedVerts = new int[LAYERS.length];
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

                    if ((++checked & 63) == 0 && isCancelled(generation, activeGeneration)) {
                        abortBuilders(builders, activeLayers);
                        return null;
                    }

                    int idx = baseIdx + bit;
                    int lx = PreviewSubChunk.localX(idx);
                    int ly = PreviewSubChunk.localY(idx);
                    int lz = PreviewSubChunk.localZ(idx);
                    int wx = originX + lx;
                    int wy = originY + ly;
                    int wz = originZ + lz;

                    // Level-2 six-neighbor occlusion culling for opaque cubes
                    if (section.isOpaqueByIndex(idx) && isSurroundedByOpaque(grid, section, lx, ly, lz, wx, wy, wz)) {
                        continue;
                    }

                    IBlockState state = section.getBlockStateByIndex(idx);
                    if (state.getBlock() == Blocks.AIR) {
                        continue;
                    }

                    mutablePos.setPos(wx, wy, wz);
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

        return finishToMeshData(
            sectionGridIndex,
            generation,
            builders,
            activeLayers,
            tesrPositions,
            fallbacks == null ? Collections.emptyList() : fallbacks
        );
    }

    /**
     * Compiles a single horizontal Y-plane ({@code wy == targetWorldY}) using a Y-filtered {@link PreviewBlockAccess}
     * (either {@code sliceView(wy)} for Single-Slice mode or {@code clampedView(wy)} for Build-Up top cap).
     */
    @Nullable
    public static SectionMeshData compileSingleLayer(@Nonnull PreviewVoxelGrid grid,
                                                     @Nonnull PreviewBlockAccess filteredAccess,
                                                     int targetWorldY,
                                                     int generation,
                                                     @Nonnull AtomicInteger activeGeneration) {
        return compileSingleLayer(grid, filteredAccess, targetWorldY, generation, activeGeneration, 0, null);
    }

    @Nullable
    public static SectionMeshData compileSingleLayer(@Nonnull PreviewVoxelGrid grid,
                                                     @Nonnull PreviewBlockAccess filteredAccess,
                                                     int targetWorldY,
                                                     int generation,
                                                     @Nonnull AtomicInteger activeGeneration,
                                                     int subGeneration,
                                                     @Nullable AtomicInteger activeSubGeneration) {
        if (isCancelled(generation, activeGeneration, subGeneration, activeSubGeneration)) {
            return null;
        }
        int sy = targetWorldY >> PreviewSubChunk.SECTION_SHIFT;
        int ly = targetWorldY & PreviewSubChunk.SECTION_MASK;
        if (sy < grid.getSecMinY() || sy >= grid.getSecMinY() + grid.getSecSizeY()) {
            return SectionMeshData.empty(targetWorldY, generation);
        }

        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        BufferBuilder[] builders = WORKER_BUILDERS.get();
        boolean[] activeLayers = new boolean[LAYERS.length];
        int[] savedVerts = new int[LAYERS.length];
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
                            if (te != null && !(te instanceof TileMultiblockMachineController) && hasTesrSafe(te)) {
                                if (tesrPositions == null) {
                                    tesrPositions = new ArrayList<>(4);
                                }
                                tesrPositions.add(new BlockPos(
                                    section.originX + PreviewSubChunk.localX(idx),
                                    targetWorldY,
                                    section.originZ + PreviewSubChunk.localZ(idx)
                                ));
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

                            if ((++checked & 63) == 0 && isCancelled(generation, activeGeneration, subGeneration, activeSubGeneration)) {
                                abortBuilders(builders, activeLayers);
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
                                originZ + PreviewSubChunk.localZ(idx)
                            );
                            if (!emitBlock(dispatcher, filteredAccess, state, mutablePos, builders, activeLayers, savedVerts)) {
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

        if (isCancelled(generation, activeGeneration, subGeneration, activeSubGeneration)) {
            abortBuilders(builders, activeLayers);
            return null;
        }

        return finishToMeshData(
            targetWorldY,
            generation,
            builders,
            activeLayers,
            tesrPositions == null ? Collections.emptyList() : tesrPositions,
            fallbacks == null ? Collections.emptyList() : fallbacks
        );
    }

    /**
     * Compiles fallback positions safely on the Minecraft main thread (using the lazy World adapter).
     */
    @Nonnull
    public static SectionMeshData compileFallbackBatchMainThread(@Nonnull PreviewBlockAccess blockAccess,
                                                                 @Nonnull Collection<BlockPos> positions,
                                                                 int generation) {
        if (positions.isEmpty()) {
            return SectionMeshData.empty(-1, generation);
        }
        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        BufferBuilder[] builders = WORKER_BUILDERS.get();
        boolean[] activeLayers = new boolean[LAYERS.length];
        BlockRenderLayer prevLayer = MinecraftForgeClient.getRenderLayer();

        try {
            for (BlockPos pos : positions) {
                IBlockState state = blockAccess.getBlockState(pos);
                if (state.getBlock() == Blocks.AIR) {
                    continue;
                }
                emitBlockWithWorldFallback(dispatcher, blockAccess, state, pos, builders, activeLayers);
            }
        } finally {
            ForgeHooksClient.setRenderLayer(prevLayer);
        }

        return finishToMeshData(-1, generation, builders, activeLayers, Collections.emptyList(), Collections.emptyList());
    }

    /**
     * Builds a compact exposed-face {@code POSITION_COLOR} highlight VBO for all voxels matching {@code targetMaterial}
     * within {@code [minVisibleY, maxVisibleY]}. Matches against section local palettes first so even 4,096,000-block
     * structures highlight smoothly at 60 FPS.
     */
    @Nonnull
    public static SectionMeshData.HighlightMeshData compileMaterialHighlight(@Nonnull PreviewVoxelGrid grid,
                                                                             @Nonnull MaterialAggregator.ItemStackKey targetMaterial,
                                                                             int minVisibleY,
                                                                             int maxVisibleY,
                                                                             float r, float g, float b, float a) {
        return compileMaterialHighlight(grid, targetMaterial, null, minVisibleY, maxVisibleY, r, g, b, a);
    }

    @Nonnull
    public static SectionMeshData.HighlightMeshData compileMaterialHighlight(@Nonnull PreviewVoxelGrid grid,
                                                                             @Nonnull MaterialAggregator.ItemStackKey targetMaterial,
                                                                             @Nullable java.util.Set<IBlockState> exactTargetStates,
                                                                             int minVisibleY,
                                                                             int maxVisibleY,
                                                                             float r, float g, float b, float a) {
        SectionMeshData.HighlightMeshData res = compileMaterialHighlight(
            grid, targetMaterial, exactTargetStates, minVisibleY, maxVisibleY, r, g, b, a, 0, null, 0, null
        );
        return res == null ? SectionMeshData.HighlightMeshData.empty() : res;
    }

    @Nullable
    public static SectionMeshData.HighlightMeshData compileMaterialHighlight(@Nonnull PreviewVoxelGrid grid,
                                                                             @Nonnull MaterialAggregator.ItemStackKey targetMaterial,
                                                                             @Nullable java.util.Set<IBlockState> exactTargetStates,
                                                                             int minVisibleY,
                                                                             int maxVisibleY,
                                                                             float r, float g, float b, float a,
                                                                             int sceneGen,
                                                                             @Nullable AtomicInteger activeSceneGen,
                                                                             int highlightGen,
                                                                             @Nullable AtomicInteger activeHighlightGen) {
        if (isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
            return null;
        }
        BufferBuilder[] pair = HIGHLIGHT_BUILDERS.get();
        BufferBuilder quadBuf = acquireHighlightBuilder(pair, 0, GL11.GL_QUADS);
        BufferBuilder lineBuf = acquireHighlightBuilder(pair, 1, GL11.GL_LINES);

        // Bright high-contrast edge color derived from fill tint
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
        // Precompute per-section palette match masks once so boundary edge checks are O(1).
        // Matches exact IBlockStates first (100% reliable for all modded/TE/replaceable/controller blocks),
        // then falls back to ItemStackKey equivalence.
        boolean[][] sectionPaletteMatches = new boolean[grid.getSectionSlotCount()][];
        for (int gridIdx : nonEmpty) {
            if ((++checked & 31) == 0 && isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
                abortHighlightBuilders(pair);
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
                    ItemStack stack = StackUtils.getStackFromBlockState(state);
                    hit = !stack.isEmpty() && targetMaterial.equals(new MaterialAggregator.ItemStackKey(stack));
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
                    if ((++checked & 127) == 0 && isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
                        abortHighlightBuilders(pair);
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
                    quadCount += emitExposedHighlightFaces(quadBuf, grid, wx, wy, wz, minVisibleY, maxVisibleY, r, g, b, a);
                    if (lineCount < MAX_HIGHLIGHT_LINES) {
                        lineCount += emitExposedBoundaryEdges(
                            lineBuf, grid, sectionPaletteMatches, wx, wy, wz, minVisibleY, maxVisibleY, lr, lg, lb, la
                        );
                    }
                }
            }
        }

        if (isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
            abortHighlightBuilders(pair);
            return null;
        }

        return finishHighlightMesh(pair, matchedBlocks, truncated, highlightGen);
    }

    /**
     * Builds a compact {@code POSITION_COLOR} highlight VBO (solid faces + crisp 12-edge wireframe)
     * for an explicit set of world-space coordinates (e.g. upgrades).
     */
    @Nonnull
    public static SectionMeshData.HighlightMeshData compilePositionHighlight(@Nonnull Collection<BlockPos> worldPositions,
                                                                             int minVisibleY,
                                                                             int maxVisibleY,
                                                                             float r, float g, float b, float a) {
        SectionMeshData.HighlightMeshData res = compilePositionHighlight(
            worldPositions, minVisibleY, maxVisibleY, r, g, b, a, 0, null, 0, null
        );
        return res == null ? SectionMeshData.HighlightMeshData.empty() : res;
    }

    @Nullable
    public static SectionMeshData.HighlightMeshData compilePositionHighlight(@Nonnull Collection<BlockPos> worldPositions,
                                                                             int minVisibleY,
                                                                             int maxVisibleY,
                                                                             float r, float g, float b, float a,
                                                                             int sceneGen,
                                                                             @Nullable AtomicInteger activeSceneGen,
                                                                             int highlightGen,
                                                                             @Nullable AtomicInteger activeHighlightGen) {
        if (isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
            return null;
        }
        if (worldPositions.isEmpty()) {
            return SectionMeshData.HighlightMeshData.empty(highlightGen);
        }
        BufferBuilder[] pair = HIGHLIGHT_BUILDERS.get();
        BufferBuilder quadBuf = acquireHighlightBuilder(pair, 0, GL11.GL_QUADS);
        BufferBuilder lineBuf = acquireHighlightBuilder(pair, 1, GL11.GL_LINES);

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
            if ((++checked & 127) == 0 && isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
                abortHighlightBuilders(pair);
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
            emitFullHighlightBox(quadBuf, pos.getX(), wy, pos.getZ(), r, g, b, a);
            quadCount += 6;
            if (lineCount < MAX_HIGHLIGHT_LINES) {
                emitBoxWireframeEdges(lineBuf, pos.getX(), wy, pos.getZ(), 0.008, lr, lg, lb, la);
                lineCount += 12;
            }
        }

        if (isCancelledOptional(sceneGen, activeSceneGen, highlightGen, activeHighlightGen)) {
            abortHighlightBuilders(pair);
            return null;
        }

        return finishHighlightMesh(pair, matched, truncated, highlightGen);
    }

    private static BufferBuilder acquireHighlightBuilder(BufferBuilder[] pair, int index, int glMode) {
        BufferBuilder buf = pair[index];
        if (buf == null) {
            buf = new BufferBuilder(INIT_BUILDER_INTS);
            pair[index] = buf;
        }
        buf.begin(glMode, DefaultVertexFormats.POSITION_COLOR);
        return buf;
    }

    private static void abortHighlightBuilders(BufferBuilder[] pair) {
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

    private static SectionMeshData.HighlightMeshData finishHighlightMesh(BufferBuilder[] pair,
                                                                         int matchedBlocks,
                                                                         boolean truncated,
                                                                         int highlightGen) {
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
            return SectionMeshData.HighlightMeshData.empty(highlightGen);
        }
        return new SectionMeshData.HighlightMeshData(qCopy, qVerts, lCopy, lVerts, matchedBlocks, truncated, highlightGen);
    }

    private static boolean isVoxelMaterialMatch(PreviewVoxelGrid grid, boolean[][] sectionPaletteMatches,
                                                int wx, int wy, int wz, int minVisibleY, int maxVisibleY) {
        if (wy < minVisibleY || wy > maxVisibleY) {
            return false;
        }
        int gridIdx = grid.sectionGridIndex(
            wx >> PreviewSubChunk.SECTION_SHIFT,
            wy >> PreviewSubChunk.SECTION_SHIFT,
            wz >> PreviewSubChunk.SECTION_SHIFT
        );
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
            wz & PreviewSubChunk.SECTION_MASK
        );
        return matches[sec.getPaletteId(idx)];
    }

    /**
     * Emits crisp outer silhouette edges on exposed faces (skipping coplanar interior grid lines between
     * adjacent matching blocks so both single blocks and 160x160 walls have razor-sharp, clutter-free outlines).
     */
    private static int emitExposedBoundaryEdges(BufferBuilder buf,
                                                PreviewVoxelGrid grid,
                                                boolean[][] matches,
                                                int wx, int wy, int wz,
                                                int minY, int maxY,
                                                float r, float g, float b, float a) {
        final double e = 0.008;
        final double x0 = wx - e, y0 = wy - e, z0 = wz - e;
        final double x1 = wx + 1.0 + e, y1 = wy + 1.0 + e, z1 = wz + 1.0 + e;
        int count = 0;

        // +Y exposed face
        if (wy + 1 > maxY || !grid.isOpaque(wx, wy + 1, wz)) {
            if (!isVoxelMaterialMatch(grid, matches, wx - 1, wy, wz, minY, maxY) || grid.isOpaque(wx - 1, wy + 1, wz)) {
                emitEdge(buf, x0, y1, z0, x0, y1, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx + 1, wy, wz, minY, maxY) || grid.isOpaque(wx + 1, wy + 1, wz)) {
                emitEdge(buf, x1, y1, z0, x1, y1, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz - 1, minY, maxY) || grid.isOpaque(wx, wy + 1, wz - 1)) {
                emitEdge(buf, x0, y1, z0, x1, y1, z0, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz + 1, minY, maxY) || grid.isOpaque(wx, wy + 1, wz + 1)) {
                emitEdge(buf, x0, y1, z1, x1, y1, z1, r, g, b, a); count++;
            }
        }
        // -Y exposed face
        if (wy - 1 < minY || !grid.isOpaque(wx, wy - 1, wz)) {
            if (!isVoxelMaterialMatch(grid, matches, wx - 1, wy, wz, minY, maxY) || grid.isOpaque(wx - 1, wy - 1, wz)) {
                emitEdge(buf, x0, y0, z0, x0, y0, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx + 1, wy, wz, minY, maxY) || grid.isOpaque(wx + 1, wy - 1, wz)) {
                emitEdge(buf, x1, y0, z0, x1, y0, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz - 1, minY, maxY) || grid.isOpaque(wx, wy - 1, wz - 1)) {
                emitEdge(buf, x0, y0, z0, x1, y0, z0, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz + 1, minY, maxY) || grid.isOpaque(wx, wy - 1, wz + 1)) {
                emitEdge(buf, x0, y0, z1, x1, y0, z1, r, g, b, a); count++;
            }
        }
        // -X exposed face
        if (!grid.isOpaque(wx - 1, wy, wz)) {
            if (!isVoxelMaterialMatch(grid, matches, wx, wy - 1, wz, minY, maxY) || grid.isOpaque(wx - 1, wy - 1, wz)) {
                emitEdge(buf, x0, y0, z0, x0, y0, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy + 1, wz, minY, maxY) || grid.isOpaque(wx - 1, wy + 1, wz)) {
                emitEdge(buf, x0, y1, z0, x0, y1, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz - 1, minY, maxY) || grid.isOpaque(wx - 1, wy, wz - 1)) {
                emitEdge(buf, x0, y0, z0, x0, y1, z0, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz + 1, minY, maxY) || grid.isOpaque(wx - 1, wy, wz + 1)) {
                emitEdge(buf, x0, y0, z1, x0, y1, z1, r, g, b, a); count++;
            }
        }
        // +X exposed face
        if (!grid.isOpaque(wx + 1, wy, wz)) {
            if (!isVoxelMaterialMatch(grid, matches, wx, wy - 1, wz, minY, maxY) || grid.isOpaque(wx + 1, wy - 1, wz)) {
                emitEdge(buf, x1, y0, z0, x1, y0, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy + 1, wz, minY, maxY) || grid.isOpaque(wx + 1, wy + 1, wz)) {
                emitEdge(buf, x1, y1, z0, x1, y1, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz - 1, minY, maxY) || grid.isOpaque(wx + 1, wy, wz - 1)) {
                emitEdge(buf, x1, y0, z0, x1, y1, z0, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy, wz + 1, minY, maxY) || grid.isOpaque(wx + 1, wy, wz + 1)) {
                emitEdge(buf, x1, y0, z1, x1, y1, z1, r, g, b, a); count++;
            }
        }
        // -Z exposed face
        if (!grid.isOpaque(wx, wy, wz - 1)) {
            if (!isVoxelMaterialMatch(grid, matches, wx - 1, wy, wz, minY, maxY) || grid.isOpaque(wx - 1, wy, wz - 1)) {
                emitEdge(buf, x0, y0, z0, x0, y1, z0, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx + 1, wy, wz, minY, maxY) || grid.isOpaque(wx + 1, wy, wz - 1)) {
                emitEdge(buf, x1, y0, z0, x1, y1, z0, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy - 1, wz, minY, maxY) || grid.isOpaque(wx, wy - 1, wz - 1)) {
                emitEdge(buf, x0, y0, z0, x1, y0, z0, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy + 1, wz, minY, maxY) || grid.isOpaque(wx, wy + 1, wz - 1)) {
                emitEdge(buf, x0, y1, z0, x1, y1, z0, r, g, b, a); count++;
            }
        }
        // +Z exposed face
        if (!grid.isOpaque(wx, wy, wz + 1)) {
            if (!isVoxelMaterialMatch(grid, matches, wx - 1, wy, wz, minY, maxY) || grid.isOpaque(wx - 1, wy, wz + 1)) {
                emitEdge(buf, x0, y0, z1, x0, y1, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx + 1, wy, wz, minY, maxY) || grid.isOpaque(wx + 1, wy, wz + 1)) {
                emitEdge(buf, x1, y0, z1, x1, y1, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy - 1, wz, minY, maxY) || grid.isOpaque(wx, wy - 1, wz + 1)) {
                emitEdge(buf, x0, y0, z1, x1, y0, z1, r, g, b, a); count++;
            }
            if (!isVoxelMaterialMatch(grid, matches, wx, wy + 1, wz, minY, maxY) || grid.isOpaque(wx, wy + 1, wz + 1)) {
                emitEdge(buf, x0, y1, z1, x1, y1, z1, r, g, b, a); count++;
            }
        }
        return count;
    }

    private static void emitBoxWireframeEdges(BufferBuilder buf, int wx, int wy, int wz, double e,
                                              float r, float g, float b, float a) {
        double x0 = wx - e, y0 = wy - e, z0 = wz - e;
        double x1 = wx + 1.0 + e, y1 = wy + 1.0 + e, z1 = wz + 1.0 + e;
        // Bottom 4
        emitEdge(buf, x0, y0, z0, x1, y0, z0, r, g, b, a);
        emitEdge(buf, x1, y0, z0, x1, y0, z1, r, g, b, a);
        emitEdge(buf, x1, y0, z1, x0, y0, z1, r, g, b, a);
        emitEdge(buf, x0, y0, z1, x0, y0, z0, r, g, b, a);
        // Top 4
        emitEdge(buf, x0, y1, z0, x1, y1, z0, r, g, b, a);
        emitEdge(buf, x1, y1, z0, x1, y1, z1, r, g, b, a);
        emitEdge(buf, x1, y1, z1, x0, y1, z1, r, g, b, a);
        emitEdge(buf, x0, y1, z1, x0, y1, z0, r, g, b, a);
        // Vertical 4
        emitEdge(buf, x0, y0, z0, x0, y1, z0, r, g, b, a);
        emitEdge(buf, x1, y0, z0, x1, y1, z0, r, g, b, a);
        emitEdge(buf, x1, y0, z1, x1, y1, z1, r, g, b, a);
        emitEdge(buf, x0, y0, z1, x0, y1, z1, r, g, b, a);
    }

    private static void emitEdge(BufferBuilder buf, double x0, double y0, double z0,
                                 double x1, double y1, double z1,
                                 float r, float g, float b, float a) {
        buf.pos(x0, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
    }

    private static int emitExposedHighlightFaces(BufferBuilder buf,
                                                 PreviewVoxelGrid grid,
                                                 int wx, int wy, int wz,
                                                 int minVisibleY, int maxVisibleY,
                                                 float r, float g, float b, float a) {
        final double e = 0.004;
        final double x0 = wx - e, y0 = wy - e, z0 = wz - e;
        final double x1 = wx + 1.0 + e, y1 = wy + 1.0 + e, z1 = wz + 1.0 + e;
        // Classic Minecraft directional face shading so highlighted cubes preserve 3D depth
        final float rx = r * 0.80f, gx = g * 0.80f, bx = b * 0.80f;
        final float rz = r * 0.90f, gz = g * 0.90f, bz = b * 0.90f;
        final float rb = r * 0.68f, gb = g * 0.68f, bb = b * 0.68f;
        int emitted = 0;

        // -X
        if (!grid.isOpaque(wx - 1, wy, wz)) {
            buf.pos(x0, y0, z0).color(rx, gx, bx, a).endVertex();
            buf.pos(x0, y0, z1).color(rx, gx, bx, a).endVertex();
            buf.pos(x0, y1, z1).color(rx, gx, bx, a).endVertex();
            buf.pos(x0, y1, z0).color(rx, gx, bx, a).endVertex();
            emitted++;
        }
        // +X
        if (!grid.isOpaque(wx + 1, wy, wz)) {
            buf.pos(x1, y0, z0).color(rx, gx, bx, a).endVertex();
            buf.pos(x1, y1, z0).color(rx, gx, bx, a).endVertex();
            buf.pos(x1, y1, z1).color(rx, gx, bx, a).endVertex();
            buf.pos(x1, y0, z1).color(rx, gx, bx, a).endVertex();
            emitted++;
        }
        // -Y (bottom)
        if (wy - 1 < minVisibleY || !grid.isOpaque(wx, wy - 1, wz)) {
            buf.pos(x0, y0, z0).color(rb, gb, bb, a).endVertex();
            buf.pos(x1, y0, z0).color(rb, gb, bb, a).endVertex();
            buf.pos(x1, y0, z1).color(rb, gb, bb, a).endVertex();
            buf.pos(x0, y0, z1).color(rb, gb, bb, a).endVertex();
            emitted++;
        }
        // +Y (top - brightest)
        if (wy + 1 > maxVisibleY || !grid.isOpaque(wx, wy + 1, wz)) {
            buf.pos(x0, y1, z0).color(r, g, b, a).endVertex();
            buf.pos(x0, y1, z1).color(r, g, b, a).endVertex();
            buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
            buf.pos(x1, y1, z0).color(r, g, b, a).endVertex();
            emitted++;
        }
        // -Z
        if (!grid.isOpaque(wx, wy, wz - 1)) {
            buf.pos(x0, y0, z0).color(rz, gz, bz, a).endVertex();
            buf.pos(x0, y1, z0).color(rz, gz, bz, a).endVertex();
            buf.pos(x1, y1, z0).color(rz, gz, bz, a).endVertex();
            buf.pos(x1, y0, z0).color(rz, gz, bz, a).endVertex();
            emitted++;
        }
        // +Z
        if (!grid.isOpaque(wx, wy, wz + 1)) {
            buf.pos(x0, y0, z1).color(rz, gz, bz, a).endVertex();
            buf.pos(x1, y0, z1).color(rz, gz, bz, a).endVertex();
            buf.pos(x1, y1, z1).color(rz, gz, bz, a).endVertex();
            buf.pos(x0, y1, z1).color(rz, gz, bz, a).endVertex();
            emitted++;
        }
        return emitted;
    }

    private static void emitFullHighlightBox(BufferBuilder buf, int wx, int wy, int wz, float r, float g, float b, float a) {
        final double e = 0.005;
        final double x0 = wx - e, y0 = wy - e, z0 = wz - e;
        final double x1 = wx + 1.0 + e, y1 = wy + 1.0 + e, z1 = wz + 1.0 + e;
        // Directional shading matching Minecraft lighting: +Y=1.0, Z=0.90, X=0.80, -Y=0.68
        final float rx = r * 0.80f, gx = g * 0.80f, bx = b * 0.80f;
        final float rz = r * 0.90f, gz = g * 0.90f, bz = b * 0.90f;
        final float rb = r * 0.68f, gb = g * 0.68f, bb = b * 0.68f;

        // -X
        buf.pos(x0, y0, z0).color(rx, gx, bx, a).endVertex();
        buf.pos(x0, y0, z1).color(rx, gx, bx, a).endVertex();
        buf.pos(x0, y1, z1).color(rx, gx, bx, a).endVertex();
        buf.pos(x0, y1, z0).color(rx, gx, bx, a).endVertex();

        // +X
        buf.pos(x1, y0, z0).color(rx, gx, bx, a).endVertex();
        buf.pos(x1, y1, z0).color(rx, gx, bx, a).endVertex();
        buf.pos(x1, y1, z1).color(rx, gx, bx, a).endVertex();
        buf.pos(x1, y0, z1).color(rx, gx, bx, a).endVertex();

        // -Y
        buf.pos(x0, y0, z0).color(rb, gb, bb, a).endVertex();
        buf.pos(x1, y0, z0).color(rb, gb, bb, a).endVertex();
        buf.pos(x1, y0, z1).color(rb, gb, bb, a).endVertex();
        buf.pos(x0, y0, z1).color(rb, gb, bb, a).endVertex();

        // +Y
        buf.pos(x0, y1, z0).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z0).color(r, g, b, a).endVertex();

        // -Z
        buf.pos(x0, y0, z0).color(rz, gz, bz, a).endVertex();
        buf.pos(x0, y1, z0).color(rz, gz, bz, a).endVertex();
        buf.pos(x1, y1, z0).color(rz, gz, bz, a).endVertex();
        buf.pos(x1, y0, z0).color(rz, gz, bz, a).endVertex();

        // +Z
        buf.pos(x0, y0, z1).color(rz, gz, bz, a).endVertex();
        buf.pos(x1, y0, z1).color(rz, gz, bz, a).endVertex();
        buf.pos(x1, y1, z1).color(rz, gz, bz, a).endVertex();
        buf.pos(x0, y1, z1).color(rz, gz, bz, a).endVertex();
    }

    private static boolean isSurroundedByOpaque(PreviewVoxelGrid grid, PreviewSubChunk sec,
                                                int lx, int ly, int lz, int wx, int wy, int wz) {
        // Fast interior check without leaving this PreviewSubChunk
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
        byte mask = getLayerMask(actualState);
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
                // Guarantee GL_QUADS 4-vertex alignment and collapse any partially emitted layers
                // of this block into zero-area degenerate quads so fallbackMesh never double-draws them.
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

    private static void emitBlockWithWorldFallback(BlockRendererDispatcher dispatcher,
                                                   PreviewBlockAccess access,
                                                   IBlockState state,
                                                   BlockPos pos,
                                                   BufferBuilder[] builders,
                                                   boolean[] activeLayers) {
        IBlockState actualState = state;
        try {
            actualState = state.getActualState(access.getOrCreateDummyWorld(), pos);
        } catch (Throwable ignored) {
        }
        byte mask = getLayerMask(actualState);
        if (mask == 0) {
            return;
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
                dispatcher.renderBlock(actualState, pos, access.getOrCreateDummyWorld(), builder);
            } catch (Throwable ignored) {
                failed = true;
            }
            int after = builder.getVertexCount();
            if (failed || ((after - before) & 3) != 0) {
                padToQuadAlignment(builder);
                zeroOutVertexRange(builder, before, builder.getVertexCount());
            }
        }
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
                                                    List<BlockPos> fallbackPositions) {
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
                layerData[i] = copy;
                vertexCounts[i] = len / BLOCK_VERTEX_BYTES;
            }
            builder.reset();
            if (bb.capacity() > MAX_RETAINED_BYTES) {
                // Release oversized direct buffer back to GC so worker DirectMemory stays bounded
                builders[i] = null;
            }
            activeLayers[i] = false;
        }

        return new SectionMeshData(sectionGridIndex, generation, layerData, vertexCounts, tesrPositions, fallbackPositions);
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
            if (te == null || te instanceof TileMultiblockMachineController) {
                continue;
            }
            if (hasTesrSafe(te)) {
                if (result == null) {
                    result = new ArrayList<>(4);
                }
                int idx = entry.getIntKey();
                result.add(new BlockPos(
                    section.originX + PreviewSubChunk.localX(idx),
                    section.originY + PreviewSubChunk.localY(idx),
                    section.originZ + PreviewSubChunk.localZ(idx)
                ));
            }
        }
        return result == null ? Collections.emptyList() : result;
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

    private static boolean isCancelled(int generation,
                                       AtomicInteger activeGeneration,
                                       int subGeneration,
                                       @Nullable AtomicInteger activeSubGeneration) {
        return activeGeneration.get() != generation
            || (activeSubGeneration != null && activeSubGeneration.get() != subGeneration)
            || Thread.currentThread().isInterrupted();
    }

    private static boolean isCancelledOptional(int sceneGen,
                                               @Nullable AtomicInteger activeSceneGen,
                                               int subGen,
                                               @Nullable AtomicInteger activeSubGen) {
        return (activeSceneGen != null && activeSceneGen.get() != sceneGen)
            || (activeSubGen != null && activeSubGen.get() != subGen)
            || Thread.currentThread().isInterrupted();
    }
}
