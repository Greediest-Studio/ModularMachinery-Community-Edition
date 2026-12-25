package com.shiver.mmceu.structure;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureControllerHost;
import com.shiver.mmceu.api.structure.StructureDiagnostic;

/** Single-use cursor. Only complete optional slices are included in the final repeat count. */
public final class SlicedScanSession {
    private final CompiledStructure structure;
    private final int ox, oy, oz;
    private final boolean diagnostic;
    private final StructureDiagnostic.Builder faults = new StructureDiagnostic.Builder();
    private final int[] repeats;
    private int section, cursor, rank, pattern, repeat, cell;
    private boolean optional, failed, complete;

    SlicedScanSession(StructureControllerHost<CompiledStructure> host, boolean diagnostic) {
        structure = host.compiledStructure();
        ox = host.originX();
        oy = host.originY();
        oz = host.originZ();
        this.diagnostic = diagnostic;
        repeats = new int[structure.dynamicPatternCount()];
    }

    boolean complete() { return complete; }
    boolean failed() { return failed; }
    int[] repeats() { return repeats; }
    StructureDiagnostic diagnostic() { return faults.build(); }

    // The validator checks all columns before starting each frame. Reads stay on the world thread.
    int advance(StructureAccess world, int budget) {
        int used = 0;
        while (section < structure.sectionCount()) {
            StructureSection s = structure.section(section);
            int local = s.nextIndex(cursor);
            while (local >= 0) {
                if (used == budget) return used;
                int x = ox + s.offsetX + (local & 15);
                int y = oy + s.offsetY + (local >>> 8);
                int z = oz + s.offsetZ + ((local >>> 4) & 15);
                used++;
                if (!accept(world, x, y, z, structure.matcher(s.paletteAtRank(rank++)))) return used;
                cursor = local + 1;
                local = s.nextIndex(cursor);
            }
            section++;
            rank = 0;
            cursor = 0;
        }
        // Finish every mandatory slice before probing any optional extensions.
        while (pattern < repeats.length || !optional) {
            if (pattern == repeats.length) {
                if (failed || repeats.length == 0) break;
                optional = true;
                pattern = 0;
                repeat = repeats[0];
            }
            CompiledDynamicPattern part = structure.dynamicPattern(pattern);
            if (repeat >= (optional ? part.maxRepeats : part.minRepeats)) {
                nextPattern();
                continue;
            }
            int x = ox + part.offsetX(repeat), y = oy + part.offsetY(repeat), z = oz + part.offsetZ(repeat);
            CompiledDynamicPattern.RepeatableSlice slice = part.slice;
            while (cell < slice.size()) {
                if (used == budget) return used;
                used++;
                if (!accept(world, x + slice.x(cell), y + slice.y(cell), z + slice.z(cell),
                        structure.matcher(slice.paletteIndex(cell)))) {
                    if (complete) return used;
                    break;
                }
                cell++;
            }
            if (cell < slice.size()) {
                nextPattern();
            } else {
                repeats[pattern] = ++repeat;
                cell = 0;
            }
        }
        complete = true;
        return used;
    }

    private void nextPattern() {
        pattern++;
        repeat = pattern < repeats.length ? repeats[pattern] : 0;
        cell = 0;
    }

    private boolean accept(StructureAccess world, int x, int y, int z, BlockMatcher matcher) {
        MatchFailure failure = matcher.match(world, x, y, z, world.getBlockState(x, y, z),
                matcher.requiresTileNbt() ? world.getTileNbt(x, y, z) : null);
        if (failure == null) return true;
        if (optional) return false;
        failed = true;
        faults.add(x, y, z, StructureDiagnostic.FaultKind.valueOf(failure.name()), matcher);
        complete = !diagnostic;
        return diagnostic;
    }
}
