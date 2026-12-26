package com.shiver.mmceu.structure.compiled;

public final class StructureSection {
    public final int offsetX, offsetY, offsetZ, nonEmptyCount;
    private final long[] nonEmptyMask;
    public final boolean stateOnly;
    public final int uniformPalette;
    // Local indices of opposite corners, or -1 if this is not a filled cuboid.
    public final int boxMin, boxMax;
    private final short[] prefix;
    private final byte[] bytes;
    private final short[] shorts;
    private final int[] ints;

    private StructureSection(Builder builder) {
        offsetX = builder.x;
        offsetY = builder.y;
        offsetZ = builder.z;
        nonEmptyMask = builder.mask;
        stateOnly = builder.stateOnly;
        uniformPalette = builder.minIndex == builder.maxIndex ? builder.maxIndex : -1;
        prefix = builder.prefix;
        nonEmptyCount = builder.count;
        if (builder.volume() == nonEmptyCount) {
            boxMin = localIndex(builder.minX, builder.minY, builder.minZ);
            boxMax = localIndex(builder.maxX, builder.maxY, builder.maxZ);
        } else {
            boxMin = boxMax = -1;
        }
        bytes = builder.bytes;
        shorts = builder.shorts;
        ints = builder.ints;
    }

    public static int localIndex(int x, int y, int z) {
        return ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
    }

    public boolean contains(int index) {
        return index >= 0 && index < 4096 && (nonEmptyMask[index >>> 6] & (1L << index)) != 0;
    }

    public int paletteIndex(int index) {
        if (!contains(index)) {
            return -1;
        }
        return paletteAtRank(rank(nonEmptyMask, prefix, index));
    }

    public int paletteAtRank(int rank) {
        if (bytes != null) {
            return bytes[rank] & 255;
        }
        if (shorts != null) {
            return shorts[rank] & 65535;
        }
        return ints[rank];
    }

    public int indexWidth() {
        return bytes != null ? 1 : shorts != null ? 2 : 4;
    }

    private static int rank(long[] mask, short[] prefix, int index) {
        int word = index >>> 6;
        return prefix[word] + Long.bitCount(mask[word] & ((1L << index) - 1));
    }

    public int nextIndex(int from) {
        if (from < 0 || from >= 4096) {
            return -1;
        }
        int word = from >>> 6;
        long bits = nonEmptyMask[word] & (-1L << from);
        while (bits == 0) {
            if (++word == nonEmptyMask.length) {
                return -1;
            }
            bits = nonEmptyMask[word];
        }
        return (word << 6) + Long.numberOfTrailingZeros(bits);
    }

    static final class Builder {
        final int x, y, z;
        private final long[] mask = new long[64];
        private final short[] prefix = new short[64];
        private int count, maxIndex, minIndex = Integer.MAX_VALUE;
        private boolean stateOnly = true;
        private int minX = 15, minY = 15, minZ = 15, maxX, maxY, maxZ;
        private byte[] bytes;
        private short[] shorts;
        private int[] ints;

        Builder(int x, int y, int z) {
            this.x = x & ~15;
            this.y = y & ~15;
            this.z = z & ~15;
        }

        int volume() {
            return (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        }

        void mark(int index, int palette, boolean simple) {
            stateOnly &= simple;
            int lx = index & 15, ly = index >>> 8, lz = (index >>> 4) & 15;
            minX = Math.min(minX, lx);
            maxX = Math.max(maxX, lx);
            minY = Math.min(minY, ly);
            maxY = Math.max(maxY, ly);
            minZ = Math.min(minZ, lz);
            maxZ = Math.max(maxZ, lz);
            mask[index >>> 6] |= 1L << index;
            minIndex = Math.min(minIndex, palette);
            maxIndex = Math.max(maxIndex, palette);
        }

        void allocate() {
            for (int i = 0; i < mask.length; i++) {
                prefix[i] = (short) count;
                count += Long.bitCount(mask[i]);
            }
            if (maxIndex <= 255) {
                bytes = new byte[count];
            } else if (maxIndex <= 65535) {
                shorts = new short[count];
            } else {
                ints = new int[count];
            }
        }

        void put(int index, int palette) {
            int rank = rank(mask, prefix, index);
            if (bytes != null) {
                bytes[rank] = (byte) palette;
            } else if (shorts != null) {
                shorts[rank] = (short) palette;
            } else {
                ints[rank] = palette;
            }
        }

        StructureSection finish() {
            return new StructureSection(this);
        }
    }
}
