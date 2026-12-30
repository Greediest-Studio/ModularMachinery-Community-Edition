package com.shiver.mmceu.client.preview.render;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.machine.TileController;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.DoubleBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.opengl.GL11;

public final class PreviewGlPrimitives {
    private static final DoubleBuffer CLIP_PLANE_BUF =
            ByteBuffer.allocateDirect(4 * 8).order(ByteOrder.nativeOrder()).asDoubleBuffer();
    private static final Set<Class<?>> LOGGED_TESR_ERRORS = ConcurrentHashMap.newKeySet();

    private PreviewGlPrimitives() {}

    public static long getMaxVramBytes() {
        return Math.max(64L, (long) MMCEUConfig.current.preview.previewVramBudgetMB) * 1024L * 1024L;
    }

    public static void beginBlockVertexState(boolean usePerVertexLightmap) {
        GlStateManager.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.lightmapTexUnit);
        if (usePerVertexLightmap) {
            GlStateManager.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        } else {
            GlStateManager.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        }
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.glEnableClientState(GL11.GL_COLOR_ARRAY);
    }

    public static void endBlockVertexState(boolean usePerVertexLightmap) {
        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);
        GlStateManager.glDisableClientState(GL11.GL_VERTEX_ARRAY);
        GlStateManager.glDisableClientState(GL11.GL_COLOR_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        if (usePerVertexLightmap) {
            OpenGlHelper.setClientActiveTexture(OpenGlHelper.lightmapTexUnit);
            GlStateManager.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        }
        GlStateManager.resetColor();
    }

    public static void enableTopClipPlane(double maxY) {
        CLIP_PLANE_BUF.clear();
        CLIP_PLANE_BUF.put(0.0);
        CLIP_PLANE_BUF.put(-1.0);
        CLIP_PLANE_BUF.put(0.0);
        CLIP_PLANE_BUF.put(maxY);
        CLIP_PLANE_BUF.flip();
        GL11.glClipPlane(GL11.GL_CLIP_PLANE0, CLIP_PLANE_BUF);
        GL11.glEnable(GL11.GL_CLIP_PLANE0);
    }

    public static void enableBottomClipPlane(double minY) {
        CLIP_PLANE_BUF.clear();
        CLIP_PLANE_BUF.put(0.0);
        CLIP_PLANE_BUF.put(1.0);
        CLIP_PLANE_BUF.put(0.0);
        CLIP_PLANE_BUF.put(-minY);
        CLIP_PLANE_BUF.flip();
        GL11.glClipPlane(GL11.GL_CLIP_PLANE1, CLIP_PLANE_BUF);
        GL11.glEnable(GL11.GL_CLIP_PLANE1);
    }

    public static void clearClipPlanes() {
        GL11.glDisable(GL11.GL_CLIP_PLANE0);
        GL11.glDisable(GL11.GL_CLIP_PLANE1);
    }

    public static void drawSolidBox(BlockPos pos, float r, float g, float b, float a, double expand) {
        drawSolidBox(pos.getX(), pos.getY(), pos.getZ(), expand, r, g, b, a);
    }

    public static void drawSolidBox(
            double bx, double by, double bz, double expand, float r, float g, float b, float a) {
        double x0 = bx - expand, y0 = by - expand, z0 = bz - expand;
        double x1 = bx + 1.0 + expand, y1 = by + 1.0 + expand, z1 = bz + 1.0 + expand;

        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        buf.pos(x0, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x0, y0, z1).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z0).color(r, g, b, a).endVertex();

        buf.pos(x1, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y0, z1).color(r, g, b, a).endVertex();

        buf.pos(x0, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y0, z1).color(r, g, b, a).endVertex();
        buf.pos(x0, y0, z1).color(r, g, b, a).endVertex();

        buf.pos(x0, y1, z0).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z0).color(r, g, b, a).endVertex();

        buf.pos(x0, y0, z0).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z0).color(r, g, b, a).endVertex();
        buf.pos(x1, y0, z0).color(r, g, b, a).endVertex();

        buf.pos(x0, y0, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y0, z1).color(r, g, b, a).endVertex();
        buf.pos(x1, y1, z1).color(r, g, b, a).endVertex();
        buf.pos(x0, y1, z1).color(r, g, b, a).endVertex();
        tess.draw();
    }

    public static void drawWireframeBox(
            BlockPos pos, float r, float g, float b, float a, double expand, float lineWidth) {
        drawWireframeBox(
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                pos.getX() + 1.0,
                pos.getY() + 1.0,
                pos.getZ() + 1.0,
                expand,
                r,
                g,
                b,
                a,
                lineWidth);
    }

    public static void drawWireframeBox(
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ,
            double expand,
            float r,
            float g,
            float b,
            float a,
            float lineWidth) {
        double x0 = minX - expand, y0 = minY - expand, z0 = minZ - expand;
        double x1 = maxX + expand, y1 = maxY + expand, z1 = maxZ + expand;

        GlStateManager.glLineWidth(lineWidth);
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        line(buf, x0, y0, z0, x1, y0, z0, r, g, b, a);
        line(buf, x1, y0, z0, x1, y0, z1, r, g, b, a);
        line(buf, x1, y0, z1, x0, y0, z1, r, g, b, a);
        line(buf, x0, y0, z1, x0, y0, z0, r, g, b, a);
        line(buf, x0, y1, z0, x1, y1, z0, r, g, b, a);
        line(buf, x1, y1, z0, x1, y1, z1, r, g, b, a);
        line(buf, x1, y1, z1, x0, y1, z1, r, g, b, a);
        line(buf, x0, y1, z1, x0, y1, z0, r, g, b, a);
        line(buf, x0, y0, z0, x0, y1, z0, r, g, b, a);
        line(buf, x1, y0, z0, x1, y1, z0, r, g, b, a);
        line(buf, x1, y0, z1, x1, y1, z1, r, g, b, a);
        line(buf, x0, y0, z1, x0, y1, z1, r, g, b, a);
        tess.draw();
        GlStateManager.glLineWidth(1.0F);
    }

    public static void line(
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

    public static List<BlockPos> selectBudgetedTesrs(
            @Nonnull List<BlockPos> candidates,
            @Nonnull PreviewFrustum frustum,
            boolean skipFrustum,
            float eyeX,
            float eyeY,
            float eyeZ,
            int maxTesrs) {
        List<BlockPos> filtered = new ArrayList<>(Math.min(candidates.size(), Math.max(16, maxTesrs * 2)));
        for (int i = 0, n = candidates.size(); i < n; i++) {
            BlockPos p = candidates.get(i);
            if (skipFrustum || frustum.containsPoint(p.getX() + 0.5f, p.getY() + 0.5f, p.getZ() + 0.5f, 1.5f)) {
                filtered.add(p);
            }
        }
        if (filtered.size() > maxTesrs) {
            filtered.sort(Comparator.comparingDouble(p -> {
                double dx = p.getX() + 0.5 - eyeX;
                double dy = p.getY() + 0.5 - eyeY;
                double dz = p.getZ() + 0.5 - eyeZ;
                return dx * dx + dy * dy + dz * dz;
            }));
        }
        return filtered;
    }

    public static void renderTesrPass(
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull List<BlockPos> positions,
            int limit,
            int pass,
            float partialTicks,
            @Nonnull String logTag) {
        int count = Math.min(positions.size(), limit);
        for (int i = 0; i < count; i++) {
            BlockPos pos = positions.get(i);
            TileEntity te = grid.getTileEntity(pos.getX(), pos.getY(), pos.getZ());
            if (te == null || te instanceof TileController) {
                continue;
            }
            if (!te.shouldRenderInPass(pass)) {
                continue;
            }
            try {
                TileEntityRendererDispatcher.instance.render(te, pos.getX(), pos.getY(), pos.getZ(), partialTicks);
            } catch (Throwable t) {
                if (LOGGED_TESR_ERRORS.add(te.getClass())) {
                    MMCEUMod.LOG.warn(
                            "[{}] Isolated TESR exception for {} (logged once): {}",
                            logTag,
                            te.getClass().getName(),
                            t.getMessage());
                }
            }
        }
    }

    public static boolean recordErrorOnce(Class<?> key) {
        return LOGGED_TESR_ERRORS.add(key);
    }
}
