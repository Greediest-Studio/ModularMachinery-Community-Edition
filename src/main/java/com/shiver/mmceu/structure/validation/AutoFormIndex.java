package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.structure.compiled.CompiledDynamicPattern;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureSection;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.block.material.Material;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

public final class AutoFormIndex {
    private final EnumMap<EnumFacing, List<Candidate>> normal = new EnumMap<>(EnumFacing.class);
    private final EnumMap<EnumFacing, List<Candidate>> factories = new EnumMap<>(EnumFacing.class);

    public AutoFormIndex(Collection<MachineDefinition> definitions) {
        for (EnumFacing facing : EnumFacing.Plane.HORIZONTAL) {
            List<Candidate> ordinary = new ArrayList<>(), factory = new ArrayList<>();
            for (MachineDefinition definition : definitions) {
                MachineMeta meta = definition.meta;
                if (meta.requiresBlueprint) {
                    continue;
                }
                Candidate candidate = new Candidate(definition, facing);
                if (meta.acceptsGeneric(false)) {
                    ordinary.add(candidate);
                }
                if (meta.acceptsGeneric(true)) {
                    factory.add(candidate);
                }
            }
            normal.put(facing, Collections.unmodifiableList(ordinary));
            factories.put(facing, Collections.unmodifiableList(factory));
        }
    }

    public List<Candidate> candidates(EnumFacing facing, boolean factory) {
        return (factory ? factories : normal).get(facing);
    }

    public static final class Candidate {
        public final MachineDefinition machine;
        public final CompiledStructure structure;
        public final BlockPos offset;
        public final BlockMatcher matcher;

        Candidate(MachineDefinition machine, EnumFacing facing) {
            this.machine = machine;
            structure = machine.compiled.get(facing);
            Anchor nearest = new Anchor();
            for (int s = 0; s < structure.sectionCount(); s++) {
                StructureSection section = structure.section(s);
                int rank = 0;
                for (int j = section.nextIndex(0); j >= 0; j = section.nextIndex(j + 1)) {
                    nearest.consider(
                            section.offsetX + (j & 15),
                            section.offsetY + (j >>> 8),
                            section.offsetZ + ((j >>> 4) & 15),
                            structure.matcher(section.paletteAtRank(rank++)));
                }
            }
            for (int p = 0; p < structure.dynamicPatternCount(); p++) {
                CompiledDynamicPattern pattern = structure.dynamicPattern(p);
                int shared = pattern.directionCount() == 1 ? pattern.minRepeats : Math.min(1, pattern.minRepeats);
                for (int r = 0; r < shared; r++) {
                    CompiledDynamicPattern.RepeatableSlice slice = pattern.slice;
                    for (int i = 0; i < slice.size(); i++) {
                        nearest.consider(
                                pattern.offsetX(r) + slice.x(i),
                                pattern.offsetY(r) + slice.y(i),
                                pattern.offsetZ(r) + slice.z(i),
                                structure.matcher(slice.paletteIndex(i)));
                    }
                }
            }
            offset = nearest.offset;
            matcher = nearest.matcher;
        }

        boolean matches(StructureAccess world, BlockPos origin) {
            if (matcher == null) {
                return true;
            }
            int x = origin.getX() + offset.getX(), y = origin.getY() + offset.getY(), z = origin.getZ() + offset.getZ();
            return world.isChunkLoaded(x >> 4, z >> 4)
                    && matcher.match(
                                    world,
                                    x,
                                    y,
                                    z,
                                    world.getBlockState(x, y, z),
                                    matcher.requiresTileNbt() ? world.getTileNbt(x, y, z) : null)
                            == null;
        }
    }

    private static final class Anchor {
        int distance = Integer.MAX_VALUE;
        BlockMatcher matcher;
        BlockPos offset;

        void consider(int x, int y, int z, BlockMatcher block) {
            int d = x * x + y * y + z * z;
            if (d == 0 || d >= distance || block.representativeState().getMaterial() == Material.AIR) {
                return;
            }
            distance = d;
            offset = new BlockPos(x, y, z);
            matcher = block;
        }
    }
}
