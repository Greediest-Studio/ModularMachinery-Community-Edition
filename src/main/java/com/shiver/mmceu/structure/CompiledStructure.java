package com.shiver.mmceu.structure;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.api.structure.StructureDiagnostic.FaultKind;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;
import java.util.BitSet;

/** Fixed cells use the sparse table. Bounds and section coverage include every possible repeat. */
public final class CompiledStructure {
    public final EnumFacing facing;
    public final int minX, minY, minZ, maxX, maxY, maxZ;
    public final int totalBlockCount, maxBlockCount;
    public final FunctionalSlotTable functionalSlots;
    private final BlockMatcher[] palette;
    private final CompiledDynamicPattern[] dynamicPatterns;
    private final int width, depth;
    private final StructureSection[] sections, occupied;
    private final int[] covered;
    private final BlockPos[] stated;
    private final int[][] statedSlices;

    public boolean hasStatedComponents() { return stated.length != 0 || statedSlices.length != 0; }

    /** Fixed offsets and slice indices are shared by all controllers of this orientation. */
    public void updateStatedComponents(StructureAccess world, BlockPos origin, int[] repeats, boolean working) {
        for (BlockPos offset : stated)
            updateComponent(world, origin.getX() + offset.getX(), origin.getY() + offset.getY(),
                    origin.getZ() + offset.getZ(), working);
        for (int i = 0; i < statedSlices.length; i++) {
            if (statedSlices[i] == null) continue;
            CompiledDynamicPattern pattern = dynamicPatterns[i];
            for (int r = 0; r < repeats[i]; r++) {
                int x = origin.getX() + pattern.offsetX(r);
                int y = origin.getY() + pattern.offsetY(r);
                int z = origin.getZ() + pattern.offsetZ(r);
                for (int cell : statedSlices[i]) {
                    updateComponent(world, x + pattern.slice.x(cell), y + pattern.slice.y(cell),
                            z + pattern.slice.z(cell), working);
                }
            }
        }
    }

    private static void updateComponent(StructureAccess world, int x, int y, int z, boolean working) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
        IBlockState state = world.getBlockState(x, y, z);
        if (state == null || !(state.getBlock() instanceof BlockMatcher.StatedComponent component)) return;
        IBlockState next = component.withWorkingState(state, working);
        if (next != state) world.setComponentState(x, y, z, next);
    }

    public static CompiledStructure compile(StructureBlueprint blueprint, EnumFacing facing) {
        HorizontalRotation rotation = HorizontalRotation.of(facing);
        return new CompiledStructureSet.Plan(blueprint, rotation).compile(rotation);
    }

    CompiledStructure(StructureBlueprint source, HorizontalRotation rotation, BlockMatcher[] palette, int[][] remap) {
        facing = rotation.facing;
        this.palette = palette;
        StructureBlueprint.Cells core = source.core;
        totalBlockCount = core.size();
        functionalSlots = new FunctionalSlotTable(core.slots, rotation, remap[0]);
        Bounds bounds = new Bounds();
        boolean[] component = new boolean[palette.length];
        for (int i = 0; i < palette.length; i++) component[i] = palette[i].acceptsStatedComponent();
        List<BlockPos> offsets = new ArrayList<>();
        for (int i = 0; i < core.size(); i++) {
            int x = core.x(i), z = core.z(i);
            bounds.include(rotation.x(x, z), core.y(i), rotation.z(x, z));
            if (component[remap[0][core.paletteIndex(i)]])
                offsets.add(new BlockPos(rotation.x(x, z), core.y(i), rotation.z(x, z)));
        }
        dynamicPatterns = new CompiledDynamicPattern[source.patterns.size()];
        stated = offsets.toArray(new BlockPos[0]);
        int[][] sliceIndices = null;
        int count = totalBlockCount;
        for (int i = 0; i < dynamicPatterns.length; i++) {
            CompiledDynamicPattern pattern = new CompiledDynamicPattern(source.patterns.get(i), rotation, remap[i + 1], palette);
            dynamicPatterns[i] = pattern;
            count += pattern.maxRepeats * pattern.slice.size();
            IntArrayList cells = null;
            for (int j = 0; j < pattern.slice.size(); j++) {
                if (component[pattern.slice.paletteIndex(j)]) {
                    if (cells == null) cells = new IntArrayList();
                    cells.add(j);
                }
                int x = pattern.startX + pattern.slice.x(j), y = pattern.startY + pattern.slice.y(j);
                int z = pattern.startZ + pattern.slice.z(j), last = pattern.maxRepeats - 1;
                bounds.include(x, y, z);
                bounds.include(x + last * pattern.dx, y + last * pattern.dy, z + last * pattern.dz);
            }
            if (cells != null) {
                if (sliceIndices == null) sliceIndices = new int[dynamicPatterns.length][];
                sliceIndices[i] = cells.toIntArray();
            }
        }
        statedSlices = sliceIndices == null ? new int[0][] : sliceIndices;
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
                    builders[index].mark(local, id);
                } else {
                    builders[index].put(local, id);
                }
            }
            if (pass == 0) {
                for (StructureSection.Builder builder : builders) if (builder != null) builder.allocate();
            }
        }
        occupied = new StructureSection[used];
        BitSet coverage = new BitSet(sections.length);
        int cursor = 0;
        for (int i = 0; i < builders.length; i++) {
            if (builders[i] == null) continue;
            occupied[cursor++] = sections[i] = builders[i].finish();
            coverage.set(i);
        }
        for (CompiledDynamicPattern pattern : dynamicPatterns) {
            for (int r = 0; r < pattern.maxRepeats; r++) {
                int x = pattern.offsetX(r), y = pattern.offsetY(r), z = pattern.offsetZ(r);
                for (int i = 0; i < pattern.slice.size(); i++) {
                    coverage.set(sectionIndex(x + pattern.slice.x(i), y + pattern.slice.y(i), z + pattern.slice.z(i)));
                }
            }
        }
        covered = new int[coverage.cardinality()];
        cursor = 0;
        for (int i = coverage.nextSetBit(0); i >= 0; i = coverage.nextSetBit(i + 1)) covered[cursor++] = i;
    }

    private int sectionIndex(int x, int y, int z) {
        int sx = (x >> 4) - (minX >> 4), sy = (y >> 4) - (minY >> 4), sz = (z >> 4) - (minZ >> 4);
        return (sy * depth + sz) * width + sx;
    }

    public int sectionCount() { return occupied.length; }
    public StructureSection section(int i) { return occupied[i]; }
    public int paletteSize() { return palette.length; }
    public BlockMatcher matcher(int index) { return palette[index]; }
    public int dynamicPatternCount() { return dynamicPatterns.length; }
    public CompiledDynamicPattern dynamicPattern(int i) { return dynamicPatterns[i]; }

    @Nullable public StructureSection sectionAt(int x, int y, int z) {
        if (x < minX || x > maxX || y < minY || y > maxY || z < minZ || z > maxZ) return null;
        return sections[sectionIndex(x, y, z)];
    }

    /** Fixed core only. Dynamic lookup also needs the actual repeat count. */
    public int paletteIndexAt(int x, int y, int z) {
        StructureSection section = sectionAt(x, y, z);
        return section == null ? -1 : section.paletteIndex(StructureSection.localIndex(x, y, z));
    }

    @Nullable public BlockMatcher matcherAt(int x, int y, int z) {
        int id = paletteIndexAt(x, y, z);
        return id < 0 ? null : palette[id];
    }

    public int relativeSectionCount() { return covered.length; }
    public int sectionX(int i) { return (minX >> 4) + covered[i] % width; }
    public int sectionY(int i) { return (minY >> 4) + covered[i] / (width * depth); }
    public int sectionZ(int i) { return (minZ >> 4) + covered[i] / width % depth; }

    /** Caller controls scan order and time budget. Never touch the world for absent cells. */
    public void checkFixedCell(StructureAccess world, int originX, int originY, int originZ, int x, int y, int z,
                               StructureDiagnostic.Builder faults) {
        BlockMatcher matcher = matcherAt(x, y, z);
        if (matcher != null) checkCell(world, originX + x, originY + y, originZ + z, matcher, faults);
    }

    static void checkCell(StructureAccess world, int x, int y, int z, BlockMatcher matcher,
                          StructureDiagnostic.Builder faults) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            faults.add(x, y, z, FaultKind.CHUNK_UNLOADED, matcher);
            return;
        }
        IBlockState state = world.getBlockState(x, y, z);
        MatchFailure failure = matcher.match(world, x, y, z, state, matcher.requiresTileNbt() ? world.getTileNbt(x, y, z) : null);
        if (failure != null) {
            FaultKind kind;
            switch (failure) {
                case MISSING: kind = FaultKind.MISSING; break;
                case WRONG_BLOCK: kind = FaultKind.WRONG_BLOCK; break;
                case WRONG_STATE: kind = FaultKind.WRONG_STATE; break;
                case WRONG_NBT: kind = FaultKind.WRONG_NBT; break;
                default: throw new AssertionError(failure);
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
