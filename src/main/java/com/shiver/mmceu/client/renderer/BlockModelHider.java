package com.shiver.mmceu.client.renderer;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Arrays;
import net.minecraft.util.math.BlockPos;

public final class BlockModelHider {
    public static final BlockModelHider CLIENT = new BlockModelHider();

    public static long section(int x, int y, int z) {
        return ((long) (x >> 4) << 42) | (((z >> 4) & 0x3fffffL) << 20) | ((y >> 4) & 0xfffffL);
    }

    public static int originX(long key) {
        return (int) (key >> 42) << 4;
    }

    public static int originY(long key) {
        return (int) (key << 44 >> 44) << 4;
    }

    public static int originZ(long key) {
        return (int) (key << 22 >> 42) << 4;
    }

    private static int index(int x, int y, int z) {
        return ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
    }

    private volatile Long2ObjectOpenHashMap<long[]> hiddenMasks = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Long2ObjectOpenHashMap<long[]>> byOwner = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Long2ObjectOpenHashMap<long[]>> bySection = new Long2ObjectOpenHashMap<>();

    public boolean isHidden(int x, int y, int z) {
        long[] mask = hiddenMasks.get(section(x, y, z));
        int bit = index(x, y, z);
        return mask != null && (mask[bit >>> 6] & (1L << bit)) != 0;
    }

    public synchronized LongSet hide(long owner, Iterable<? extends BlockPos> positions) {
        Long2ObjectOpenHashMap<long[]> masks = new Long2ObjectOpenHashMap<>();
        for (BlockPos pos : positions) {
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            long key = section(x, y, z);
            long[] mask = masks.get(key);
            if (mask == null) {
                masks.put(key, mask = new long[64]);
            }
            int bit = index(x, y, z);
            mask[bit >>> 6] |= 1L << bit;
        }
        return replace(owner, masks);
    }

    public synchronized LongSet remove(long owner) {
        return replace(owner, new Long2ObjectOpenHashMap<>());
    }

    private LongSet replace(long owner, Long2ObjectOpenHashMap<long[]> masks) {
        Long2ObjectOpenHashMap<long[]> previous = byOwner.remove(owner);
        LongSet affected = new LongOpenHashSet(masks.keySet());
        if (previous != null) {
            affected.addAll(previous.keySet());
        }
        if (!masks.isEmpty()) {
            byOwner.put(owner, masks);
        }
        LongSet dirty = new LongOpenHashSet();
        if (affected.isEmpty()) {
            return dirty;
        }
        Long2ObjectOpenHashMap<long[]> next = hiddenMasks.clone();
        for (LongIterator it = affected.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            Long2ObjectOpenHashMap<long[]> parts = bySection.get(key);
            if (parts == null) {
                bySection.put(key, parts = new Long2ObjectOpenHashMap<>());
            }
            if (masks.containsKey(key)) {
                parts.put(owner, masks.get(key));
            } else {
                parts.remove(owner);
            }

            long[] union = null;
            if (parts.isEmpty()) {
                bySection.remove(key);
            } else if (parts.size() == 1) {
                union = parts.values().iterator().next();
            } else {
                union = new long[64];
                for (long[] part : parts.values()) {
                    for (int i = 0; i < union.length; i++) {
                        union[i] |= part[i];
                    }
                }
            }
            if (!Arrays.equals(next.get(key), union)) {
                dirty.add(key);
                if (union == null) {
                    next.remove(key);
                } else {
                    next.put(key, union);
                }
            }
        }
        if (!dirty.isEmpty()) {
            hiddenMasks = next;
        }
        return dirty;
    }

    public synchronized void clear() {
        hiddenMasks = new Long2ObjectOpenHashMap<>();
        byOwner.clear();
        bySection.clear();
    }
}
