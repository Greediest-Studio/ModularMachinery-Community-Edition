package com.shiver.mmceu.client.renderer;

import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;

import java.nio.ByteBuffer;

import static com.shiver.mmceu.client.renderer.GeoStaticVboCache.STRIDE;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;

/** Fixed-function 1.12 client. Static and streamed vertices share POSITION_TEX_COLOR_NORMAL. */
final class OpenGlVboBackend implements GpuVboBackend {
    @Override public int upload(ByteBuffer vertices) {
        int handle = GL15.glGenBuffers();
        if (handle == 0) throw new IllegalStateException("Cannot create controller VBO");
        try {
            glBindBuffer(GL_ARRAY_BUFFER, handle);
            glBufferData(GL_ARRAY_BUFFER, vertices, GL_STATIC_DRAW);
            return handle;
        } catch (RuntimeException | Error failure) {
            delete(handle);
            throw failure;
        } finally {
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    @Override public void delete(int handle) { glDeleteBuffers(handle); }

    @Override public void draw(int handle, int count, double x, double y, double z) {
        draw(handle, null, count, x, y, z);
    }

    static void draw(int handle, ByteBuffer frame, int count, double x, double y, double z) {
        if (count == 0) return;
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x, y, z);
            glBindBuffer(GL_ARRAY_BUFFER, handle);
            if (frame == null) {
                glVertexPointer(3, GL_FLOAT, STRIDE, 0L);
                glTexCoordPointer(2, GL_FLOAT, STRIDE, 12L);
                glColorPointer(4, GL_UNSIGNED_BYTE, STRIDE, 20L);
                glNormalPointer(GL_BYTE, STRIDE, 24L);
            } else {
                frame.position(0);
                glVertexPointer(3, GL_FLOAT, STRIDE, frame);
                frame.position(12);
                glTexCoordPointer(2, GL_FLOAT, STRIDE, frame);
                frame.position(20);
                glColorPointer(4, GL_UNSIGNED_BYTE, STRIDE, frame);
                frame.position(24);
                glNormalPointer(GL_BYTE, STRIDE, frame);
                frame.position(0);
            }
            GL11.glDrawArrays(GL_QUADS, 0, count);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    static void begin() {
        glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT);
        org.lwjgl.opengl.GL13.glClientActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
        glEnableClientState(GL_VERTEX_ARRAY);
        glEnableClientState(GL_TEXTURE_COORD_ARRAY);
        glEnableClientState(GL_COLOR_ARRAY);
        glEnableClientState(GL_NORMAL_ARRAY);
    }

    static void end() {
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glPopClientAttrib();
        GlStateManager.resetColor();
    }
}
