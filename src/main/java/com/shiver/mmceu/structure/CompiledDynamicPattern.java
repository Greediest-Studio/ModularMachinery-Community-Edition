package com.shiver.mmceu.structure;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureDiagnostic;

import javax.annotation.Nullable;
import java.util.Arrays;

/** One rotated slice shared by all repetitions. Repeat indices are zero based. */
public final class CompiledDynamicPattern {
    public final String name;
    public final int startX, startY, startZ, dx, dy, dz, minRepeats, maxRepeats;
    public final RepeatableSlice slice;
    private final BlockMatcher[] palette;

    CompiledDynamicPattern(DynamicPatternSpec spec, HorizontalRotation rotation, int[] indices, BlockMatcher[] palette) {
        name = spec.name;
        startX = rotation.x(spec.startX, spec.startZ);
        startY = spec.startY;
        startZ = rotation.z(spec.startX, spec.startZ);
        dx = rotation.x(spec.dx, spec.dz);
        dy = spec.dy;
        dz = rotation.z(spec.dx, spec.dz);
        minRepeats = spec.minRepeats;
        maxRepeats = spec.maxRepeats;
        slice = new RepeatableSlice(spec.slice, rotation, indices);
        this.palette = palette;
    }

    public void checkRepeats(int repeats) {
        if (repeats < minRepeats || repeats > maxRepeats) throw new IllegalArgumentException("Invalid repeats for " + name);
    }

    private void checkIndex(int repeat) {
        if (repeat < 0 || repeat >= maxRepeats) throw new IndexOutOfBoundsException("Repeat " + repeat);
    }

    public int offsetX(int repeat) { checkIndex(repeat); return startX + repeat * dx; }
    public int offsetY(int repeat) { checkIndex(repeat); return startY + repeat * dy; }
    public int offsetZ(int repeat) { checkIndex(repeat); return startZ + repeat * dz; }

    public int paletteIndexAt(int x, int y, int z, int repeats) {
        checkRepeats(repeats);
        for (int i = 0; i < repeats; i++) {
            int index = slice.paletteIndexAt(x - offsetX(i), y - offsetY(i), z - offsetZ(i));
            if (index >= 0) return index;
        }
        return -1;
    }

    /** The returned slot retains its slice-local coordinates. */
    @Nullable public FunctionalSlot slotAt(int x, int y, int z, int repeats) {
        checkRepeats(repeats);
        for (int i = 0; i < repeats; i++) {
            FunctionalSlot slot = slice.functionalSlots.at(x - offsetX(i), y - offsetY(i), z - offsetZ(i));
            if (slot != null) return slot;
        }
        return null;
    }

    public void validateSlice(StructureAccess world, int originX, int originY, int originZ, int repeat,
                              StructureDiagnostic.Builder faults) {
        int x = originX + offsetX(repeat), y = originY + offsetY(repeat), z = originZ + offsetZ(repeat);
        for (int i = 0; i < slice.size(); i++) {
            CompiledStructure.checkCell(world, x + slice.x(i), y + slice.y(i), z + slice.z(i),
                    palette[slice.paletteIndex(i)], faults);
        }
    }

    public static final class RepeatableSlice {
        // Signed offsets biased by 160, sorted before publication. The low 32 bits hold a global ID.
        private final long[] cells;
        public final FunctionalSlotTable functionalSlots;

        private RepeatableSlice(StructureBlueprint.Cells source, HorizontalRotation rotation, int[] indices) {
            cells = new long[source.size()];
            for (int i = 0; i < cells.length; i++) {
                int x = source.x(i), z = source.z(i);
                cells[i] = key(rotation.x(x, z), source.y(i), rotation.z(x, z)) | indices[source.paletteIndex(i)];
            }
            Arrays.sort(cells);
            functionalSlots = new FunctionalSlotTable(source.slots, rotation, indices);
        }

        private static long key(int x, int y, int z) {
            return ((long) (x + 160) << 50) | ((long) (y + 160) << 41) | ((long) (z + 160) << 32);
        }

        public int size() { return cells.length; }
        public int x(int i) { return (int) (cells[i] >>> 50) - 160; }
        public int y(int i) { return (int) (cells[i] >>> 41 & 511) - 160; }
        public int z(int i) { return (int) (cells[i] >>> 32 & 511) - 160; }
        public int paletteIndex(int i) { return (int) cells[i]; }

        public int paletteIndexAt(int x, int y, int z) {
            if (x <= -160 || x >= 160 || y <= -160 || y >= 160 || z <= -160 || z >= 160) return -1;
            long key = key(x, y, z);
            int i = Arrays.binarySearch(cells, key);
            if (i < 0) i = ~i;
            return i < cells.length && (cells[i] & 0xffffffff00000000L) == key ? paletteIndex(i) : -1;
        }
    }
}
