package github.kasuminova.mmce.client.preview.render;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexBuffer;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * GPU-side VBO container for a single 16x16x16 section (or single Y-slice/cap).
 * Allocates {@link VertexBuffer} handles lazily ONLY for non-empty render layers and tracks exact VRAM bytes.
 */
public final class SectionGpuMesh {
    public static final int LAYER_COUNT = SectionMeshData.LAYER_COUNT;

    private static final AtomicInteger ACTIVE_VBO_HANDLES  = new AtomicInteger(0);
    private static final AtomicLong    TOTAL_GPU_BYTES     = new AtomicLong(0);

    private final float minX, minY, minZ;
    private final float maxX, maxY, maxZ;

    private final VertexBuffer[] buffers    = new VertexBuffer[LAYER_COUNT];
    private final int[]          layerBytes = new int[LAYER_COUNT];
    private       long           totalBytes = 0L;
    private       List<BlockPos> tesrPositions = Collections.emptyList();
    private       boolean        disposed   = false;

    public SectionGpuMesh(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
    }

    public static int getActiveVboHandleCount() {
        return ACTIVE_VBO_HANDLES.get();
    }

    public static long getTotalAllocatedGpuBytes() {
        return TOTAL_GPU_BYTES.get();
    }

    /**
     * Uploads compiled CPU mesh data into per-layer OpenGL VBOs on the render thread.
     *
     * @return delta in allocated GPU bytes (positive if grew, negative if shrank).
     */
    public long upload(@Nonnull SectionMeshData data, @Nonnull StagingBuffer staging) {
        if (disposed) {
            return 0L;
        }
        long prevTotal = this.totalBytes;
        long newTotal = 0L;

        for (int i = 0; i < LAYER_COUNT; i++) {
            byte[] bytes = data.getLayerBytes(i);
            if (bytes == null || bytes.length == 0) {
                if (buffers[i] != null) {
                    buffers[i].deleteGlBuffers();
                    buffers[i] = null;
                    ACTIVE_VBO_HANDLES.decrementAndGet();
                }
                layerBytes[i] = 0;
                continue;
            }
            if (buffers[i] == null) {
                buffers[i] = new VertexBuffer(DefaultVertexFormats.BLOCK);
                ACTIVE_VBO_HANDLES.incrementAndGet();
            }
            ByteBuffer direct = staging.stage(bytes);
            buffers[i].bufferData(direct);
            layerBytes[i] = bytes.length;
            newTotal += bytes.length;
        }

        this.tesrPositions = data.getTesrPositions();
        this.totalBytes = newTotal;
        long delta = newTotal - prevTotal;
        TOTAL_GPU_BYTES.addAndGet(delta);
        return delta;
    }

    public boolean hasLayer(int layerIdx) {
        return !disposed && buffers[layerIdx] != null && layerBytes[layerIdx] > 0;
    }

    /**
     * Draws a single render layer. Caller is responsible for enabling/disabling vertex client states
     * once per layer pass so thousands of sections draw with minimal state churn.
     */
    public void drawLayerBound(int layerIdx) {
        VertexBuffer vbo = buffers[layerIdx];
        if (vbo == null) {
            return;
        }
        vbo.bindBuffer();
        GlStateManager.glVertexPointer(3, GL11.GL_FLOAT, 28, 0);
        GlStateManager.glColorPointer(4, GL11.GL_UNSIGNED_BYTE, 28, 12);
        GlStateManager.glTexCoordPointer(2, GL11.GL_FLOAT, 28, 16);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.glTexCoordPointer(2, GL11.GL_SHORT, 28, 24);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        vbo.drawArrays(GL11.GL_QUADS);
    }

    /**
     * Draws a solid layer's vertex positions only (used for Depth Pre-Pass without alpha testing).
     * Caller must have enabled {@code GL_VERTEX_ARRAY}.
     */
    public void drawLayerDepthOnly(int layerIdx) {
        VertexBuffer vbo = buffers[layerIdx];
        if (vbo == null) {
            return;
        }
        vbo.bindBuffer();
        GlStateManager.glVertexPointer(3, GL11.GL_FLOAT, 28, 0);
        vbo.drawArrays(GL11.GL_QUADS);
    }

    /**
     * Draws a cutout layer's vertex positions and primary texture UVs (used for alpha-tested Depth Pre-Pass).
     * Caller must have enabled {@code GL_VERTEX_ARRAY} and {@code GL_TEXTURE_COORD_ARRAY} on {@code defaultTexUnit}.
     */
    public void drawLayerDepthAlphaTest(int layerIdx) {
        VertexBuffer vbo = buffers[layerIdx];
        if (vbo == null) {
            return;
        }
        vbo.bindBuffer();
        GlStateManager.glVertexPointer(3, GL11.GL_FLOAT, 28, 0);
        GlStateManager.glTexCoordPointer(2, GL11.GL_FLOAT, 28, 16);
        vbo.drawArrays(GL11.GL_QUADS);
    }

    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        for (int i = 0; i < LAYER_COUNT; i++) {
            if (buffers[i] != null) {
                buffers[i].deleteGlBuffers();
                buffers[i] = null;
                ACTIVE_VBO_HANDLES.decrementAndGet();
            }
            layerBytes[i] = 0;
        }
        TOTAL_GPU_BYTES.addAndGet(-totalBytes);
        totalBytes = 0L;
        tesrPositions = Collections.emptyList();
    }

    public long getTotalBytes() {
        return totalBytes;
    }

    public float getMinX() {
        return minX;
    }

    public float getMinY() {
        return minY;
    }

    public float getMinZ() {
        return minZ;
    }

    public float getMaxX() {
        return maxX;
    }

    public float getMaxY() {
        return maxY;
    }

    public float getMaxZ() {
        return maxZ;
    }

    @Nonnull
    public List<BlockPos> getTesrPositions() {
        return tesrPositions;
    }

    public void addTesrPosition(@Nonnull BlockPos pos) {
        if (disposed) {
            return;
        }
        if (tesrPositions.isEmpty()) {
            java.util.ArrayList<BlockPos> list = new java.util.ArrayList<>(4);
            list.add(pos);
            tesrPositions = list;
        } else if (!tesrPositions.contains(pos)) {
            if (!(tesrPositions instanceof java.util.ArrayList)) {
                tesrPositions = new java.util.ArrayList<>(tesrPositions);
            }
            tesrPositions.add(pos);
        }
    }

    /**
     * Batched GPU container for POSITION_COLOR highlight overlays (solid quad faces + crisp wireframe lines).
     */
    public static final class HighlightGpuMesh {
        @Nullable
        private VertexBuffer vbo;
        private int          byteSize;
        @Nullable
        private VertexBuffer lineVbo;
        private int          lineByteSize;
        private int          blockCount;
        private boolean      truncated;
        private boolean      disposed;

        public void upload(@Nonnull SectionMeshData.HighlightMeshData data, @Nonnull StagingBuffer staging) {
            if (disposed) {
                return;
            }
            int prevTotal = this.byteSize + this.lineByteSize;
            if (data.isEmpty()) {
                clear();
                return;
            }

            byte[] rawQuads = data.getData();
            if (rawQuads.length > 0 && data.getVertexCount() > 0) {
                if (vbo == null) {
                    vbo = new VertexBuffer(DefaultVertexFormats.POSITION_COLOR);
                    ACTIVE_VBO_HANDLES.incrementAndGet();
                }
                vbo.bufferData(staging.stage(rawQuads));
                this.byteSize = rawQuads.length;
            } else {
                if (vbo != null) {
                    vbo.deleteGlBuffers();
                    vbo = null;
                    ACTIVE_VBO_HANDLES.decrementAndGet();
                }
                this.byteSize = 0;
            }

            byte[] rawLines = data.getLineData();
            if (rawLines.length > 0 && data.getLineVertexCount() > 0) {
                if (lineVbo == null) {
                    lineVbo = new VertexBuffer(DefaultVertexFormats.POSITION_COLOR);
                    ACTIVE_VBO_HANDLES.incrementAndGet();
                }
                lineVbo.bufferData(staging.stage(rawLines));
                this.lineByteSize = rawLines.length;
            } else {
                if (lineVbo != null) {
                    lineVbo.deleteGlBuffers();
                    lineVbo = null;
                    ACTIVE_VBO_HANDLES.decrementAndGet();
                }
                this.lineByteSize = 0;
            }

            this.blockCount = data.getHighlightedBlockCount();
            this.truncated = data.isTruncated();
            TOTAL_GPU_BYTES.addAndGet((long) (this.byteSize + this.lineByteSize) - prevTotal);
        }

        public void draw() {
            if (disposed || vbo == null || byteSize <= 0) {
                return;
            }
            GlStateManager.glEnableClientState(GL11.GL_VERTEX_ARRAY);
            GlStateManager.glEnableClientState(GL11.GL_COLOR_ARRAY);

            drawBound();
            OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);

            GlStateManager.glDisableClientState(GL11.GL_COLOR_ARRAY);
            GlStateManager.glDisableClientState(GL11.GL_VERTEX_ARRAY);
        }

        /**
         * Draws quads assuming {@code GL_VERTEX_ARRAY} and {@code GL_COLOR_ARRAY} are already enabled by caller.
         */
        public void drawBound() {
            if (disposed || vbo == null || byteSize <= 0) {
                return;
            }
            vbo.bindBuffer();
            GlStateManager.glVertexPointer(3, GL11.GL_FLOAT, 16, 0);
            GlStateManager.glColorPointer(4, GL11.GL_UNSIGNED_BYTE, 16, 12);
            vbo.drawArrays(GL11.GL_QUADS);
        }

        public void drawLines(float lineWidth) {
            if (disposed || lineVbo == null || lineByteSize <= 0) {
                return;
            }
            GlStateManager.glLineWidth(lineWidth);
            GlStateManager.glEnableClientState(GL11.GL_VERTEX_ARRAY);
            GlStateManager.glEnableClientState(GL11.GL_COLOR_ARRAY);

            drawLinesBound();
            OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);

            GlStateManager.glDisableClientState(GL11.GL_COLOR_ARRAY);
            GlStateManager.glDisableClientState(GL11.GL_VERTEX_ARRAY);
            GlStateManager.glLineWidth(1.0F);
        }

        /**
         * Draws lines assuming {@code GL_VERTEX_ARRAY}, {@code GL_COLOR_ARRAY}, and line width are already set by caller.
         */
        public void drawLinesBound() {
            if (disposed || lineVbo == null || lineByteSize <= 0) {
                return;
            }
            lineVbo.bindBuffer();
            GlStateManager.glVertexPointer(3, GL11.GL_FLOAT, 16, 0);
            GlStateManager.glColorPointer(4, GL11.GL_UNSIGNED_BYTE, 16, 12);
            lineVbo.drawArrays(GL11.GL_LINES);
        }

        public boolean hasQuads() {
            return !disposed && vbo != null && byteSize > 0;
        }

        public boolean hasLines() {
            return !disposed && lineVbo != null && lineByteSize > 0;
        }

        /**
         * Draws quad faces using a uniform constant RGBA color (ignoring per-vertex colors),
         * used for rendering a dimmer X-ray silhouette strictly behind occluding geometry ({@code GL_GREATER}).
         */
        public void drawUniformColor(float r, float g, float b, float a) {
            if (disposed || vbo == null || byteSize <= 0) {
                return;
            }
            GlStateManager.color(r, g, b, a);
            GlStateManager.glEnableClientState(GL11.GL_VERTEX_ARRAY);

            vbo.bindBuffer();
            GlStateManager.glVertexPointer(3, GL11.GL_FLOAT, 16, 0);
            vbo.drawArrays(GL11.GL_QUADS);
            OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);

            GlStateManager.glDisableClientState(GL11.GL_VERTEX_ARRAY);
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        }

        /**
         * Draws wireframe lines using a uniform constant RGBA color (for dimmer X-ray edges behind blocks).
         */
        public void drawLinesUniformColor(float r, float g, float b, float a, float lineWidth) {
            if (disposed || lineVbo == null || lineByteSize <= 0) {
                return;
            }
            GlStateManager.glLineWidth(lineWidth);
            GlStateManager.color(r, g, b, a);
            GlStateManager.glEnableClientState(GL11.GL_VERTEX_ARRAY);

            lineVbo.bindBuffer();
            GlStateManager.glVertexPointer(3, GL11.GL_FLOAT, 16, 0);
            lineVbo.drawArrays(GL11.GL_LINES);
            OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);

            GlStateManager.glDisableClientState(GL11.GL_VERTEX_ARRAY);
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            GlStateManager.glLineWidth(1.0F);
        }

        public boolean isEmpty() {
            return disposed || ((vbo == null || byteSize <= 0) && (lineVbo == null || lineByteSize <= 0));
        }

        public int getByteSize() {
            return byteSize + lineByteSize;
        }

        public int getBlockCount() {
            return blockCount;
        }

        public boolean isTruncated() {
            return truncated;
        }

        /**
         * Clears the currently uploaded highlight VBOs while keeping this holder reusable for future uploads.
         */
        public void clear() {
            int freed = byteSize + lineByteSize;
            if (vbo != null) {
                vbo.deleteGlBuffers();
                vbo = null;
                ACTIVE_VBO_HANDLES.decrementAndGet();
            }
            if (lineVbo != null) {
                lineVbo.deleteGlBuffers();
                lineVbo = null;
                ACTIVE_VBO_HANDLES.decrementAndGet();
            }
            TOTAL_GPU_BYTES.addAndGet(-freed);
            byteSize = 0;
            lineByteSize = 0;
            blockCount = 0;
            truncated = false;
        }

        public void dispose() {
            if (disposed) {
                return;
            }
            disposed = true;
            clear();
        }
    }

    /**
     * Reusable direct staging buffer on the render thread for zero-leak VBO uploads.
     */
    public static final class StagingBuffer {
        private static final int MAX_RETAINED_CAPACITY = 8 * 1024 * 1024;
        private ByteBuffer buffer = ByteBuffer.allocateDirect(64 * 1024).order(ByteOrder.nativeOrder());

        @Nonnull
        public ByteBuffer stage(@Nonnull byte[] src) {
            if (buffer.capacity() < src.length) {
                int nextCap = Math.max(src.length, buffer.capacity() << 1);
                buffer = ByteBuffer.allocateDirect(nextCap).order(ByteOrder.nativeOrder());
            } else if (buffer.capacity() > MAX_RETAINED_CAPACITY && src.length <= 256 * 1024) {
                buffer = ByteBuffer.allocateDirect(256 * 1024).order(ByteOrder.nativeOrder());
            }
            buffer.clear();
            buffer.put(src);
            buffer.flip();
            return buffer;
        }
    }
}
