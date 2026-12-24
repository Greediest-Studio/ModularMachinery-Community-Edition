package com.shiver.mmceu.client.renderer;

import java.nio.ByteBuffer;

/** Render-thread operations. Mesh coordinates are local, with facing baked in. */
public interface GpuVboBackend {
    int upload(ByteBuffer vertices);
    void draw(int handle, int vertexCount, double x, double y, double z);
    void delete(int handle);
}
