package com.shiver.mmceu.structure.spec;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.machine.component.ModifierLedger.Factor;
import com.shiver.mmceu.structure.compiled.HorizontalRotation;
import java.util.*;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

public final class StructureModifierSpec {
    public final String name;
    public final Map<BlockPos, BlockMatcher> cells;
    public final List<Factor> factors;
    private final List<ResourceLocation> targets;
    private final int pattern, direction, repeat;
    private final boolean cap;

    public StructureModifierSpec(String name, Map<BlockPos, BlockMatcher> cells, List<Factor> factors) {
        this(name, cells, factors, Collections.emptyList());
    }

    public StructureModifierSpec(
            String name, Map<BlockPos, BlockMatcher> cells, List<Factor> factors, List<ResourceLocation> targets) {
        this(name, cells, factors, targets, -1, 0, 0, false);
    }

    private StructureModifierSpec(
            String name,
            Map<BlockPos, BlockMatcher> cells,
            List<Factor> factors,
            List<ResourceLocation> targets,
            int pattern,
            int direction,
            int repeat,
            boolean cap) {
        if (cells.isEmpty() || !targets.isEmpty() && targets.size() != factors.size()) {
            throw new IllegalArgumentException("Invalid modifier cells or targets");
        }
        this.pattern = pattern;
        this.direction = direction;
        this.repeat = repeat;
        this.cap = cap;
        this.name = name == null ? "" : name;
        Map<BlockPos, BlockMatcher> copy = new LinkedHashMap<>();
        cells.forEach((pos, matcher) -> copy.put(pos.toImmutable(), Objects.requireNonNull(matcher)));
        this.cells = Collections.unmodifiableMap(copy);
        this.factors = Collections.unmodifiableList(new ArrayList<>(factors));
        this.targets = Collections.unmodifiableList(new ArrayList<>(targets));
    }

    StructureModifierSpec atSegment(int index, DynamicPatternSpec path, int d, int r, boolean end) {
        int x = path.startX + r * path.stepX(d),
                y = path.startY + r * path.stepY(d),
                z = path.startZ + r * path.stepZ(d);
        Map<BlockPos, BlockMatcher> offsets = new LinkedHashMap<>();
        cells.forEach((pos, matcher) -> offsets.put(pos.add(x, y, z), matcher));
        return new StructureModifierSpec(name, offsets, factors, targets, index, d, r, end);
    }

    public boolean activeAt(int[] counts, int[] directions) {
        return pattern < 0
                || directions[pattern] == direction && (cap ? repeat == counts[pattern] : repeat < counts[pattern]);
    }

    StructureModifierSpec resolve(ResourceTypeRegistry types) {
        if (targets.isEmpty()) {
            return this;
        }
        List<Factor> resolved = new ArrayList<>();
        for (int i = 0; i < factors.size(); i++) {
            ResourceLocation target = targets.get(i);
            int ordinal = target == null ? 0 : types.ordinalOf(target);
            if (ordinal < 0 || ordinal >= types.size()) {
                throw new IllegalArgumentException("Unknown resource " + target);
            }
            Factor f = factors.get(i);
            resolved.add(new Factor(
                    ordinal,
                    f.input,
                    f.output,
                    f.duration,
                    f.durationAdd,
                    f.inputAdd,
                    f.outputAdd,
                    f.inputChanceAdd,
                    f.outputChanceAdd,
                    f.inputChanceScale,
                    f.outputChanceScale));
        }
        return new StructureModifierSpec(
                name, cells, resolved, Collections.emptyList(), pattern, direction, repeat, cap);
    }

    public StructureModifierSpec rotate(HorizontalRotation rotation) {
        if (rotation == HorizontalRotation.NORTH) {
            return this;
        }
        Map<BlockPos, BlockMatcher> rotated = new LinkedHashMap<>();
        cells.forEach((pos, matcher) -> rotated.put(pos.rotate(rotation.rotation), matcher.rotated(rotation.rotation)));
        return new StructureModifierSpec(name, rotated, factors, targets, pattern, direction, repeat, cap);
    }

    public boolean matches(StructureAccess world, BlockPos origin) {
        for (Map.Entry<BlockPos, BlockMatcher> entry : cells.entrySet()) {
            BlockPos p = entry.getKey();
            int x = origin.getX() + p.getX(), y = origin.getY() + p.getY(), z = origin.getZ() + p.getZ();
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                return false;
            }
            BlockMatcher m = entry.getValue();
            if (m.match(
                            world,
                            x,
                            y,
                            z,
                            world.getBlockState(x, y, z),
                            m.requiresTileNbt() ? world.getTileNbt(x, y, z) : null)
                    != null) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof StructureModifierSpec other
                && name.equals(other.name)
                && cells.equals(other.cells)
                && factors.equals(other.factors)
                && targets.equals(other.targets)
                && pattern == other.pattern
                && direction == other.direction
                && repeat == other.repeat
                && cap == other.cap;
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, cells, factors, targets, pattern, direction, repeat, cap);
    }
}
