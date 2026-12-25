package com.shiver.mmceu.structure.compiled;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.Arrays;
import javax.annotation.Nullable;
import net.minecraft.util.EnumFacing;

public final class CompiledDynamicPattern {
    public final String name;
    public final int startX, startY, startZ, dx, dy, dz, minRepeats, maxRepeats;
    public final RepeatableSlice slice, end;
    public final EnumFacing facing;
    private final CompiledDynamicPattern[] directions;
    private final BlockMatcher[] palette;

    static CompiledDynamicPattern compile(
            DynamicPatternSpec spec, HorizontalRotation rotation, int[] bodyIds, int[] endIds, BlockMatcher[] palette) {
        RepeatableSlice body = new RepeatableSlice(spec.slice, rotation, bodyIds, palette);
        RepeatableSlice end = spec.end == null ? null : new RepeatableSlice(spec.end, rotation, endIds, palette);
        CompiledDynamicPattern[] paths = new CompiledDynamicPattern[spec.directions()];
        for (int d = 0; d < paths.length; d++) {
            paths[d] = new CompiledDynamicPattern(spec, rotation, body, end, palette, paths, d);
        }
        return paths[0];
    }

    private CompiledDynamicPattern(
            DynamicPatternSpec spec,
            HorizontalRotation rotation,
            RepeatableSlice body,
            RepeatableSlice end,
            BlockMatcher[] palette,
            CompiledDynamicPattern[] paths,
            int d) {
        name = spec.name;
        startX = rotation.x(spec.startX, spec.startZ);
        startY = spec.startY;
        startZ = rotation.z(spec.startX, spec.startZ);
        dx = rotation.x(spec.stepX(d), spec.stepZ(d));
        dy = spec.stepY(d);
        dz = rotation.z(spec.stepX(d), spec.stepZ(d));
        facing = spec.faces.isEmpty() ? rotation.facing : rotation.rotation.rotate(spec.faces.get(d));
        minRepeats = spec.minRepeats;
        maxRepeats = spec.maxRepeats;
        slice = body;
        this.end = end;
        this.palette = palette;
        directions = paths;
    }

    public int directionCount() {
        return directions.length;
    }

    public CompiledDynamicPattern direction(int index) {
        return directions[index];
    }

    public int segmentCount(int repeats) {
        return repeats + (end == null ? 0 : 1);
    }

    public RepeatableSlice segment(int index, int repeats) {
        return index < repeats ? slice : end;
    }

    public interface SegmentVisitor {
        void visit(int direction, int repeat, int x, int y, int z, RepeatableSlice cells);
    }

    public void visitPossible(SegmentVisitor visitor) {
        for (int d = 0; d < directions.length; d++) {
            CompiledDynamicPattern path = directions[d];
            for (int r = 0; r < segmentCount(maxRepeats); r++) {
                int x = path.offsetX(r), y = path.offsetY(r), z = path.offsetZ(r);
                if (r < maxRepeats) {
                    visitor.visit(d, r, x, y, z, slice);
                }
                if (end != null && r >= minRepeats) {
                    visitor.visit(d, r, x, y, z, end);
                }
            }
        }
    }

    public void checkRepeats(int repeats) {
        if (repeats < minRepeats || repeats > maxRepeats) {
            throw new IllegalArgumentException("Invalid repeats for " + name);
        }
    }

    private void checkIndex(int repeat) {
        if (repeat < 0 || repeat >= segmentCount(maxRepeats)) {
            throw new IndexOutOfBoundsException("Repeat " + repeat);
        }
    }

    public int offsetX(int repeat) {
        checkIndex(repeat);
        return startX + repeat * dx;
    }

    public int offsetY(int repeat) {
        checkIndex(repeat);
        return startY + repeat * dy;
    }

    public int offsetZ(int repeat) {
        checkIndex(repeat);
        return startZ + repeat * dz;
    }

    public int paletteIndexAt(int x, int y, int z, int repeats) {
        checkRepeats(repeats);
        for (int i = 0; i < segmentCount(repeats); i++) {
            RepeatableSlice slice = segment(i, repeats);
            int index = slice.paletteIndexAt(x - offsetX(i), y - offsetY(i), z - offsetZ(i));
            if (index >= 0) {
                return index;
            }
        }
        return -1;
    }

    @Nullable
    public FunctionalSlot slotAt(int x, int y, int z, int repeats) {
        checkRepeats(repeats);
        for (int i = 0; i < segmentCount(repeats); i++) {
            RepeatableSlice slice = segment(i, repeats);
            FunctionalSlot slot = slice.functionalSlots.at(x - offsetX(i), y - offsetY(i), z - offsetZ(i));
            if (slot != null) {
                return slot;
            }
        }
        return null;
    }

    public void validateSlice(
            StructureAccess world,
            int originX,
            int originY,
            int originZ,
            int repeat,
            StructureDiagnostic.Builder faults) {
        validate(world, originX, originY, originZ, repeat, slice, faults);
    }

    public void validateEnd(
            StructureAccess world,
            int originX,
            int originY,
            int originZ,
            int repeats,
            StructureDiagnostic.Builder faults) {
        checkRepeats(repeats);
        if (end != null) {
            validate(world, originX, originY, originZ, repeats, end, faults);
        }
    }

    private void validate(
            StructureAccess world,
            int originX,
            int originY,
            int originZ,
            int repeat,
            RepeatableSlice slice,
            StructureDiagnostic.Builder faults) {
        int x = originX + offsetX(repeat), y = originY + offsetY(repeat), z = originZ + offsetZ(repeat);
        for (int i = 0; i < slice.size(); i++) {
            CompiledStructure.checkCell(
                    world, x + slice.x(i), y + slice.y(i), z + slice.z(i), palette[slice.paletteIndex(i)], faults);
        }
    }

    public static final class RepeatableSlice {
        private final long[] cells;
        public final FunctionalSlotTable functionalSlots;
        final int[] stated;
        private final int[] colorable;

        public int colorableCount() {
            return colorable.length;
        }

        public int colorable(int i) {
            return colorable[i];
        }

        private RepeatableSlice(
                StructureBlueprint.Cells source, HorizontalRotation rotation, int[] indices, BlockMatcher[] palette) {
            cells = new long[source.size()];
            for (int i = 0; i < cells.length; i++) {
                int x = source.x(i), z = source.z(i);
                cells[i] = key(rotation.x(x, z), source.y(i), rotation.z(x, z)) | indices[source.paletteIndex(i)];
            }
            Arrays.sort(cells);
            IntArrayList components = new IntArrayList(), colors = new IntArrayList();
            for (int j = 0; j < cells.length; j++) {
                BlockMatcher matcher = palette[paletteIndex(j)];
                if (matcher.acceptsStatedComponent()) {
                    components.add(j);
                }
                if (matcher.acceptsColorable()) {
                    colors.add(j);
                }
            }
            stated = components.toIntArray();
            colorable = colors.toIntArray();
            functionalSlots = new FunctionalSlotTable(source.slots, rotation, indices);
        }

        private static long key(int x, int y, int z) {
            return ((long) (x + 160) << 50) | ((long) (y + 160) << 41) | ((long) (z + 160) << 32);
        }

        public int size() {
            return cells.length;
        }

        public int x(int i) {
            return (int) (cells[i] >>> 50) - 160;
        }

        public int y(int i) {
            return (int) (cells[i] >>> 41 & 511) - 160;
        }

        public int z(int i) {
            return (int) (cells[i] >>> 32 & 511) - 160;
        }

        public int paletteIndex(int i) {
            return (int) cells[i];
        }

        public int paletteIndexAt(int x, int y, int z) {
            if (x <= -160 || x >= 160 || y <= -160 || y >= 160 || z <= -160 || z >= 160) {
                return -1;
            }
            long key = key(x, y, z);
            int i = Arrays.binarySearch(cells, key);
            if (i < 0) {
                i = ~i;
            }
            return i < cells.length && (cells[i] & 0xffffffff00000000L) == key ? paletteIndex(i) : -1;
        }
    }
}
