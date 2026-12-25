package com.shiver.mmceu.client.renderer.geo;

import java.nio.ByteBuffer;

public interface GpuVboBackend {
    int upload(ByteBuffer vertices);

    void draw(int handle, int vertexCount, double x, double y, double z);

    void delete(int handle);
}
