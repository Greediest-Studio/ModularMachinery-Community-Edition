package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureControllerHost;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.structure.compiled.CompiledDynamicPattern;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureSection;

public final class SlicedScanSession {
    private final CompiledStructure structure;
    private final int ox, oy, oz;
    private final boolean diagnostic, probe;
    private final StructureDiagnostic.Builder faults = new StructureDiagnostic.Builder();
    private final int[] repeats, directions;
    private int direction, best = -1, prefix;
    private boolean checkingEnd, fallback;
    private int faultX, faultY, faultZ;
    private MatchFailure candidateFailure;
    private BlockMatcher candidateMatcher;
    private int section, cursor, rank, pattern, repeat, cell;
    private boolean optional, failed, complete;

    SlicedScanSession(StructureControllerHost<CompiledStructure> host, boolean diagnostic) {
        this(host.compiledStructure(), host.originX(), host.originY(), host.originZ(), diagnostic, false);
    }

    SlicedScanSession(CompiledStructure structure, int x, int y, int z, boolean diagnostic, boolean probe) {
        this.structure = structure;
        ox = x;
        oy = y;
        oz = z;
        this.probe = probe;
        this.diagnostic = diagnostic;
        repeats = new int[structure.dynamicPatternCount()];
        directions = new int[repeats.length];
    }

    boolean complete() {
        return complete;
    }

    boolean failed() {
        return failed;
    }

    int[] directions() {
        return directions;
    }

    int[] repeats() {
        return repeats;
    }

    StructureDiagnostic diagnostic() {
        return faults.build();
    }

    int advance(StructureAccess world, int budget) {
        int used = 0;
        while (section < structure.sectionCount()) {
            StructureSection s = structure.section(section);
            int local = s.nextIndex(cursor);
            while (local >= 0) {
                if (used == budget) {
                    return used;
                }
                int x = ox + s.offsetX + (local & 15);
                int y = oy + s.offsetY + (local >>> 8);
                int z = oz + s.offsetZ + ((local >>> 4) & 15);
                used++;
                if (!accept(world, x, y, z, structure.matcher(s.paletteAtRank(rank++)))) {
                    return used;
                }
                cursor = local + 1;
                local = s.nextIndex(cursor);
            }
            section++;
            rank = 0;
            cursor = 0;
        }
        while (pattern < repeats.length || !optional) {
            if (pattern == repeats.length) {
                if (failed || repeats.length == 0) {
                    break;
                }
                optional = true;
                pattern = 0;
                prefix = repeat = repeats[0];
            }
            CompiledDynamicPattern part = structure.dynamicPattern(pattern).direction(direction);
            int mandatory = part.directionCount() == 1 ? part.minRepeats : Math.min(1, part.minRepeats);
            if (!optional && repeat == mandatory) {
                repeats[pattern] = repeat;
                nextPattern();
                continue;
            }
            if (repeat == part.maxRepeats && !checkingEnd) {
                if (part.end == null) {
                    finishDirection(part, true);
                    continue;
                }
                checkingEnd = true;
            }
            CompiledDynamicPattern.RepeatableSlice slice = checkingEnd ? part.end : part.slice;
            int x = ox + part.offsetX(repeat), y = oy + part.offsetY(repeat), z = oz + part.offsetZ(repeat);
            while (cell < slice.size()) {
                if (used == budget) {
                    return used;
                }
                used++;
                if (!accept(
                        world,
                        x + slice.x(cell),
                        y + slice.y(cell),
                        z + slice.z(cell),
                        structure.matcher(slice.paletteIndex(cell)))) {
                    if (complete) {
                        return used;
                    }
                    break;
                }
                cell++;
            }
            boolean matches = cell == slice.size();
            cell = 0;
            if (checkingEnd) {
                if (!matches && !fallback && repeat > part.minRepeats) {
                    repeat--;
                    fallback = true;
                } else {
                    finishDirection(part, matches);
                }
            } else if (matches) {
                repeat++;
            } else if (repeat >= part.minRepeats && part.end != null) {
                checkingEnd = true;
            } else {
                finishDirection(part, repeat >= part.minRepeats);
            }
            if (complete) {
                return used;
            }
        }
        complete = true;
        return used;
    }

    private void finishDirection(CompiledDynamicPattern part, boolean valid) {
        if (valid && repeat > best) {
            best = repeat;
            directions[pattern] = direction;
        }
        checkingEnd = fallback = false;
        if (best < part.maxRepeats && ++direction < part.directionCount()) {
            repeat = prefix;
            return;
        }
        if (best < 0) {
            failed = true;
            faults.add(
                    faultX,
                    faultY,
                    faultZ,
                    StructureDiagnostic.FaultKind.valueOf(candidateFailure.name()),
                    candidateMatcher);
            complete = !diagnostic;
        } else {
            repeats[pattern] = best;
        }
        nextPattern();
    }

    private void nextPattern() {
        pattern++;
        prefix = repeat = pattern < repeats.length ? repeats[pattern] : 0;
        best = -1;
        direction = 0;
        cell = 0;
    }

    private boolean accept(StructureAccess world, int x, int y, int z, BlockMatcher matcher) {
        if (probe && !world.isChunkLoaded(x >> 4, z >> 4)) {
            complete = failed = true;
            return false;
        }
        MatchFailure failure = matcher.match(
                world,
                x,
                y,
                z,
                world.getBlockState(x, y, z),
                matcher.requiresTileNbt() ? world.getTileNbt(x, y, z) : null);
        if (failure == null) {
            return true;
        }
        if (optional) {
            if (!fallback) {
                faultX = x;
                faultY = y;
                faultZ = z;
                candidateFailure = failure;
                candidateMatcher = matcher;
            }
            return false;
        }
        failed = true;
        faults.add(x, y, z, StructureDiagnostic.FaultKind.valueOf(failure.name()), matcher);
        complete = !diagnostic;
        return diagnostic;
    }
}
