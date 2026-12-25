package com.shiver.mmceu.compat.crafttweaker.controller;

import com.shiver.mmceu.machine.component.StructureHandle;
import com.shiver.mmceu.structure.compiled.CompiledDynamicPattern;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureSection;
import crafttweaker.api.minecraft.CraftTweakerMC;
import crafttweaker.api.world.IBlockPos;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

final class PatternView implements IDynamicPatternInfo {
    private final StructureHandle structure;
    private final int index;

    PatternView(StructureHandle structure, int index) {
        this.structure = structure;
        this.index = index;
    }

    @Override
    public CompiledDynamicPattern getPattern() {
        return structure.activePattern(index);
    }

    @Override
    public EnumFacing getMatchFacing() {
        return getPattern().facing;
    }

    @Override
    public String getFacing() {
        return getMatchFacing().getName();
    }

    @Override
    public String getPatternName() {
        return getPattern().name;
    }

    @Override
    public int getSize() {
        return structure.activeDynamicRepeats()[index];
    }

    @Override
    public int getMinSize() {
        return getPattern().minRepeats;
    }

    @Override
    public int getMaxSize() {
        return getPattern().maxRepeats;
    }

    static IBlockPos[] find(StructureHandle handle, Predicate<IBlockState> filter) {
        List<IBlockPos> matches = new ArrayList<>();
        CompiledStructure structure = handle.compiledStructure();
        for (int i = 0; i < structure.sectionCount(); i++) {
            StructureSection section = structure.section(i);
            for (int j = section.nextIndex(0); j >= 0; j = section.nextIndex(j + 1)) {
                check(
                        handle,
                        filter,
                        matches,
                        section.offsetX + (j & 15),
                        section.offsetY + (j >> 8),
                        section.offsetZ + (j >> 4 & 15));
            }
        }
        for (int i = 0; i < structure.dynamicPatternCount(); i++) {
            CompiledDynamicPattern pattern = handle.activePattern(i);
            int repeats = handle.activeDynamicRepeats()[i];
            for (int r = 0; r < pattern.segmentCount(repeats); r++) {
                CompiledDynamicPattern.RepeatableSlice slice = pattern.segment(r, repeats);
                for (int j = 0; j < slice.size(); j++) {
                    check(
                            handle,
                            filter,
                            matches,
                            pattern.offsetX(r) + slice.x(j),
                            pattern.offsetY(r) + slice.y(j),
                            pattern.offsetZ(r) + slice.z(j));
                }
            }
        }
        return matches.toArray(new IBlockPos[0]);
    }

    private static void check(
            StructureHandle h, Predicate<IBlockState> filter, List<IBlockPos> matches, int x, int y, int z) {
        BlockPos pos = new BlockPos(x + h.originX(), y + h.originY(), z + h.originZ());
        IBlockState state = h.loadedState(pos);
        if (state != null && filter.test(state)) {
            matches.add(CraftTweakerMC.getIBlockPos(pos));
        }
    }
}
