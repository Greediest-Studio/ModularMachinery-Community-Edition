package com.shiver.mmceu.assembly;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.assembly.StructureMaterialAggregator.Ingredient;
import com.shiver.mmceu.structure.compiled.CompiledDynamicPattern;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureSection;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import it.unimi.dsi.fastutil.longs.LongArrays;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;

public final class AssemblyPlan {
    private static final int BIAS = StructureBlueprint.MAX_EDGE;
    private final long[] cells;
    private final Target[] palette;

    public AssemblyPlan(CompiledStructure structure, int... repeats) {
        this(structure, repeats, null);
    }

    public AssemblyPlan(CompiledStructure structure, int[] repeats, int[] directions) {
        cells = new long[StructureMaterialAggregator.targetSize(structure, repeats)];
        palette = new Target[structure.paletteSize()];
        int cursor = 0;
        for (int s = 0; s < structure.sectionCount(); s++) {
            StructureSection section = structure.section(s);
            for (int i = section.nextIndex(0); i >= 0; i = section.nextIndex(i + 1)) {
                cells[cursor++] = pack(
                        section.offsetX + (i & 15),
                        section.offsetY + (i >>> 8),
                        section.offsetZ + ((i >>> 4) & 15),
                        section.paletteIndex(i));
            }
        }
        for (int p = 0; p < repeats.length; p++) {
            CompiledDynamicPattern pattern =
                    structure.dynamicPattern(p).direction(directions == null ? 0 : directions[p]);
            for (int r = 0; r < pattern.segmentCount(repeats[p]); r++) {
                CompiledDynamicPattern.RepeatableSlice slice = pattern.segment(r, repeats[p]);
                int x = pattern.offsetX(r), y = pattern.offsetY(r), z = pattern.offsetZ(r);
                for (int i = 0; i < slice.size(); i++) {
                    cells[cursor++] = pack(x + slice.x(i), y + slice.y(i), z + slice.z(i), slice.paletteIndex(i));
                }
            }
        }
        LongArrays.radixSort(cells);
        for (long cell : cells) {
            int id = (int) cell;
            if (palette[id] == null) {
                palette[id] = new Target(structure.matcher(id));
            }
        }
    }

    private static long pack(int x, int y, int z, int id) {
        return ((long) (y + BIAS) << 50) | ((long) (z + BIAS) << 41) | ((long) (x + BIAS) << 32) | id;
    }

    public int size() {
        return cells.length;
    }

    int x(int i) {
        return (int) (cells[i] >>> 32 & 511) - BIAS;
    }

    int y(int i) {
        return (int) (cells[i] >>> 50) - BIAS;
    }

    int z(int i) {
        return (int) (cells[i] >>> 41 & 511) - BIAS;
    }

    Target target(int i) {
        return palette[(int) cells[i]];
    }

    static final class Target {
        final BlockMatcher matcher;
        final IBlockState state;
        final NBTTagCompound nbt;
        final Ingredient material;

        Target(BlockMatcher matcher) {
            this.matcher = matcher;
            state = matcher.representativeState();
            nbt = matcher.placementNbt();
            material = StructureMaterialAggregator.resolve(state, nbt);
        }
    }
}
