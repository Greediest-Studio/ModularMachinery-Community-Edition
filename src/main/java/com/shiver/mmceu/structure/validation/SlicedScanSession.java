package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureControllerHost;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.structure.compiled.CompiledDynamicPattern;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureSection;
import net.minecraft.block.state.IBlockState;
import net.minecraft.world.chunk.Chunk;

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
    private boolean optional, failed, complete, missing;
    private long missingKey;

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

    boolean missingChunk() {
        return missing;
    }

    long missingKey() {
        return missingKey;
    }

    void advance(StructureAccess world, ScanBudget budget) {
        while (section < structure.sectionCount()) {
            StructureSection s = structure.section(section);
            if (s.boxMin >= 0 && s.stateOnly && world instanceof WorldStructureAccess access) {
                if (!scanBox(access, budget, s)) {
                    return;
                }
            } else {
                int local = s.nextIndex(cursor);
                while (local >= 0) {
                    if (budget.exhausted()) {
                        return;
                    }
                    int x = ox + s.offsetX + (local & 15);
                    int y = oy + s.offsetY + (local >>> 8);
                    int z = oz + s.offsetZ + ((local >>> 4) & 15);
                    budget.consume(1);
                    if (!accept(world, x, y, z, structure.matcher(s.paletteAtRank(rank++)))) {
                        return;
                    }
                    cursor = local + 1;
                    local = s.nextIndex(cursor);
                }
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
                if (budget.exhausted()) {
                    return;
                }
                budget.consume(1);
                if (!accept(
                        world,
                        x + slice.x(cell),
                        y + slice.y(cell),
                        z + slice.z(cell),
                        structure.matcher(slice.paletteIndex(cell)))) {
                    if (complete || missing) {
                        return;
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
                return;
            }
        }
        complete = true;
    }

    // The clipped edge of a solid structure is still a box. Fetch at most four
    // columns for this slice and keep the same X, Z, Y order as the mask iterator.
    private boolean scanBox(WorldStructureAccess world, ScanBudget budget, StructureSection s) {
        if (budget.denseExhausted()) {
            return false;
        }
        int left = ox + s.offsetX + (s.boxMin & 15), front = oz + s.offsetZ + ((s.boxMin >>> 4) & 15);
        int bottom = oy + s.offsetY + (s.boxMin >>> 8);
        int width = (s.boxMax & 15) - (s.boxMin & 15) + 1;
        int depth = ((s.boxMax >>> 4) & 15) - ((s.boxMin >>> 4) & 15) + 1;
        int splitX = Math.min(width, 16 - (left & 15)), splitZ = Math.min(depth, 16 - (front & 15));
        int cx = left >> 4, cz = front >> 4;
        Chunk nw = world.loadedChunk(cx, cz);
        if (nw == null) return unavailable(left, front);
        Chunk ne = splitX == width ? nw : world.loadedChunk(cx + 1, cz);
        if (ne == null) return unavailable(left + splitX, front);
        Chunk sw = splitZ == depth ? nw : world.loadedChunk(cx, cz + 1);
        if (sw == null) return unavailable(left, front + splitZ);
        Chunk se = splitX == width || splitZ == depth ? nw : world.loadedChunk(cx + 1, cz + 1);
        if (se == null) return unavailable(left + splitX, front + splitZ);

        // A state-only matcher has no NBT or script dependencies. Reuse its last
        // success, but still read every position from the live world.
        BlockMatcher uniform = s.uniformPalette < 0 ? null : structure.matcher(s.uniformPalette);
        IBlockState accepted = null;
        int stop = rank + Math.min(s.nonEmptyCount - rank, budget.remaining());
        int row = rank / width;
        int x = rank % width, z = row % depth, y = bottom + row / depth;
        int visited = rank;
        while (visited < stop) {
            for (; z < depth && visited < stop; z++) {
                while (x < width && visited < stop) {
                    Chunk chunk = z < splitZ ? (x < splitX ? nw : ne) : (x < splitX ? sw : se);
                    int end = Math.min(x < splitX ? splitX : width, x + (stop - visited));
                    for (; x < end; x++, visited++) {
                        IBlockState state = WorldStructureAccess.read(chunk, left + x, y, front + z);
                        if (uniform != null && state == accepted && state != null) {
                            continue;
                        }
                        BlockMatcher matcher = uniform == null ? structure.matcher(s.paletteAtRank(visited)) : uniform;
                        MatchFailure failure = matcher.match(world, left + x, y, front + z, state, null);
                        if (failure == null) {
                            accepted = state;
                        } else if (!reject(left + x, y, front + z, matcher, failure)) {
                            budget.consume(visited - rank + 1);
                            return false;
                        }
                    }
                }
                x = 0;
            }
            z = 0;
            y++;
            if (visited < stop && budget.denseExhausted()) {
                break;
            }
        }
        budget.consume(visited - rank);
        rank = visited;
        return rank == s.nonEmptyCount;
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

    private boolean unavailable(int x, int z) {
        if (probe) {
            complete = failed = true;
        } else {
            missing = true;
            missingKey = WorldStructureIndex.packChunk(x >> 4, z >> 4);
        }
        return false;
    }

    private boolean accept(StructureAccess world, int x, int y, int z, BlockMatcher matcher) {
        IBlockState state;
        if (world instanceof WorldStructureAccess access) {
            Chunk chunk = access.loadedChunk(x >> 4, z >> 4);
            if (chunk == null) {
                return unavailable(x, z);
            }
            state = WorldStructureAccess.read(chunk, x, y, z);
        } else {
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                return unavailable(x, z);
            }
            state = world.getBlockState(x, y, z);
        }
        MatchFailure failure =
                matcher.match(world, x, y, z, state, matcher.requiresTileNbt() ? world.getTileNbt(x, y, z) : null);
        return failure == null || reject(x, y, z, matcher, failure);
    }

    private boolean reject(int x, int y, int z, BlockMatcher matcher, MatchFailure failure) {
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
