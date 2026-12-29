package com.shiver.mmceu.core.network;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;

public final class SyncRateLimiter {
    private final Long2LongOpenHashMap lastSent = new Long2LongOpenHashMap();

    public boolean tryAcquire(long key, long currentTick, int minIntervalTicks) {
        if (minIntervalTicks < 0) {
            throw new IllegalArgumentException("Negative sync interval");
        }
        long last = lastSent.get(key);
        if ((last != 0 || lastSent.containsKey(key))
                && currentTick >= last
                && Long.compareUnsigned(currentTick - last, minIntervalTicks) < 0) {
            return false;
        }
        lastSent.put(key, currentTick);
        return true;
    }

    public void invalidate(long key) {
        lastSent.remove(key);
    }

    public int removeExpired(long currentTick, long retentionTicks) {
        if (retentionTicks < 0) {
            throw new IllegalArgumentException("Negative retention");
        }
        int before = lastSent.size();
        LongIterator times = lastSent.values().iterator();
        while (times.hasNext()) {
            long last = times.nextLong();
            if (currentTick < last || Long.compareUnsigned(currentTick - last, retentionTicks) >= 0) {
                times.remove();
            }
        }
        return before - lastSent.size();
    }
}
