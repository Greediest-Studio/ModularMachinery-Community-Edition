package com.shiver.mmceu.core.network;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.management.PlayerChunkMap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;

/** Server-thread only. Use one instance per dimension when using BlockPos.toLong() keys. */
public final class SyncRateLimiter {
    private final Long2LongOpenHashMap lastSent = new Long2LongOpenHashMap();

    /** Denied updates share the original deadline. A clock reset starts a fresh interval. */
    public boolean tryAcquire(long key, long currentTick, int minIntervalTicks) {
        if (minIntervalTicks < 0) {
            throw new IllegalArgumentException("Negative sync interval");
        }
        long last = lastSent.get(key);
        if ((last != 0 || lastSent.containsKey(key)) && currentTick >= last
                && Long.compareUnsigned(currentTick - last, minIntervalTicks) < 0) {
            return false;
        }
        lastSent.put(key, currentTick);
        return true;
    }

    public void invalidate(long key) {
        lastSent.remove(key);
    }

    /** Call periodically with a retention period at least as long as the longest sync interval. */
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

    /** Send an already coalesced update only to nearby players tracking this chunk. */
    public static int sendToTracking(WorldServer world, BlockPos pos, double radius, IMessage update) {
        if (!Double.isFinite(radius) || radius < 0) {
            throw new IllegalArgumentException("Invalid sync radius");
        }
        PlayerChunkMap chunks = world.getPlayerChunkMap();
        double limit = radius * radius;
        int sent = 0;
        for (int i = 0; i < world.playerEntities.size(); i++) {
            EntityPlayer player = world.playerEntities.get(i);
            if (player instanceof EntityPlayerMP target && !target.isDead
                    && target.getDistanceSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= limit
                    && chunks.isPlayerWatchingChunk(target, pos.getX() >> 4, pos.getZ() >> 4)) {
                MMCEUNetwork.CHANNEL.sendTo(update, target);
                sent++;
            }
        }
        return sent;
    }
}
