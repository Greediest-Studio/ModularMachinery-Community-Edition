package com.shiver.mmceu.client.preview.data;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.structure.*;
import net.minecraft.util.math.BlockPos;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** A view of one orientation and the selected repeat counts. No per-cell map. */
public final class PreviewPattern {
    public interface Visitor { void visit(int x, int y, int z, int palette); }
    public final CompiledStructure structure;
    public final int size;
    private final int[] repeats, directions;
    public PreviewPattern(CompiledStructure structure, int requested) {
        this.structure = structure;
        repeats = new int[structure.dynamicPatternCount()];
        directions = new int[repeats.length];
        int max = 0;
        for (int i = 0; i < repeats.length; i++) {
            CompiledDynamicPattern p = structure.dynamicPattern(i);
            repeats[i] = Math.min(p.maxRepeats, Math.max(requested, p.minRepeats));
            max = Math.max(max, repeats[i]);
        }
        size = max;
    }
    public PreviewPattern(CompiledStructure structure, int[] active) {
        this.structure = structure;
        repeats = active.clone();
        directions = new int[active.length];
        size = java.util.Arrays.stream(repeats).max().orElse(0);
    }
    public PreviewPattern(CompiledStructure structure, int[] active, int[] selectedDirections) {
        this(structure, active);
        System.arraycopy(selectedDirections, 0, directions, 0, directions.length);
    }
    public BlockMatcher at(int x, int y, int z) {
        int index = structure.paletteIndexAt(x, y, z);
        for (int i = 0; index < 0 && i < repeats.length; i++)
            index = structure.dynamicPattern(i).direction(directions[i]).paletteIndexAt(x, y, z, repeats[i]);
        return index < 0 ? null : structure.matcher(index);
    }
    public boolean visit(Visitor sink, BooleanSupplier cancelled) {
        for (int s = 0; s < structure.sectionCount(); s++) {
            if (cancelled.getAsBoolean()) return false;
            StructureSection section = structure.section(s);
            for (int i = section.nextIndex(0); i >= 0; i = section.nextIndex(i + 1))
                sink.visit(section.offsetX + (i & 15), section.offsetY + (i >>> 8),
                        section.offsetZ + (i >>> 4 & 15), section.paletteIndex(i));
        }
        for (int i = 0; i < repeats.length; i++) {
            CompiledDynamicPattern p = structure.dynamicPattern(i).direction(directions[i]);
            for (int r = 0; r < p.segmentCount(repeats[i]); r++) {
                CompiledDynamicPattern.RepeatableSlice slice = p.segment(r, repeats[i]);
                if (cancelled.getAsBoolean()) return false;
                for (int j = 0; j < slice.size(); j++)
                    sink.visit(p.offsetX(r) + slice.x(j), p.offsetY(r) + slice.y(j),
                            p.offsetZ(r) + slice.z(j), slice.paletteIndex(j));
            }
        }
        return true;
    }
    /** Include optional positions in the upgrade overlay only. They are never required materials. */
    List<PreviewUpgrade> upgrades() {
        List<PreviewUpgrade> result = new ArrayList<>();
        Map<BlockPos, Set<BlockMatcher>> seen = new HashMap<>();
        for (int i = 0; i < structure.modifierCount(); i++) {
            StructureModifierSpec spec = structure.modifier(i);
            if (!spec.activeAt(repeats, directions)) continue;
            spec.cells.forEach((pos, matcher) -> {
                if (seen.computeIfAbsent(pos, ignored -> new HashSet<>()).add(matcher))
                    result.add(new PreviewUpgrade(pos, matcher, spec.name, spec.cells.keySet()));
            });
        }
        addLegacy(result, seen, structure.functionalSlots, 0, 0, 0);
        for (int i = 0; i < repeats.length; i++) {
            CompiledDynamicPattern p = structure.dynamicPattern(i).direction(directions[i]);
            for (int r = 0; r < p.segmentCount(repeats[i]); r++)
                addLegacy(result, seen, p.segment(r, repeats[i]).functionalSlots, p.offsetX(r), p.offsetY(r), p.offsetZ(r));
        }
        return result;
    }

    private void addLegacy(List<PreviewUpgrade> result, Map<BlockPos, Set<BlockMatcher>> seen,
                           FunctionalSlotTable slots, int x, int y, int z) {
        for (int i = 0; i < slots.size(); i++) {
            FunctionalSlot slot = slots.get(i);
            if (slot.kind != FunctionalSlotKind.MODIFIER) continue;
            BlockPos pos = new BlockPos(x + slot.rx, y + slot.ry, z + slot.rz);
            if (!seen.containsKey(pos)) result.add(new PreviewUpgrade(pos, structure.matcher(slot.matcherPaletteIndex)));
        }
    }

    public BlockPos[] bounds() {
        int[] b = new int[6];
        visit((x,y,z,id) -> {
            b[0] = Math.min(b[0], x); b[1] = Math.min(b[1], y); b[2] = Math.min(b[2], z);
            b[3] = Math.max(b[3], x); b[4] = Math.max(b[4], y); b[5] = Math.max(b[5], z);
        }, () -> false);
        return new BlockPos[]{new BlockPos(b[0], b[1], b[2]), new BlockPos(b[3], b[4], b[5])};
    }
}
