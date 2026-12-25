package com.shiver.mmceu.client.preview.render;

import com.shiver.mmceu.core.config.MMCEUConfig;
import java.nio.IntBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

public final class PreviewFboTarget {
    private static final IntBuffer VIEWPORT_SAVE = BufferUtils.createIntBuffer(16);

    private Framebuffer fbo;
    private int pixelWidth = 0;
    private int pixelHeight = 0;
    private boolean dirty = true;
    private boolean hasValidFrame = false;

    private int savedFbo = 0;
    private int savedProgram = 0;
    private boolean savedHasProgram = false;
    private int savedVpX, savedVpY, savedVpW, savedVpH;

    public boolean isFboAvailable() {
        return !MMCEUConfig.current.preview.previewDisableFbo && OpenGlHelper.isFramebufferEnabled();
    }

    public void markDirty() {
        this.dirty = true;
    }

    public boolean needsRedraw(int desiredPixelWidth, int desiredPixelHeight) {
        if (!hasValidFrame || dirty) {
            return true;
        }
        return desiredPixelWidth != pixelWidth || desiredPixelHeight != pixelHeight;
    }

    public boolean beginCapture(
            int desiredPixelWidth, int desiredPixelHeight, float clearR, float clearG, float clearB, float clearA) {
        if (!isFboAvailable() || desiredPixelWidth <= 0 || desiredPixelHeight <= 0) {
            return false;
        }

        if (fbo == null || pixelWidth != desiredPixelWidth || pixelHeight != desiredPixelHeight) {
            dispose();
            fbo = new Framebuffer(desiredPixelWidth, desiredPixelHeight, true);
            fbo.setFramebufferFilter(GL11.GL_LINEAR);
            pixelWidth = desiredPixelWidth;
            pixelHeight = desiredPixelHeight;
            hasValidFrame = false;
        }

        VIEWPORT_SAVE.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT_SAVE);
        savedVpX = VIEWPORT_SAVE.get(0);
        savedVpY = VIEWPORT_SAVE.get(1);
        savedVpW = VIEWPORT_SAVE.get(2);
        savedVpH = VIEWPORT_SAVE.get(3);

        savedFbo = getBoundFramebufferSafe();
        savedHasProgram = OpenGlHelper.areShadersSupported();
        if (savedHasProgram) {
            savedProgram = getCurrentProgramSafe();
            if (savedProgram != 0) {
                OpenGlHelper.glUseProgram(0);
            }
        }

        fbo.bindFramebuffer(true);
        GlStateManager.clearColor(clearR, clearG, clearB, clearA);
        GlStateManager.clearDepth(1.0D);
        GlStateManager.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        return true;
    }

    public void endCapture() {
        if (fbo == null) {
            return;
        }
        hasValidFrame = true;
        dirty = false;

        if (savedFbo != 0) {
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, savedFbo);
        } else {
            Minecraft.getMinecraft().getFramebuffer().bindFramebuffer(false);
        }
        GlStateManager.viewport(savedVpX, savedVpY, savedVpW, savedVpH);
        if (savedHasProgram && savedProgram != 0) {
            OpenGlHelper.glUseProgram(savedProgram);
        }
    }

    public void blitToGui(int x, int y, int width, int height) {
        if (fbo == null || !hasValidFrame) {
            return;
        }
        GlStateManager.enableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

        fbo.bindFramebufferTexture();
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        buf.pos(x, y + height, 0.0D).tex(0.0D, 0.0D).endVertex();
        buf.pos(x + width, y + height, 0.0D).tex(1.0D, 0.0D).endVertex();
        buf.pos(x + width, y, 0.0D).tex(1.0D, 1.0D).endVertex();
        buf.pos(x, y, 0.0D).tex(0.0D, 1.0D).endVertex();
        tess.draw();
        fbo.unbindFramebufferTexture();
    }

    public int getPixelWidth() {
        return pixelWidth;
    }

    public int getPixelHeight() {
        return pixelHeight;
    }

    public void dispose() {
        if (fbo != null) {
            fbo.deleteFramebuffer();
            fbo = null;
        }
        pixelWidth = 0;
        pixelHeight = 0;
        hasValidFrame = false;
        dirty = true;
    }

    private static int getBoundFramebufferSafe() {
        try {
            return GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        } catch (Throwable ignored) {
            try {
                return Minecraft.getMinecraft().getFramebuffer().framebufferObject;
            } catch (Throwable ignored2) {
                return 0;
            }
        }
    }

    private static int getCurrentProgramSafe() {
        try {
            return GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
