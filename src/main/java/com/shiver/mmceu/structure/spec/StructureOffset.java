package com.shiver.mmceu.structure.spec;

/**
 * Controller-relative coordinates, ordered by Y, Z, X for bottom-up assembly.
 * The sign bit stays clear both here and when a palette index is appended.
 */
public final class StructureOffset {
    private static final int HORIZONTAL_BITS = 11;
    private static final int HORIZONTAL_MASK = (1 << HORIZONTAL_BITS) - 1;
    public static final int MAX_HORIZONTAL = HORIZONTAL_MASK >> 1;
    public static final int MAX_VERTICAL = 255;
    public static final int MAX_HEIGHT = MAX_VERTICAL + 1;
    public static final int MAX_WIDTH = 2 * MAX_HORIZONTAL + 1;

    private StructureOffset() {}

    public static void checkHeight(int minY, int maxY) {
        long height = (long) maxY - minY + 1;
        if (height > MAX_HEIGHT) {
            throw new IllegalArgumentException("Structure height " + height + " exceeds " + MAX_HEIGHT);
        }
    }

    public static boolean contains(int x, int y, int z) {
        return x >= -MAX_HORIZONTAL
                && x <= MAX_HORIZONTAL
                && z >= -MAX_HORIZONTAL
                && z <= MAX_HORIZONTAL
                && y >= -MAX_VERTICAL
                && y <= MAX_VERTICAL;
    }

    public static void check(int x, int y, int z) {
        if (!contains(x, y, z)) {
            throw new IllegalArgumentException("Invalid structure offset (" + x + ", " + y + ", " + z
                    + "). X/Z must be within +/-" + MAX_HORIZONTAL + ", Y within +/-" + MAX_VERTICAL);
        }
    }

    public static int pack(int x, int y, int z) {
        check(x, y, z);
        return ((y + MAX_VERTICAL) << (2 * HORIZONTAL_BITS))
                | ((z + MAX_HORIZONTAL) << HORIZONTAL_BITS)
                | (x + MAX_HORIZONTAL);
    }

    public static int x(int key) {
        return (key & HORIZONTAL_MASK) - MAX_HORIZONTAL;
    }

    public static int y(int key) {
        return (key >>> (2 * HORIZONTAL_BITS)) - MAX_VERTICAL;
    }

    public static int z(int key) {
        return ((key >>> HORIZONTAL_BITS) & HORIZONTAL_MASK) - MAX_HORIZONTAL;
    }

    public static long cellKey(int x, int y, int z) {
        return (long) pack(x, y, z) << 32;
    }
}
