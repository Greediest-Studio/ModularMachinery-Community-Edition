package github.kasuminova.mmce.client.preview.render;

/**
 * Pure-CPU 6-plane frustum extractor (Gribb-Hartmann method) from column-major OpenGL
 * Projection and ModelView matrices, supporting fast AABB and point visibility tests.
 */
public final class PreviewFrustum {
    // 6 planes * 4 floats (nx, ny, nz, d) where nx*x + ny*y + nz*z + d >= 0 is inside
    private final float[] planes = new float[24];
    private final float[] clip   = new float[16];

    /**
     * Extracts 6 normalized frustum planes from column-major {@code proj} and {@code modelView} 4x4 matrices.
     */
    public void extract(float[] proj, float[] modelView) {
        multiply4x4(proj, modelView, clip);

        // Left: row3 + row0
        setPlane(0, clip[3] + clip[0], clip[7] + clip[4], clip[11] + clip[8], clip[15] + clip[12]);
        // Right: row3 - row0
        setPlane(1, clip[3] - clip[0], clip[7] - clip[4], clip[11] - clip[8], clip[15] - clip[12]);
        // Bottom: row3 + row1
        setPlane(2, clip[3] + clip[1], clip[7] + clip[5], clip[11] + clip[9], clip[15] + clip[13]);
        // Top: row3 - row1
        setPlane(3, clip[3] - clip[1], clip[7] - clip[5], clip[11] - clip[9], clip[15] - clip[13]);
        // Near: row3 + row2
        setPlane(4, clip[3] + clip[2], clip[7] + clip[6], clip[11] + clip[10], clip[15] + clip[14]);
        // Far: row3 - row2
        setPlane(5, clip[3] - clip[2], clip[7] - clip[6], clip[11] - clip[10], clip[15] - clip[14]);
    }

    private void setPlane(int idx, float a, float b, float c, float d) {
        float invLen = (float) (1.0 / Math.sqrt(a * a + b * b + c * c));
        int base = idx << 2;
        planes[base] = a * invLen;
        planes[base + 1] = b * invLen;
        planes[base + 2] = c * invLen;
        planes[base + 3] = d * invLen;
    }

    /**
     * Tests whether an axis-aligned bounding box intersects or lies inside the frustum.
     */
    public boolean intersectsAABB(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        for (int i = 0; i < 6; i++) {
            int base = i << 2;
            float nx = planes[base];
            float ny = planes[base + 1];
            float nz = planes[base + 2];
            float d = planes[base + 3];

            // Positive vertex (corner furthest in the direction of plane normal)
            float px = nx >= 0.0f ? maxX : minX;
            float py = ny >= 0.0f ? maxY : minY;
            float pz = nz >= 0.0f ? maxZ : minZ;

            if (nx * px + ny * py + nz * pz + d < 0.0f) {
                return false;
            }
        }
        return true;
    }

    public boolean containsPoint(float x, float y, float z, float margin) {
        for (int i = 0; i < 6; i++) {
            int base = i << 2;
            if (planes[base] * x + planes[base + 1] * y + planes[base + 2] * z + planes[base + 3] < -margin) {
                return false;
            }
        }
        return true;
    }

    public static void multiply4x4(float[] a, float[] b, float[] out) {
        for (int col = 0; col < 4; col++) {
            int c4 = col << 2;
            float b0 = b[c4];
            float b1 = b[c4 + 1];
            float b2 = b[c4 + 2];
            float b3 = b[c4 + 3];
            out[c4]     = a[0] * b0 + a[4] * b1 + a[8]  * b2 + a[12] * b3;
            out[c4 + 1] = a[1] * b0 + a[5] * b1 + a[9]  * b2 + a[13] * b3;
            out[c4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3;
            out[c4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3;
        }
    }
}
