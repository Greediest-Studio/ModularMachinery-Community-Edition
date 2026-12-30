package com.shiver.mmceu.client.preview.render;

import com.shiver.mmceu.client.preview.data.PreviewBlockAccess;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.client.ForgeHooksClient;
import org.lwjgl.opengl.GL11;

public final class PreviewMeshBuffers {
    public static final BlockRenderLayer[] LAYERS = BlockRenderLayer.values();
    public static final int TRANSLUCENT_IDX = BlockRenderLayer.TRANSLUCENT.ordinal();
    public static final int BLOCK_VERTEX_BYTES = DefaultVertexFormats.BLOCK.getSize();
    private static final int BLOCK_ALPHA_OFFSET = 15;
    private static final int INIT_BUILDER_INTS = 4096;
    private static final int MAX_RETAINED_BYTES = 4 * 1024 * 1024;

    private static final ConcurrentHashMap<IBlockState, Byte> LAYER_MASK_CACHE = new ConcurrentHashMap<>(512);

    private static final ThreadLocal<BufferBuilder[]> WORKER_BUILDERS =
            ThreadLocal.withInitial(() -> new BufferBuilder[LAYERS.length]);
    private static final ThreadLocal<BufferBuilder[]> OVERLAY_BUILDERS =
            ThreadLocal.withInitial(() -> new BufferBuilder[2]);

    private PreviewMeshBuffers() {}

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

    public static BufferBuilder[] blockBuilders() {
        return WORKER_BUILDERS.get();
    }

    public static BufferBuilder[] overlayBuilders() {
        return OVERLAY_BUILDERS.get();
    }

    public static boolean emitBlock(
            BlockRendererDispatcher dispatcher,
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

    public static void emitBlockWithWorldFallback(
            BlockRendererDispatcher dispatcher,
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

    public static void padToQuadAlignment(BufferBuilder builder) {
        int rem = builder.getVertexCount() & 3;
        if (rem != 0) {
            for (int k = 4 - rem; k > 0; k--) {
                builder.pos(0.0, 0.0, 0.0)
                        .color(0, 0, 0, 0)
                        .tex(0.0, 0.0)
                        .lightmap(0, 0)
                        .endVertex();
            }
        }
    }

    public static void zeroOutVertexRange(BufferBuilder builder, int startVert, int endVert) {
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

    public static BufferBuilder getOrBeginBuilder(BufferBuilder[] builders, boolean[] activeLayers, int layerIdx) {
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

    public static void abortBuilders(BufferBuilder[] builders, boolean[] activeLayers) {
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

    public static SectionMeshData finishToMeshData(
            int sectionGridIndex,
            int generation,
            BufferBuilder[] builders,
            boolean[] activeLayers,
            List<BlockPos> tesrPositions,
            List<BlockPos> fallbackPositions) {
        return finishToMeshData(
                sectionGridIndex, generation, builders, activeLayers, tesrPositions, fallbackPositions, 1.0F);
    }

    public static SectionMeshData finishToMeshData(
            int sectionGridIndex,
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

        return new SectionMeshData(
                sectionGridIndex, generation, layerData, vertexCounts, tesrPositions, fallbackPositions);
    }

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

    public static void scaleTranslucentAlphaBytes(@Nonnull byte[] data, float ghostAlpha) {
        for (int off = BLOCK_ALPHA_OFFSET; off < data.length; off += BLOCK_VERTEX_BYTES) {
            int rawA = data[off] & 0xFF;
            if (rawA > 0) {
                int scaled = Math.max(1, Math.min(255, Math.round(rawA * ghostAlpha)));
                data[off] = (byte) scaled;
            }
        }
    }

    public static BufferBuilder acquireOverlayBuilder(BufferBuilder[] pair, int index, int glMode) {
        BufferBuilder buf = pair[index];
        if (buf == null) {
            buf = new BufferBuilder(INIT_BUILDER_INTS);
            pair[index] = buf;
        }
        buf.begin(glMode, DefaultVertexFormats.POSITION_COLOR);
        return buf;
    }

    public static void abortOverlayBuilders(BufferBuilder[] pair) {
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

    public static SectionMeshData.HighlightMeshData finishOverlayMesh(
            BufferBuilder[] pair, int blockCount, boolean truncated, int generation) {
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
        return new SectionMeshData.HighlightMeshData(qCopy, qVerts, lCopy, lVerts, blockCount, truncated, generation);
    }

    public static void emitEdge(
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
        buf.pos(x0, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
    }

    public static void emitBoxWireframeEdges(
            BufferBuilder buf, int wx, int wy, int wz, double e, float r, float g, float b, float a) {
        double x0 = wx - e, y0 = wy - e, z0 = wz - e;
        double x1 = wx + 1.0 + e, y1 = wy + 1.0 + e, z1 = wz + 1.0 + e;
        emitEdge(buf, x0, y0, z0, x1, y0, z0, r, g, b, a);
        emitEdge(buf, x1, y0, z0, x1, y0, z1, r, g, b, a);
        emitEdge(buf, x1, y0, z1, x0, y0, z1, r, g, b, a);
        emitEdge(buf, x0, y0, z1, x0, y0, z0, r, g, b, a);
        emitEdge(buf, x0, y1, z0, x1, y1, z0, r, g, b, a);
        emitEdge(buf, x1, y1, z0, x1, y1, z1, r, g, b, a);
        emitEdge(buf, x1, y1, z1, x0, y1, z1, r, g, b, a);
        emitEdge(buf, x0, y1, z1, x0, y1, z0, r, g, b, a);
        emitEdge(buf, x0, y0, z0, x0, y1, z0, r, g, b, a);
        emitEdge(buf, x1, y0, z0, x1, y1, z0, r, g, b, a);
        emitEdge(buf, x1, y0, z1, x1, y1, z1, r, g, b, a);
        emitEdge(buf, x0, y0, z1, x0, y1, z1, r, g, b, a);
    }

    public static int emitBoxFaces(
            BufferBuilder buf,
            int wx,
            int wy,
            int wz,
            double expand,
            boolean negX,
            boolean posX,
            boolean negY,
            boolean posY,
            boolean negZ,
            boolean posZ,
            float r,
            float g,
            float b,
            float a,
            float shadeX,
            float shadeZ,
            float shadeBottom) {
        final double x0 = wx - expand, y0 = wy - expand, z0 = wz - expand;
        final double x1 = wx + 1.0 + expand, y1 = wy + 1.0 + expand, z1 = wz + 1.0 + expand;
        final float rx = r * shadeX, gx = g * shadeX, bx = b * shadeX;
        final float rz = r * shadeZ, gz = g * shadeZ, bz = b * shadeZ;
        final float rb = r * shadeBottom, gb = g * shadeBottom, bb = b * shadeBottom;
        int emitted = 0;

        if (negX) {
            buf.pos(x0, y0, z0).color(rx, gx, bx, a).endVertex();
            buf.pos(x0, y0, z1).color(rx, gx, bx, a).endVertex();
            buf.pos(x0, y1, z1).color(rx, gx, bx, a).endVertex();
            buf.pos(x0, y1, z0).color(rx, gx, bx, a).endVertex();
            emitted++;
        }
        if (posX) {
            buf.pos(x1, y0, z0).color(rx, gx, bx, a).endVertex();
            buf.pos(x1, y1, z0).color(rx, gx, bx, a).endVertex();
            buf.pos(x1, y1, z1).color(rx, gx, bx, a).endVertex();
            buf.pos(x1, y0, z1).color(rx, gx, bx, a).endVertex();
            emitted++;
        }
        if (negY) {
            buf.pos(x0, y0, z0).color(rb, gb, bb, a).endVertex();
            buf.pos(x1, y0, z0).color(rb, gb, bb, a).endVertex();
            buf.pos(x1, y0, z1).color(rb, gb, bb, a).endVertex();
            buf.pos(x0, y0, z1).color(rb, gb, bb, a).endVertex();
            emitted++;
        }
        if (posY) {
            buf.pos(x0, y1, z0).color(r, g, b, a).endVertex();
            buf.pos(x0, y1, z1).color(r, g, b, a).endVertex();
            buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
            buf.pos(x1, y1, z0).color(r, g, b, a).endVertex();
            emitted++;
        }
        if (negZ) {
            buf.pos(x0, y0, z0).color(rz, gz, bz, a).endVertex();
            buf.pos(x0, y1, z0).color(rz, gz, bz, a).endVertex();
            buf.pos(x1, y1, z0).color(rz, gz, bz, a).endVertex();
            buf.pos(x1, y0, z0).color(rz, gz, bz, a).endVertex();
            emitted++;
        }
        if (posZ) {
            buf.pos(x0, y0, z1).color(rz, gz, bz, a).endVertex();
            buf.pos(x1, y0, z1).color(rz, gz, bz, a).endVertex();
            buf.pos(x1, y1, z1).color(rz, gz, bz, a).endVertex();
            buf.pos(x0, y1, z1).color(rz, gz, bz, a).endVertex();
            emitted++;
        }
        return emitted;
    }

    public static boolean hasTesrSafe(TileEntity te) {
        try {
            return TileEntityRendererDispatcher.instance.getRenderer(te) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isCancelled(int generation, AtomicInteger activeGeneration) {
        return activeGeneration.get() != generation || Thread.currentThread().isInterrupted();
    }

    public static boolean isCancelled(
            int generation,
            AtomicInteger activeGeneration,
            int subGeneration,
            @Nullable AtomicInteger activeSubGeneration) {
        return activeGeneration.get() != generation
                || (activeSubGeneration != null && activeSubGeneration.get() != subGeneration)
                || Thread.currentThread().isInterrupted();
    }

    public static boolean isCancelledOptional(
            int sceneGen, @Nullable AtomicInteger activeSceneGen, int subGen, @Nullable AtomicInteger activeSubGen) {
        return (activeSceneGen != null && activeSceneGen.get() != sceneGen)
                || (activeSubGen != null && activeSubGen.get() != subGen)
                || Thread.currentThread().isInterrupted();
    }
}
