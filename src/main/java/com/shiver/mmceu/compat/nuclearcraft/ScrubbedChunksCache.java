package com.shiver.mmceu.compat.nuclearcraft;

import java.util.Collection;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.util.math.ChunkPos;

public final class ScrubbedChunksCache {
    public static final class Key {
        public final int dimensionId;
        public final long chunkPosLong;

        public Key(int dimensionId, long chunkPosLong) {
            this.dimensionId = dimensionId;
            this.chunkPosLong = chunkPosLong;
        }

        public static Key of(int dimensionId, ChunkPos pos) {
            return new Key(dimensionId, ChunkPos.asLong(pos.x, pos.z));
        }

        public static Key of(int dimensionId, long chunkPosLong) {
            return new Key(dimensionId, chunkPosLong);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Key key)) return false;
            return dimensionId == key.dimensionId && chunkPosLong == key.chunkPosLong;
        }

        @Override
        public int hashCode() {
            return 31 * dimensionId + Long.hashCode(chunkPosLong);
        }
    }

    private static final ConcurrentHashMap<Key, AtomicInteger> CACHE = new ConcurrentHashMap<>();

    private ScrubbedChunksCache() {}

    public static void addChunks(Collection<Key> keys) {
        for (Key key : keys) {
            CACHE.compute(key, (k, existing) -> {
                if (existing == null) {
                    return new AtomicInteger(1);
                }
                existing.incrementAndGet();
                return existing;
            });
        }
    }

    public static void removeChunks(Collection<Key> keys) {
        for (Key key : keys) {
            CACHE.computeIfPresent(key, (k, existing) -> existing.decrementAndGet() <= 0 ? null : existing);
        }
    }

    public static boolean isChunkScrubbed(int dimensionId, ChunkPos pos) {
        if (pos == null || CACHE.isEmpty()) {
            return false;
        }
        return isChunkScrubbed(dimensionId, ChunkPos.asLong(pos.x, pos.z));
    }

    public static boolean isChunkScrubbed(int dimensionId, long chunkPosLong) {
        if (CACHE.isEmpty()) {
            return false;
        }
        AtomicInteger count = CACHE.get(new Key(dimensionId, chunkPosLong));
        return count != null && count.get() > 0;
    }

    public static boolean isChunkScrubbed(Key key) {
        if (CACHE.isEmpty()) {
            return false;
        }
        AtomicInteger count = CACHE.get(key);
        return count != null && count.get() > 0;
    }

    public static void clearDimension(int dimensionId) {
        if (CACHE.isEmpty()) {
            return;
        }
        CACHE.keySet().removeIf(k -> k.dimensionId == dimensionId);
    }

    public static int activeChunkCount() {
        return CACHE.size();
    }

    public static void clear() {
        CACHE.clear();
    }
}
