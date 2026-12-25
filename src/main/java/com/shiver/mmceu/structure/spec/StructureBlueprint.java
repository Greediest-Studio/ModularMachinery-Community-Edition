package com.shiver.mmceu.structure.spec;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.structure.compiled.MatcherPalette;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;

public final class StructureBlueprint {
    public static final int MAX_EDGE = 160;
    public final Cells core;
    public final List<DynamicPatternSpec> patterns;
    public final List<StructureModifierSpec> modifiers;

    private StructureBlueprint(StructureBlueprint source, List<StructureModifierSpec> resolved) {
        core = source.core;
        patterns = source.patterns;
        modifiers = Collections.unmodifiableList(resolved);
    }

    public StructureBlueprint resolveModifiers(ResourceTypeRegistry types) {
        if (modifiers.isEmpty()) {
            return this;
        }
        List<StructureModifierSpec> resolved = new ArrayList<>(modifiers.size());
        for (StructureModifierSpec spec : modifiers) {
            resolved.add(spec.resolve(types));
        }
        return new StructureBlueprint(this, resolved);
    }

    private StructureBlueprint(Builder builder) {
        core = new Cells(builder);
        patterns = Collections.unmodifiableList(new ArrayList<>(builder.patterns));
        List<StructureModifierSpec> specs = new ArrayList<>(builder.modifiers);
        for (int i = 0; i < patterns.size(); i++) {
            DynamicPatternSpec path = patterns.get(i);
            if (path.slice.modifiers.isEmpty() && (path.end == null || path.end.modifiers.isEmpty())) {
                continue;
            }
            for (int d = 0; d < path.directions(); d++) {
                for (int r = 0; r < path.maxRepeats; r++) {
                    for (StructureModifierSpec spec : path.slice.modifiers) {
                        specs.add(spec.atSegment(i, path, d, r, false));
                    }
                }
                if (path.end != null) {
                    for (int r = path.minRepeats; r <= path.maxRepeats; r++) {
                        for (StructureModifierSpec spec : path.end.modifiers) {
                            specs.add(spec.atSegment(i, path, d, r, true));
                        }
                    }
                }
            }
        }
        modifiers = Collections.unmodifiableList(specs);
        if (core.size() == 0 && patterns.isEmpty()) {
            throw new IllegalArgumentException("Empty blueprint");
        }
        Set<String> names = new HashSet<>();
        Bounds bounds = new Bounds();
        for (DynamicPatternSpec pattern : patterns) {
            if (!names.add(pattern.name)) {
                throw new IllegalArgumentException("Duplicate slice " + pattern.name);
            }
        }
        for (StructureModifierSpec spec : modifiers) {
            for (BlockPos pos : spec.cells.keySet()) {
                if (pos.equals(BlockPos.ORIGIN)) {
                    throw new IllegalArgumentException("Modifier overlaps controller");
                }
                bounds.include(pos.getX(), pos.getY(), pos.getZ());
            }
        }
        core.visit(0, 0, 0, bounds::include);
        for (DynamicPatternSpec p : patterns) {
            for (int d = 0; d < p.directions(); d++) {
                visitExtents(p, d, bounds::include);
            }
        }
        BitSet occupied = new BitSet();
        occupied.set(bounds.index(0, 0, 0));
        core.visit(0, 0, 0, bounds.reserve(occupied));
        for (DynamicPatternSpec p : patterns) {
            BitSet possible = new BitSet();
            BitSet prefix = new BitSet();
            BitSet cap = new BitSet();
            for (int d = 0; d < p.directions(); d++) {
                prefix.clear();
                PositionConsumer body = bounds.reserve(prefix);
                PositionConsumer end = bounds.reserve(cap);
                for (int i = 0; i <= p.maxRepeats; i++) {
                    int x = p.startX + i * p.stepX(d), y = p.startY + i * p.stepY(d), z = p.startZ + i * p.stepZ(d);
                    if (p.end != null && i >= p.minRepeats) {
                        cap.clear();
                        p.end.visit(x, y, z, end);
                        if (cap.intersects(prefix)) {
                            throw new IllegalArgumentException("End overlaps body " + p.name);
                        }
                        possible.or(cap);
                    }
                    if (i < p.maxRepeats) {
                        p.slice.visit(x, y, z, body);
                    }
                }
                possible.or(prefix);
            }
            if (occupied.intersects(possible)) {
                throw new IllegalArgumentException("Occupied cell in " + p.name);
            }
            occupied.or(possible);
        }
    }

    public boolean sameLayout(StructureBlueprint other) {
        if (this == other) {
            return true;
        }
        if (!modifiers.equals(other.modifiers)) {
            return false;
        }
        if (patterns.size() != other.patterns.size() || !core.sameLayout(other.core)) {
            return false;
        }
        for (int i = 0; i < patterns.size(); i++) {
            DynamicPatternSpec a = patterns.get(i), b = other.patterns.get(i);
            if (!a.name.equals(b.name)
                    || a.startX != b.startX
                    || a.startY != b.startY
                    || a.startZ != b.startZ
                    || a.dx != b.dx
                    || a.dy != b.dy
                    || a.dz != b.dz
                    || a.minRepeats != b.minRepeats
                    || a.maxRepeats != b.maxRepeats
                    || !a.slice.sameLayout(b.slice)
                    || a.explicitStep != b.explicitStep
                    || !a.faces.equals(b.faces)
                    || (a.end == null ? b.end != null : b.end == null || !a.end.sameLayout(b.end))) {
                return false;
            }
        }
        return true;
    }

    private interface PositionConsumer {
        void accept(int x, int y, int z);
    }

    private static void visitExtents(DynamicPatternSpec p, int d, PositionConsumer include) {
        p.slice.visit(p.startX, p.startY, p.startZ, include);
        int last = p.maxRepeats - 1;
        p.slice.visit(
                p.startX + last * p.stepX(d), p.startY + last * p.stepY(d), p.startZ + last * p.stepZ(d), include);
        if (p.end != null) {
            p.end.visit(
                    p.startX + p.minRepeats * p.stepX(d),
                    p.startY + p.minRepeats * p.stepY(d),
                    p.startZ + p.minRepeats * p.stepZ(d),
                    include);
            p.end.visit(
                    p.startX + p.maxRepeats * p.stepX(d),
                    p.startY + p.maxRepeats * p.stepY(d),
                    p.startZ + p.maxRepeats * p.stepZ(d),
                    include);
        }
    }

    private static final class Bounds {
        PositionConsumer reserve(BitSet occupied) {
            return (x, y, z) -> {
                int index = index(x, y, z);
                if (occupied.get(index)) {
                    throw new IllegalArgumentException("Occupied cell " + x + "," + y + "," + z);
                }
                occupied.set(index);
            };
        }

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

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder extends Placements<Builder> {
        private final List<DynamicPatternSpec> patterns = new ArrayList<>();

        private Builder() {}

        @Override
        Builder self() {
            return this;
        }

        public Builder dynamic(DynamicPatternSpec pattern) {
            patterns.add(Objects.requireNonNull(pattern));
            return this;
        }

        public StructureBlueprint build() {
            return new StructureBlueprint(this);
        }
    }

    public static final class Cells {
        private final int[] positions, indices;
        private final BlockMatcher[] palette;
        public final List<FunctionalSlot> slots;

        final List<StructureModifierSpec> modifiers;

        Cells(Placements<?> source) {
            modifiers = Collections.unmodifiableList(new ArrayList<>(source.modifiers));
            positions = source.positions.toIntArray();
            indices = source.indices.toIntArray();
            BlockMatcher[] base = source.palette.freeze();
            if (modifiers.isEmpty()) {
                palette = base;
                slots = Collections.unmodifiableList(new ArrayList<>(source.slots.values()));
                return;
            }
            Int2ObjectLinkedOpenHashMap<BlockMatcher> alternatives = new Int2ObjectLinkedOpenHashMap<>();
            for (StructureModifierSpec spec : modifiers) {
                spec.cells.forEach((p, matcher) -> {
                    int pos = Placements.pack(p.getX(), p.getY(), p.getZ());
                    BlockMatcher old = alternatives.get(pos);
                    alternatives.put(pos, old == null ? matcher : old.or(matcher));
                });
            }
            MatcherPalette merged = new MatcherPalette();
            List<FunctionalSlot> roles = new ArrayList<>();
            for (int i = 0; i < positions.length; i++) {
                BlockMatcher original = base[indices[i]], other = alternatives.get(positions[i]);
                indices[i] = merged.index(other == null ? original : original.or(other));
                FunctionalSlot slot = source.slots.get(positions[i]);
                if (slot != null) {
                    roles.add(new FunctionalSlot(
                            slot.rx,
                            slot.ry,
                            slot.rz,
                            slot.kind,
                            indices[i],
                            slot.selectorTag,
                            slot.groupId,
                            slot.metadata()));
                }
            }
            palette = merged.freeze();
            slots = Collections.unmodifiableList(roles);
        }

        public int size() {
            return positions.length;
        }

        private boolean sameLayout(Cells other) {
            if (!java.util.Arrays.equals(positions, other.positions)
                    || !java.util.Arrays.equals(indices, other.indices)
                    || !java.util.Arrays.equals(palette, other.palette)
                    || slots.size() != other.slots.size()) {
                return false;
            }
            for (int i = 0; i < slots.size(); i++) {
                FunctionalSlot a = slots.get(i), b = other.slots.get(i);
                if (a.rx != b.rx
                        || a.ry != b.ry
                        || a.rz != b.rz
                        || a.kind != b.kind
                        || !Objects.equals(a.selectorTag, b.selectorTag)
                        || !Objects.equals(a.groupId, b.groupId)
                        || !Objects.equals(a.metadata(), b.metadata())) {
                    return false;
                }
            }
            return true;
        }

        public int x(int i) {
            return (positions[i] >>> 18) - MAX_EDGE;
        }

        public int y(int i) {
            return (positions[i] >>> 9 & 511) - MAX_EDGE;
        }

        public int z(int i) {
            return (positions[i] & 511) - MAX_EDGE;
        }

        public int paletteIndex(int i) {
            return indices[i];
        }

        public int paletteSize() {
            return palette.length;
        }

        public BlockMatcher matcher(int paletteIndex) {
            return palette[paletteIndex];
        }

        private void visit(int ox, int oy, int oz, PositionConsumer visitor) {
            for (int i = 0; i < size(); i++) {
                visitor.accept(ox + x(i), oy + y(i), oz + z(i));
            }
        }
    }

    static int coordinate(int value) {
        if (value <= -MAX_EDGE || value >= MAX_EDGE) {
            throw new IllegalArgumentException("Invalid offset " + value);
        }
        return value;
    }

    public abstract static class Placements<B extends Placements<B>> {
        final List<StructureModifierSpec> modifiers = new ArrayList<>();

        public B modifier(StructureModifierSpec spec) {
            modifiers.add(Objects.requireNonNull(spec));
            return self();
        }

        private final IntArrayList positions = new IntArrayList();
        private final IntArrayList indices = new IntArrayList();
        private final MatcherPalette palette = new MatcherPalette();
        private final Int2ObjectLinkedOpenHashMap<FunctionalSlot> slots = new Int2ObjectLinkedOpenHashMap<>();
        private Int2IntOpenHashMap byPosition;

        abstract B self();

        private static int pack(int x, int y, int z) {
            return ((coordinate(x) + MAX_EDGE) << 18) | ((coordinate(y) + MAX_EDGE) << 9) | (coordinate(z) + MAX_EDGE);
        }

        public B replace(
                int x,
                int y,
                int z,
                BlockMatcher matcher,
                @Nullable FunctionalSlotKind kind,
                @Nullable String tag,
                @Nullable Integer group,
                @Nullable NBTTagCompound metadata) {
            if (byPosition == null) {
                byPosition = new Int2IntOpenHashMap(positions.size());
                byPosition.defaultReturnValue(-1);
                for (int i = 0; i < positions.size(); i++) {
                    byPosition.put(positions.getInt(i), i);
                }
            }
            int packed = pack(x, y, z);
            int at = byPosition.get(packed);
            int index = palette.index(matcher);
            if (at < 0) {
                byPosition.put(packed, positions.size());
                positions.add(packed);
                indices.add(index);
            } else {
                indices.set(at, index);
            }
            if (kind == null) {
                slots.remove(packed);
            } else {
                slots.put(packed, new FunctionalSlot(x, y, z, kind, index, tag, group, metadata));
            }
            return self();
        }

        public B place(int x, int y, int z, BlockMatcher matcher) {
            int packed = pack(x, y, z);
            int index = palette.index(matcher);
            if (byPosition != null) {
                byPosition.put(packed, positions.size());
            }
            positions.add(packed);
            indices.add(index);
            return self();
        }

        public B slot(int x, int y, int z, BlockMatcher matcher, FunctionalSlotKind kind) {
            return slot(x, y, z, matcher, kind, null, null, null);
        }

        public B slot(
                int x,
                int y,
                int z,
                BlockMatcher matcher,
                FunctionalSlotKind kind,
                @Nullable String tag,
                @Nullable Integer group,
                @Nullable NBTTagCompound metadata) {
            Objects.requireNonNull(kind);
            place(x, y, z, matcher);
            slots.put(
                    pack(x, y, z),
                    new FunctionalSlot(x, y, z, kind, indices.getInt(indices.size() - 1), tag, group, metadata));
            return self();
        }
    }
}
