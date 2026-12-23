package github.kasuminova.mmce.client.preview.render;

import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.math.BlockPos;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Collections;
import java.util.List;

/**
 * Immutable CPU-side compiled mesh payload for a single 16x16x16 section, single Y-slice, or highlight batch.
 * <p>
 * Vertex data is stored in right-sized heap {@code byte[]} slices so cancelled tasks are reclaimed
 * immediately by GC without ever leaking DirectMemory.
 */
public final class SectionMeshData {
    public static final int LAYER_COUNT = BlockRenderLayer.values().length;

    private final int            sectionGridIndex;
    private final int            generation;
    private final byte[][]       layerBytes;
    private final int[]          layerVertexCounts;
    private final long           totalBytes;
    private final List<BlockPos> tesrPositions;
    private final List<BlockPos> fallbackPositions;

    public SectionMeshData(int sectionGridIndex,
                           int generation,
                           @Nonnull byte[][] layerBytes,
                           @Nonnull int[] layerVertexCounts,
                           @Nonnull List<BlockPos> tesrPositions,
                           @Nonnull List<BlockPos> fallbackPositions) {
        this.sectionGridIndex = sectionGridIndex;
        this.generation = generation;
        this.layerBytes = layerBytes;
        this.layerVertexCounts = layerVertexCounts;
        this.tesrPositions = tesrPositions;
        this.fallbackPositions = fallbackPositions;

        long sum = 0L;
        for (int i = 0; i < LAYER_COUNT; i++) {
            if (layerBytes[i] != null) {
                sum += layerBytes[i].length;
            }
        }
        this.totalBytes = sum;
    }

    public static SectionMeshData empty(int sectionGridIndex, int generation) {
        return new SectionMeshData(
            sectionGridIndex,
            generation,
            new byte[LAYER_COUNT][],
            new int[LAYER_COUNT],
            Collections.emptyList(),
            Collections.emptyList()
        );
    }

    /**
     * Merges {@code extra} layer vertex buffers into {@code base} (used to fold main-thread fallback
     * blocks directly into single-slice and build-up cap meshes).
     */
    @Nonnull
    public static SectionMeshData merge(@Nonnull SectionMeshData base, @Nonnull SectionMeshData extra) {
        if (extra.totalBytes == 0L) {
            return base;
        }
        byte[][] mergedBytes = new byte[LAYER_COUNT][];
        int[] mergedVerts = new int[LAYER_COUNT];
        for (int i = 0; i < LAYER_COUNT; i++) {
            byte[] a = base.layerBytes[i];
            byte[] b = extra.layerBytes[i];
            if (a == null || a.length == 0) {
                mergedBytes[i] = b;
                mergedVerts[i] = extra.layerVertexCounts[i];
            } else if (b == null || b.length == 0) {
                mergedBytes[i] = a;
                mergedVerts[i] = base.layerVertexCounts[i];
            } else {
                byte[] combined = new byte[a.length + b.length];
                System.arraycopy(a, 0, combined, 0, a.length);
                System.arraycopy(b, 0, combined, a.length, b.length);
                mergedBytes[i] = combined;
                mergedVerts[i] = base.layerVertexCounts[i] + extra.layerVertexCounts[i];
            }
        }
        return new SectionMeshData(
            base.sectionGridIndex,
            base.generation,
            mergedBytes,
            mergedVerts,
            base.tesrPositions,
            Collections.emptyList()
        );
    }

    public int getSectionGridIndex() {
        return sectionGridIndex;
    }

    public int getGeneration() {
        return generation;
    }

    @Nullable
    public byte[] getLayerBytes(int layerIndex) {
        return layerBytes[layerIndex];
    }

    public int getLayerVertexCount(int layerIndex) {
        return layerVertexCounts[layerIndex];
    }

    public long getTotalBytes() {
        return totalBytes;
    }

    public boolean isEmpty() {
        return totalBytes == 0L && tesrPositions.isEmpty();
    }

    @Nonnull
    public List<BlockPos> getTesrPositions() {
        return tesrPositions;
    }

    @Nonnull
    public List<BlockPos> getFallbackPositions() {
        return fallbackPositions;
    }

    /**
     * Compact POSITION_COLOR mesh payload used for batched 3D highlights (quad faces + crisp wireframe lines).
     */
    public static final class HighlightMeshData {
        private final byte[]  data;
        private final int     vertexCount;
        private final byte[]  lineData;
        private final int     lineVertexCount;
        private final int     highlightedBlockCount;
        private final boolean truncated;
        private final int     generation;

        public HighlightMeshData(@Nonnull byte[] data, int vertexCount, int highlightedBlockCount, boolean truncated) {
            this(data, vertexCount, new byte[0], 0, highlightedBlockCount, truncated, 0);
        }

        public HighlightMeshData(@Nonnull byte[] data,
                                 int vertexCount,
                                 @Nonnull byte[] lineData,
                                 int lineVertexCount,
                                 int highlightedBlockCount,
                                 boolean truncated) {
            this(data, vertexCount, lineData, lineVertexCount, highlightedBlockCount, truncated, 0);
        }

        public HighlightMeshData(@Nonnull byte[] data,
                                 int vertexCount,
                                 @Nonnull byte[] lineData,
                                 int lineVertexCount,
                                 int highlightedBlockCount,
                                 boolean truncated,
                                 int generation) {
            this.data = data;
            this.vertexCount = vertexCount;
            this.lineData = lineData;
            this.lineVertexCount = lineVertexCount;
            this.highlightedBlockCount = highlightedBlockCount;
            this.truncated = truncated;
            this.generation = generation;
        }

        public static HighlightMeshData empty() {
            return new HighlightMeshData(new byte[0], 0, new byte[0], 0, 0, false, 0);
        }

        public static HighlightMeshData empty(int generation) {
            return new HighlightMeshData(new byte[0], 0, new byte[0], 0, 0, false, generation);
        }

        public int getGeneration() {
            return generation;
        }

        @Nonnull
        public byte[] getData() {
            return data;
        }

        public int getVertexCount() {
            return vertexCount;
        }

        @Nonnull
        public byte[] getLineData() {
            return lineData;
        }

        public int getLineVertexCount() {
            return lineVertexCount;
        }

        public int getHighlightedBlockCount() {
            return highlightedBlockCount;
        }

        public boolean isTruncated() {
            return truncated;
        }

        public boolean isEmpty() {
            return (vertexCount <= 0 || data.length == 0) && (lineVertexCount <= 0 || lineData.length == 0);
        }
    }
}
