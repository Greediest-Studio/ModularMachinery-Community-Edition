package github.kasuminova.mmce.client.preview.state;

import net.minecraft.util.math.BlockPos;

import javax.annotation.Nonnull;

/**
 * Adaptive bounding-sphere orbit camera for structures of arbitrary scale (from 3^3 up to 160^3+).
 * <p>
 * Computes exact column-major OpenGL Projection and ModelView matrices on CPU so GPU rendering,
 * frustum culling, and CPU 3D-DDA raycasting always share identical transforms without {@code glGetFloat}.
 */
public final class PreviewCamera {
    public static final float DEFAULT_FOV_DEGREES       = 60.0f;
    public static final float DEFAULT_AZIMUTH_DEGREES   = -135.0f; // Faces controller North (-Z) from front-left isometric
    public static final float DEFAULT_ELEVATION_DEGREES = 28.0f;

    private static final float MIN_ELEVATION = -89.0f;
    private static final float MAX_ELEVATION = 89.0f;
    private static final float ZOOM_STEP     = 1.15f;

    private float defaultCenterX = 0.5f;
    private float defaultCenterY = 0.5f;
    private float defaultCenterZ = 0.5f;
    private float boundingRadius = 1.5f;
    private float defaultDistance = 5.0f;

    private float centerX = 0.5f;
    private float centerY = 0.5f;
    private float centerZ = 0.5f;
    private float targetCenterX = 0.5f;
    private float targetCenterY = 0.5f;
    private float targetCenterZ = 0.5f;

    private float azimuthDeg = DEFAULT_AZIMUTH_DEGREES;
    private float targetAzimuthDeg = DEFAULT_AZIMUTH_DEGREES;
    private float elevationDeg = DEFAULT_ELEVATION_DEGREES;
    private float targetElevationDeg = DEFAULT_ELEVATION_DEGREES;

    private float distance = 5.0f;
    private float targetDistance = 5.0f;

    private float eyeX, eyeY, eyeZ;
    private float rightX = 1, rightY = 0, rightZ = 0;
    private float upX = 0, upY = 1, upZ = 0;
    private float forwardX = 0, forwardY = 0, forwardZ = -1;

    private long lastUpdateNanos = 0L;

    public PreviewCamera() {
        recomputeBasis();
    }

    /**
     * Fits the camera smoothly (or immediately) to the given world-space bounding box.
     */
    public void fitToBounds(@Nonnull BlockPos worldMin, @Nonnull BlockPos worldMax, boolean immediate) {
        float minX = worldMin.getX();
        float minY = worldMin.getY();
        float minZ = worldMin.getZ();
        float maxX = worldMax.getX() + 1.0f;
        float maxY = worldMax.getY() + 1.0f;
        float maxZ = worldMax.getZ() + 1.0f;

        defaultCenterX = (minX + maxX) * 0.5f;
        defaultCenterY = (minY + maxY) * 0.5f;
        defaultCenterZ = (minZ + maxZ) * 0.5f;

        float dx = maxX - minX;
        float dy = maxY - minY;
        float dz = maxZ - minZ;
        boundingRadius = Math.max(0.866f, 0.5f * (float) Math.sqrt(dx * dx + dy * dy + dz * dz));

        // d0 = (R / sin(FOV / 2)) * 1.15
        double halfFovRad = Math.toRadians(DEFAULT_FOV_DEGREES * 0.5);
        defaultDistance = (float) Math.max(3.2, (boundingRadius / Math.sin(halfFovRad)) * 1.15);

        targetCenterX = defaultCenterX;
        targetCenterY = defaultCenterY;
        targetCenterZ = defaultCenterZ;
        targetDistance = defaultDistance;

        if (immediate) {
            centerX = targetCenterX;
            centerY = targetCenterY;
            centerZ = targetCenterZ;
            distance = targetDistance;
            azimuthDeg = targetAzimuthDeg;
            elevationDeg = targetElevationDeg;
        }
        recomputeBasis();
    }

    public void resetView() {
        targetCenterX = defaultCenterX;
        targetCenterY = defaultCenterY;
        targetCenterZ = defaultCenterZ;
        targetDistance = defaultDistance;
        targetAzimuthDeg = DEFAULT_AZIMUTH_DEGREES;
        targetElevationDeg = DEFAULT_ELEVATION_DEGREES;
    }

    public void orbitByPixels(float deltaX, float deltaY) {
        targetAzimuthDeg += deltaX * 0.45f;
        targetElevationDeg = clamp(targetElevationDeg + deltaY * 0.45f, MIN_ELEVATION, MAX_ELEVATION);
        // Keep orbit snappy while dragging
        azimuthDeg = targetAzimuthDeg;
        elevationDeg = targetElevationDeg;
        recomputeBasis();
    }

    public void panByPixels(float deltaX, float deltaY, int viewportHeight) {
        recomputeBasis();
        float vh = Math.max(1.0f, viewportHeight);
        // Scale pan speed linearly with current camera distance so 3^3 and 160^3 feel equally responsive
        float worldUnitsPerPixel = (float) (2.0 * distance * Math.tan(Math.toRadians(DEFAULT_FOV_DEGREES * 0.5)) / vh);
        float moveRight = -deltaX * worldUnitsPerPixel;
        float moveUp = deltaY * worldUnitsPerPixel;

        float ox = rightX * moveRight + upX * moveUp;
        float oy = rightY * moveRight + upY * moveUp;
        float oz = rightZ * moveRight + upZ * moveUp;

        targetCenterX += ox;
        targetCenterY += oy;
        targetCenterZ += oz;
        centerX = targetCenterX;
        centerY = targetCenterY;
        centerZ = targetCenterZ;
        recomputeBasis();
    }

    public void zoomByWheel(int wheelDelta) {
        if (wheelDelta == 0) {
            return;
        }
        float minDist = Math.max(1.5f, boundingRadius * 0.08f);
        float maxDist = Math.max(40.0f, boundingRadius * 8.0f);
        float factor = wheelDelta < 0 ? ZOOM_STEP : (1.0f / ZOOM_STEP);
        targetDistance = clamp(targetDistance * factor, minDist, maxDist);
    }

    /**
     * Advances smooth exponential damping.
     *
     * @return {@code true} if the camera moved this frame (caller should mark FBO dirty).
     */
    public boolean updateSmooth(long nowNanos) {
        if (lastUpdateNanos == 0L) {
            lastUpdateNanos = nowNanos;
            recomputeBasis();
            return false;
        }
        double dt = Math.min(0.1, Math.max(0.0, (nowNanos - lastUpdateNanos) * 1.0e-9));
        lastUpdateNanos = nowNanos;
        if (dt <= 0.0) {
            return false;
        }

        float alpha = (float) (1.0 - Math.exp(-18.0 * dt));
        boolean moved = false;

        if (Math.abs(targetDistance - distance) > 1.0e-3f) {
            distance += (targetDistance - distance) * alpha;
            moved = true;
        } else if (distance != targetDistance) {
            distance = targetDistance;
            moved = true;
        }

        if (Math.abs(targetCenterX - centerX) > 1.0e-3f
            || Math.abs(targetCenterY - centerY) > 1.0e-3f
            || Math.abs(targetCenterZ - centerZ) > 1.0e-3f) {
            centerX += (targetCenterX - centerX) * alpha;
            centerY += (targetCenterY - centerY) * alpha;
            centerZ += (targetCenterZ - centerZ) * alpha;
            moved = true;
        } else if (centerX != targetCenterX || centerY != targetCenterY || centerZ != targetCenterZ) {
            centerX = targetCenterX;
            centerY = targetCenterY;
            centerZ = targetCenterZ;
            moved = true;
        }

        if (Math.abs(targetAzimuthDeg - azimuthDeg) > 1.0e-2f
            || Math.abs(targetElevationDeg - elevationDeg) > 1.0e-2f) {
            azimuthDeg += (targetAzimuthDeg - azimuthDeg) * alpha;
            elevationDeg += (targetElevationDeg - elevationDeg) * alpha;
            moved = true;
        } else if (azimuthDeg != targetAzimuthDeg || elevationDeg != targetElevationDeg) {
            azimuthDeg = targetAzimuthDeg;
            elevationDeg = targetElevationDeg;
            moved = true;
        }

        if (moved) {
            recomputeBasis();
        }
        return moved;
    }

    public float getNearClip() {
        return Math.max(0.1f, distance * 0.005f);
    }

    public float getFarClip() {
        return Math.max(1000.0f, distance + boundingRadius * 4.5f);
    }

    /**
     * Computes column-major OpenGL Projection and ModelView 4x4 matrices.
     */
    public void computeMatrices(int viewportWidth, int viewportHeight, float[] projOut, float[] modelViewOut) {
        recomputeBasis();
        float aspect = Math.max(1.0f, viewportWidth) / Math.max(1.0f, (float) viewportHeight);
        buildPerspectiveMatrix(DEFAULT_FOV_DEGREES, aspect, getNearClip(), getFarClip(), projOut);
        buildLookAtMatrix(eyeX, eyeY, eyeZ, centerX, centerY, centerZ, modelViewOut);
    }

    private void recomputeBasis() {
        double azRad = Math.toRadians(azimuthDeg);
        double elRad = Math.toRadians(elevationDeg);
        double cosEl = Math.cos(elRad);
        double sinEl = Math.sin(elRad);

        eyeX = centerX + (float) (Math.cos(azRad) * cosEl * distance);
        eyeY = centerY + (float) (sinEl * distance);
        eyeZ = centerZ + (float) (Math.sin(azRad) * cosEl * distance);

        // forward = normalize(center - eye)
        float fx = centerX - eyeX;
        float fy = centerY - eyeY;
        float fz = centerZ - eyeZ;
        float fLen = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fLen > 1.0e-6f) {
            fx /= fLen;
            fy /= fLen;
            fz /= fLen;
        } else {
            fx = 0; fy = 0; fz = -1;
        }
        forwardX = fx;
        forwardY = fy;
        forwardZ = fz;

        // right = normalize(cross(forward, (0,1,0))) = (-fz, 0, fx)
        float rx = -fz;
        float ry = 0.0f;
        float rz = fx;
        float rLen = (float) Math.sqrt(rx * rx + rz * rz);
        if (rLen > 1.0e-6f) {
            rx /= rLen;
            rz /= rLen;
        } else {
            rx = 1.0f;
            rz = 0.0f;
        }
        rightX = rx;
        rightY = ry;
        rightZ = rz;

        // up = cross(right, forward)
        upX = ry * fz - rz * fy;
        upY = rz * fx - rx * fz;
        upZ = rx * fy - ry * fx;
    }

    public static void buildPerspectiveMatrix(float fovDegrees, float aspect, float zNear, float zFar, float[] out) {
        for (int i = 0; i < 16; i++) {
            out[i] = 0.0f;
        }
        float f = (float) (1.0 / Math.tan(Math.toRadians(fovDegrees) * 0.5));
        out[0] = f / aspect;
        out[5] = f;
        out[10] = (zFar + zNear) / (zNear - zFar);
        out[11] = -1.0f;
        out[14] = (2.0f * zFar * zNear) / (zNear - zFar);
    }

    private void buildLookAtMatrix(float ex, float ey, float ez, float cx, float cy, float cz, float[] out) {
        float sx = rightX, sy = rightY, sz = rightZ;
        float ux = upX, uy = upY, uz = upZ;
        float fx = forwardX, fy = forwardY, fz = forwardZ;

        out[0] = sx;  out[4] = sy;  out[8]  = sz;  out[12] = -(sx * ex + sy * ey + sz * ez);
        out[1] = ux;  out[5] = uy;  out[9]  = uz;  out[13] = -(ux * ex + uy * ey + uz * ez);
        out[2] = -fx; out[6] = -fy; out[10] = -fz; out[14] = (fx * ex + fy * ey + fz * ez);
        out[3] = 0f;  out[7] = 0f;  out[11] = 0f;  out[15] = 1.0f;
    }

    private static float clamp(float val, float min, float max) {
        return val < min ? min : (Math.min(val, max));
    }

    public float getEyeX() { return eyeX; }
    public float getEyeY() { return eyeY; }
    public float getEyeZ() { return eyeZ; }

    public float getCenterX() { return centerX; }
    public float getCenterY() { return centerY; }
    public float getCenterZ() { return centerZ; }

    public float getDistance() { return distance; }
    public float getTargetDistance() { return targetDistance; }
    public float getDefaultDistance() { return defaultDistance; }
    public float getBoundingRadius() { return boundingRadius; }

    public float getAzimuthDeg() { return azimuthDeg; }
    public float getElevationDeg() { return elevationDeg; }

    public float getRightX() { return rightX; }
    public float getRightY() { return rightY; }
    public float getRightZ() { return rightZ; }
    public float getUpX() { return upX; }
    public float getUpY() { return upY; }
    public float getUpZ() { return upZ; }
    public float getForwardX() { return forwardX; }
    public float getForwardY() { return forwardY; }
    public float getForwardZ() { return forwardZ; }
}
