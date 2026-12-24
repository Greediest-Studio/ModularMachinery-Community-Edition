package com.shiver.mmceu.client.renderer;

/** Distances in blocks. The near band samples once per rendered frame at 60 FPS. */
public final class RenderLodPolicy {
    private final double nearSq, middleSq;
    private final long middleInterval;

    public RenderLodPolicy() { this(48, 112, 50_000_000L); }

    public RenderLodPolicy(double near, double middle, long middleIntervalNanos) {
        if (!(near >= 0 && middle > near) || middleIntervalNanos <= 0) {
            throw new IllegalArgumentException("Invalid LOD bands");
        }
        nearSq = near * near;
        middleSq = middle * middle;
        middleInterval = middleIntervalNanos;
    }

    public int level(double distanceSq) {
        return distanceSq <= nearSq ? 0 : distanceSq <= middleSq ? 1 : 2;
    }

    public boolean due(int level, long now, long last) {
        return level < 2 && (last == Long.MIN_VALUE || now - last >=
                (level == 0 ? 1_000_000_000L / 60 : middleInterval));
    }
}
