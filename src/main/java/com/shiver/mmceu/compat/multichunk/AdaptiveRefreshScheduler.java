package com.shiver.mmceu.compat.multichunk;

import com.shiver.mmceu.core.config.MMCEUConfig;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Logarithmic backoff snapshot refresh scheduler matching ModularMachinery-Addons semantics.
 * Starts at {@code minIntervalMs} after a successful operation and backs off toward {@code maxIntervalMs}.
 */
public final class AdaptiveRefreshScheduler {
    private final LongSupplier clockMs;
    private final LongSupplier minIntervalMs;
    private final LongSupplier maxIntervalMs;
    private volatile long lastSuccessMs;
    private volatile long lastRefreshMs;

    public AdaptiveRefreshScheduler() {
        this(
                System::currentTimeMillis,
                () -> Math.max(50L, MMCEUConfig.current.hatches.multiChunkMinIntervalMs),
                () -> Math.max(
                        Math.max(50L, MMCEUConfig.current.hatches.multiChunkMinIntervalMs),
                        MMCEUConfig.current.hatches.multiChunkMaxIntervalMs));
    }

    public AdaptiveRefreshScheduler(LongSupplier clockMs, long minIntervalMs, long maxIntervalMs) {
        this(clockMs, () -> minIntervalMs, () -> maxIntervalMs);
    }

    public AdaptiveRefreshScheduler(
            LongSupplier clockMs, LongSupplier minIntervalMs, LongSupplier maxIntervalMs) {
        this.clockMs = Objects.requireNonNull(clockMs);
        this.minIntervalMs = Objects.requireNonNull(minIntervalMs);
        this.maxIntervalMs = Objects.requireNonNull(maxIntervalMs);
    }

    public void recordSuccess() {
        this.lastSuccessMs = clockMs.getAsLong();
    }

    public void markRefreshed() {
        this.lastRefreshMs = clockMs.getAsLong();
    }

    public long computeIntervalMs(long elapsedSinceSuccessMs) {
        long min = Math.max(1L, minIntervalMs.getAsLong());
        long max = Math.max(min, maxIntervalMs.getAsLong());
        if (elapsedSinceSuccessMs <= 0L) {
            return min;
        }
        if (elapsedSinceSuccessMs >= max) {
            return max;
        }
        double ratio = Math.log1p((double) elapsedSinceSuccessMs) / Math.log1p((double) max);
        return min + (long) (ratio * (double) (max - min));
    }

    public boolean isRefreshDue() {
        long now = clockMs.getAsLong();
        if (lastRefreshMs == 0L) {
            return true;
        }
        long interval = computeIntervalMs(now - lastSuccessMs);
        return now - lastRefreshMs >= interval;
    }

    public long nextRefreshTimestampMs() {
        long now = clockMs.getAsLong();
        long interval = computeIntervalMs(now - lastSuccessMs);
        return lastRefreshMs + interval;
    }

    public long secondsUntilNextRefresh() {
        long remaining = Math.max(0L, nextRefreshTimestampMs() - clockMs.getAsLong());
        return remaining / 1000L;
    }
}
