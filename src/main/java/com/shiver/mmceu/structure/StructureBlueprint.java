package com.shiver.mmceu.structure;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.nbt.NBTTagCompound;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The origin is the implicit controller. Only explicit requirements enter the compiled cell count. */
public final class StructureBlueprint {
    public static final int MAX_EDGE = 160;
    public final Cells core;
    public final List<DynamicPatternSpec> patterns;

    private StructureBlueprint(Builder builder) {
        core = new Cells(builder);
        patterns = Collections.unmodifiableList(new ArrayList<>(builder.patterns));
        if (core.size() == 0 && patterns.isEmpty()) throw new IllegalArgumentException("Empty blueprint");
        Set<String> names = new HashSet<>();
        Bounds bounds = new Bounds();
        for (DynamicPatternSpec pattern : patterns) {
            if (!names.add(pattern.name)) throw new IllegalArgumentException("Duplicate slice " + pattern.name);
        }
        visitAll(bounds::include);
        // Bounded even for dense input. Reserve the controller and check the entire maximum expansion.
        BitSet occupied = new BitSet();
        occupied.set(bounds.index(0, 0, 0));
        visitAll((x, y, z) -> {
            int index = bounds.index(x, y, z);
            if (occupied.get(index)) throw new IllegalArgumentException("Occupied cell " + x + "," + y + "," + z);
            occupied.set(index);
        });
    }

    private interface PositionConsumer { void accept(int x, int y, int z); }

    private void visitAll(PositionConsumer visitor) {
        core.visit(0, 0, 0, visitor);
        for (DynamicPatternSpec p : patterns) {
            for (int i = 0; i < p.maxRepeats; i++) {
                p.slice.visit(p.startX + p.dx * i, p.startY + p.dy * i, p.startZ + p.dz * i, visitor);
            }
        }
    }

    private static final class Bounds {
        private int minX, minY, minZ, maxX, maxY, maxZ;
        void include(int x, int y, int z) {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
            if (maxX - minX >= MAX_EDGE || maxY - minY >= MAX_EDGE || maxZ - minZ >= MAX_EDGE) {
                throw new IllegalArgumentException("Structure exceeds " + MAX_EDGE + " blocks on one axis");
            }
        }

        int index(int x, int y, int z) {
            return ((y - minY) * (maxZ - minZ + 1) + z - minZ) * (maxX - minX + 1) + x - minX;
        }
    }

    public static Builder builder() { return new Builder(); }

    public static final class Builder extends Placements<Builder> {
        private final List<DynamicPatternSpec> patterns = new ArrayList<>();
        private Builder() {}
        @Override Builder self() { return this; }

        public Builder dynamic(DynamicPatternSpec pattern) {
            patterns.add(Objects.requireNonNull(pattern));
            return this;
        }

        public StructureBlueprint build() { return new StructureBlueprint(this); }
    }

    /** Primitive source arrays, with metadata objects only for functional cells. */
    public static final class Cells {
        private final int[] positions, indices;
        private final BlockMatcher[] palette;
        public final List<FunctionalSlot> slots;

        Cells(Placements<?> source) {
            positions = source.positions.toIntArray();
            indices = source.indices.toIntArray();
            palette = source.palette.keySet().toArray(new BlockMatcher[0]);
            slots = Collections.unmodifiableList(new ArrayList<>(source.slots));
        }

        public int size() { return positions.length; }
        public int x(int i) { return (positions[i] >>> 18) - MAX_EDGE; }
        public int y(int i) { return (positions[i] >>> 9 & 511) - MAX_EDGE; }
        public int z(int i) { return (positions[i] & 511) - MAX_EDGE; }
        public int paletteIndex(int i) { return indices[i]; }
        public int paletteSize() { return palette.length; }
        public BlockMatcher matcher(int paletteIndex) { return palette[paletteIndex]; }

        private void visit(int ox, int oy, int oz, PositionConsumer visitor) {
            for (int i = 0; i < size(); i++) visitor.accept(ox + x(i), oy + y(i), oz + z(i));
        }
    }

    static int coordinate(int value) {
        if (value <= -MAX_EDGE || value >= MAX_EDGE) throw new IllegalArgumentException("Invalid offset " + value);
        return value;
    }

    public abstract static class Placements<B extends Placements<B>> {
        private final IntArrayList positions = new IntArrayList();
        private final IntArrayList indices = new IntArrayList();
        private final Map<BlockMatcher, Integer> palette = new LinkedHashMap<>();
        private final List<FunctionalSlot> slots = new ArrayList<>();

        abstract B self();

        public B place(int x, int y, int z, BlockMatcher matcher) {
            int packed = ((coordinate(x) + MAX_EDGE) << 18) | ((coordinate(y) + MAX_EDGE) << 9)
                    | (coordinate(z) + MAX_EDGE);
            Integer index = palette.get(Objects.requireNonNull(matcher));
            if (index == null) {
                index = palette.size();
                palette.put(matcher, index);
            }
            positions.add(packed);
            indices.add(index.intValue());
            return self();
        }

        public B slot(int x, int y, int z, BlockMatcher matcher, FunctionalSlotKind kind) {
            return slot(x, y, z, matcher, kind, null, null, null);
        }

        public B slot(int x, int y, int z, BlockMatcher matcher, FunctionalSlotKind kind,
                      @Nullable String tag, @Nullable Integer group, @Nullable NBTTagCompound metadata) {
            Objects.requireNonNull(kind);
            place(x, y, z, matcher);
            slots.add(new FunctionalSlot(x, y, z, kind, indices.getInt(indices.size() - 1), tag, group, metadata));
            return self();
        }
    }
}
