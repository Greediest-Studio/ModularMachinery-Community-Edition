package com.shiver.mmceu.compat.multichunk;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.util.math.ChunkPos;

public final class ChunkRangeReader {
    private ChunkRangeReader() {}

    public static long pack(int chunkX, int chunkZ) {
        return ChunkPos.asLong(chunkX, chunkZ);
    }

    public static int unpackX(long packed) {
        return (int) packed;
    }

    public static int unpackZ(long packed) {
        return (int) (packed >>> 32);
    }

    public static boolean isWithinRange(long packed, int centerX, int centerZ, int range) {
        int r = Math.max(0, range);
        int cx = unpackX(packed);
        int cz = unpackZ(packed);
        return Math.abs(cx - centerX) <= r && Math.abs(cz - centerZ) <= r;
    }

    public static int chunkCount(int range) {
        int side = Math.max(0, range) * 2 + 1;
        return side * side;
    }

    public static void forEachChunk(int centerX, int centerZ, int range, BiConsumer<Integer, Integer> consumer) {
        int r = Math.max(0, range);
        for (int x = centerX - r; x <= centerX + r; x++) {
            for (int z = centerZ - r; z <= centerZ + r; z++) {
                consumer.accept(x, z);
            }
        }
    }

    public static List<Long> collectChunkKeys(int centerX, int centerZ, int range) {
        int r = Math.max(0, range);
        List<Long> keys = new ArrayList<>(chunkCount(r));
        for (int x = centerX - r; x <= centerX + r; x++) {
            for (int z = centerZ - r; z <= centerZ + r; z++) {
                keys.add(pack(x, z));
            }
        }
        return keys;
    }
}
