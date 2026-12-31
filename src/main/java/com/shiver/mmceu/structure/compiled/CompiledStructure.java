package com.shiver.mmceu.structure.compiled;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.api.structure.StructureDiagnostic.FaultKind;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import com.shiver.mmceu.structure.spec.StructureModifierSpec;
import com.shiver.mmceu.structure.spec.StructureOffset;
import com.shiver.mmceu.structure.validation.WorldStructureAccess;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

public final class CompiledStructure {
    public final EnumFacing facing;
    public final int minX, minY, minZ, maxX, maxY, maxZ;
    public final int totalBlockCount, maxBlockCount;
    public final boolean staticStateOnly;
    public final FunctionalSlotTable functionalSlots;
    public final boolean requiresTileNbt;
    private final BlockMatcher[] palette;
    private final StructureModifierSpec[] modifiers;
    private final it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<int[]> modifierCells;

    public int modifierCount() {
        return modifiers.length;
    }

    public StructureModifierSpec modifier(int i) {
        return modifiers[i];
    }

    public int[] modifiersAt(int x, int y, int z) {
        if (modifierCells == null || !StructureOffset.contains(x, y, z)) {
            return null;
        }
        return modifierCells.get(StructureOffset.pack(x, y, z));
    }

    private final CompiledDynamicPattern[] dynamicPatterns;
    private final int width, depth;
    private final StructureSection[] sections, occupied;
    private final int[] covered;
    final BlockPos[] stated, colorable;
    private final BlockPos[] nbtCells;

    public int colorableCount() {
        return colorable.length;
    }

    public BlockPos colorable(int i) {
        return colorable[i];
    }

    public int nbtCellCount() {
        return nbtCells.length;
    }

    public BlockPos nbtCell(int i) {
        return nbtCells[i];
    }

    private final boolean statedSlices, colorableSlices;

    public boolean hasColorableCells() {
        return colorable.length != 0 || colorableSlices;
    }

    public boolean hasStatedComponents() {
        return stated.length != 0 || statedSlices;
    }

    public void updateStatedComponents(StructureAccess world, BlockPos origin, int[] repeats, boolean working) {
        updateStatedComponents(world, origin, repeats, null, working);
    }

    public void updateStatedComponents(
            StructureAccess world, BlockPos origin, int[] repeats, int[] directions, boolean working) {
        if (world instanceof WorldStructureAccess access && access.world().isRemote) return;
        updateStatedComponents(StructureVisualUpdates.forAccess(world), world, origin, repeats, directions, working);
    }

    public void updateStatedComponents(
            StructureVisualUpdates updates,
            StructureAccess world,
            BlockPos origin,
            int[] repeats,
            int[] directions,
            boolean working) {
        updateStatedComponents(updates, world, origin, repeats, directions, working, false);
    }

    public void updateStatedComponents(
            StructureVisualUpdates updates,
            StructureAccess world,
            BlockPos origin,
            int[] repeats,
            int[] directions,
            boolean working,
            boolean transition) {
        updates.submit(
                this,
                world,
                origin,
                repeats,
                directions,
                true,
                !working,
                transition,
                (access, x, y, z) -> updateComponent(access, x, y, z, working));
    }

    private static void updateComponent(StructureAccess world, int x, int y, int z, boolean working) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return;
        }
        IBlockState state = world.getBlockState(x, y, z);
        if (state == null || !(state.getBlock() instanceof BlockMatcher.StatedComponent component)) {
            return;
        }
        IBlockState next = component.withWorkingState(state, working);
        if (next != state) {
            world.setComponentState(x, y, z, next);
        }
    }

    public static CompiledStructure compile(StructureBlueprint blueprint, EnumFacing facing) {
        HorizontalRotation rotation = HorizontalRotation.of(facing);
        return new CompiledStructureSet.Plan(blueprint, rotation).compile(rotation);
    }

    CompiledStructure(StructureBlueprint source, HorizontalRotation rotation, BlockMatcher[] palette, int[][] remap) {
        facing = rotation.facing;
        this.palette = palette;
        boolean nbt = false;
        modifiers = new StructureModifierSpec[source.modifiers.size()];
        modifierCells = modifiers.length == 0 ? null : new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();
        for (int i = 0; i < modifiers.length; i++) {
            modifiers[i] = source.modifiers.get(i).rotate(rotation);
            for (BlockPos p : modifiers[i].cells.keySet()) {
                nbt |= modifiers[i].cells.get(p).requiresTileNbt();
                int key = StructureOffset.pack(p.getX(), p.getY(), p.getZ());
                int[] old = modifierCells.get(key);
                int[] ids = old == null ? new int[1] : java.util.Arrays.copyOf(old, old.length + 1);
                ids[ids.length - 1] = i;
                modifierCells.put(key, ids);
            }
        }
        StructureBlueprint.Cells core = source.core;
        totalBlockCount = core.size();
        functionalSlots = new FunctionalSlotTable(core.slots, rotation, remap[0]);
        Bounds bounds = new Bounds();
        boolean[] stateOnly = new boolean[palette.length];
        boolean[] component = new boolean[palette.length];
        boolean[] needsNbt = new boolean[palette.length];
        boolean onlyStates = source.patterns.isEmpty();
        for (int i = 0; i < palette.length; i++) {
            needsNbt[i] = palette[i].requiresTileNbt();
            nbt |= needsNbt[i];
            component[i] = palette[i].acceptsStatedComponent();
            stateOnly[i] = !palette[i].hasPredicate() && !needsNbt[i] && !component[i];
            onlyStates &= stateOnly[i];
        }
        requiresTileNbt = nbt;
        staticStateOnly = onlyStates;
        boolean[] canColor = new boolean[palette.length];
        for (int i = 0; i < palette.length; i++) {
            canColor[i] = palette[i].acceptsColorable();
        }
        List<BlockPos> offsets = new ArrayList<>(), colors = new ArrayList<>(), nbtOffsets = new ArrayList<>();
        for (int i = 0; i < core.size(); i++) {
            int x = core.x(i), z = core.z(i);
            int rx = rotation.x(x, z), ry = core.y(i), rz = rotation.z(x, z);
            bounds.include(rx, ry, rz);
            int id = remap[0][core.paletteIndex(i)];
            if (canColor[id]) {
                colors.add(new BlockPos(rx, ry, rz));
            }
            if (component[id]) {
                offsets.add(new BlockPos(rx, ry, rz));
            }
            if (needsNbt[id]) {
                nbtOffsets.add(new BlockPos(rx, ry, rz));
            }
        }
        dynamicPatterns = new CompiledDynamicPattern[source.patterns.size()];
        stated = offsets.toArray(new BlockPos[0]);
        colorable = colors.toArray(new BlockPos[0]);
        nbtCells = nbtOffsets.toArray(new BlockPos[0]);
        boolean dynamicComponents = false, dynamicColors = false;
        int count = totalBlockCount;
        for (int i = 0; i < dynamicPatterns.length; i++) {
            CompiledDynamicPattern pattern = CompiledDynamicPattern.compile(
                    source.patterns.get(i), rotation, remap[2 * i + 1], remap[2 * i + 2], palette);
            dynamicPatterns[i] = pattern;
            count += pattern.maxRepeats * pattern.slice.size() + (pattern.end == null ? 0 : pattern.end.size());
            dynamicColors |=
                    pattern.slice.colorableCount() != 0 || pattern.end != null && pattern.end.colorableCount() != 0;
            dynamicComponents |=
                    pattern.slice.stated.length != 0 || pattern.end != null && pattern.end.stated.length != 0;
            pattern.visitPossible((d, r, x, y, z, cells) -> {
                for (int j = 0; j < cells.size(); j++) {
                    bounds.include(x + cells.x(j), y + cells.y(j), z + cells.z(j));
                }
            });
        }
        statedSlices = dynamicComponents;
        colorableSlices = dynamicColors;
        maxBlockCount = count;
        minX = bounds.minX;
        minY = bounds.minY;
        minZ = bounds.minZ;
        maxX = bounds.maxX;
        maxY = bounds.maxY;
        maxZ = bounds.maxZ;
        width = (maxX >> 4) - (minX >> 4) + 1;
        depth = (maxZ >> 4) - (minZ >> 4) + 1;
        int height = (maxY >> 4) - (minY >> 4) + 1;
        sections = new StructureSection[width * height * depth];
        StructureSection.Builder[] builders = new StructureSection.Builder[sections.length];
        int used = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < core.size(); i++) {
                int x = rotation.x(core.x(i), core.z(i)), z = rotation.z(core.x(i), core.z(i)), y = core.y(i);
                int index = sectionIndex(x, y, z);
                int local = StructureSection.localIndex(x, y, z), id = remap[0][core.paletteIndex(i)];
                if (pass == 0) {
                    if (builders[index] == null) {
                        builders[index] = new StructureSection.Builder(x, y, z);
                        used++;
                    }
                    builders[index].mark(local, id, stateOnly[id]);
                } else {
                    builders[index].put(local, id);
                }
            }
            if (pass == 0) {
                for (StructureSection.Builder builder : builders) {
                    if (builder != null) {
                        builder.allocate();
                    }
                }
            }
        }
        occupied = new StructureSection[used];
        BitSet coverage = new BitSet(sections.length);
        int cursor = 0;
        for (int i = 0; i < builders.length; i++) {
            if (builders[i] == null) {
                continue;
            }
            occupied[cursor++] = sections[i] = builders[i].finish();
            coverage.set(i);
        }
        for (CompiledDynamicPattern pattern : dynamicPatterns) {
            pattern.visitPossible((d, r, x, y, z, cells) -> {
                for (int i = 0; i < cells.size(); i++) {
                    coverage.set(sectionIndex(x + cells.x(i), y + cells.y(i), z + cells.z(i)));
                }
            });
        }
        covered = new int[coverage.cardinality()];
        cursor = 0;
        for (int i = coverage.nextSetBit(0); i >= 0; i = coverage.nextSetBit(i + 1)) {
            covered[cursor++] = i;
        }
    }

    private int sectionIndex(int x, int y, int z) {
        int sx = (x >> 4) - (minX >> 4), sy = (y >> 4) - (minY >> 4), sz = (z >> 4) - (minZ >> 4);
        return (sy * depth + sz) * width + sx;
    }

    public int sectionCount() {
        return occupied.length;
    }

    public StructureSection section(int i) {
        return occupied[i];
    }

    public int paletteSize() {
        return palette.length;
    }

    public BlockMatcher matcher(int index) {
        return palette[index];
    }

    public int dynamicPatternCount() {
        return dynamicPatterns.length;
    }

    public CompiledDynamicPattern dynamicPattern(int i) {
        return dynamicPatterns[i];
    }

    @Nullable
    public StructureSection sectionAt(int x, int y, int z) {
        if (x < minX || x > maxX || y < minY || y > maxY || z < minZ || z > maxZ) {
            return null;
        }
        return sections[sectionIndex(x, y, z)];
    }

    public int paletteIndexAt(int x, int y, int z) {
        StructureSection section = sectionAt(x, y, z);
        return section == null ? -1 : section.paletteIndex(StructureSection.localIndex(x, y, z));
    }

    @Nullable
    public BlockMatcher matcherAt(int x, int y, int z) {
        int id = paletteIndexAt(x, y, z);
        return id < 0 ? null : palette[id];
    }

    public int relativeSectionCount() {
        return covered.length;
    }

    public int sectionX(int i) {
        return (minX >> 4) + covered[i] % width;
    }

    public int sectionY(int i) {
        return (minY >> 4) + covered[i] / (width * depth);
    }

    public int sectionZ(int i) {
        return (minZ >> 4) + covered[i] / width % depth;
    }

    public void checkFixedCell(
            StructureAccess world,
            int originX,
            int originY,
            int originZ,
            int x,
            int y,
            int z,
            StructureDiagnostic.Builder faults) {
        BlockMatcher matcher = matcherAt(x, y, z);
        if (matcher != null) {
            checkCell(world, originX + x, originY + y, originZ + z, matcher, faults);
        }
    }

    static void checkCell(
            StructureAccess world, int x, int y, int z, BlockMatcher matcher, StructureDiagnostic.Builder faults) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            faults.add(x, y, z, FaultKind.CHUNK_UNLOADED, matcher);
            return;
        }
        IBlockState state = world.getBlockState(x, y, z);
        MatchFailure failure =
                matcher.match(world, x, y, z, state, matcher.requiresTileNbt() ? world.getTileNbt(x, y, z) : null);
        if (failure != null) {
            FaultKind kind;
            switch (failure) {
                case MISSING:
                    kind = FaultKind.MISSING;
                    break;
                case WRONG_BLOCK:
                    kind = FaultKind.WRONG_BLOCK;
                    break;
                case WRONG_STATE:
                    kind = FaultKind.WRONG_STATE;
                    break;
                case WRONG_NBT:
                    kind = FaultKind.WRONG_NBT;
                    break;
                default:
                    throw new AssertionError(failure);
            }
            faults.add(x, y, z, kind, matcher);
        }
    }

    private static final class Bounds {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;

        void include(int x, int y, int z) {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
    }
}
