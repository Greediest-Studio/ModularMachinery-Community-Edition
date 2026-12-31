package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureControllerHost;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.core.PackedBlockSection;
import com.shiver.mmceu.structure.compiled.CompiledDynamicPattern;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureSection;
import java.util.Arrays;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.world.chunk.Chunk;

public final class SlicedScanSession {
    private final CompiledStructure structure;
    private final int ox, oy, oz;
    private final boolean diagnostic;
    private final StructureDiagnostic.Builder faults = new StructureDiagnostic.Builder();
    private final int[] repeats, directions;
    private int direction, best = -1, prefix;
    private boolean checkingEnd, fallback;
    private int faultX, faultY, faultZ;
    private MatchFailure candidateFailure;
    private BlockMatcher candidateMatcher;
    private int sliceFaultX, sliceFaultY, sliceFaultZ;
    private BlockMatcher sliceFaultMatcher;
    private boolean hasSliceFault;
    private int endFaultX, endFaultY, endFaultZ;
    private BlockMatcher endFaultMatcher;
    private boolean hasEndFault;
    private int fallbackEndX, fallbackEndY, fallbackEndZ;
    private BlockMatcher fallbackEndMatcher;
    private boolean hasFallbackEnd;
    private FailedCell optionalWitnesses;
    private boolean optionalWitnessesValid = true;
    private FailedCell failedCell;
    private SectionView[] sectionViews;
    private int section, cursor, rank, pattern, repeat, cell;
    private boolean optional, failed, complete, missing;
    private long missingKey;

    SlicedScanSession(StructureControllerHost<CompiledStructure> host, boolean diagnostic) {
        structure = host.compiledStructure();
        ox = host.originX();
        oy = host.originY();
        oz = host.originZ();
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

    @Nullable
    FailedCell failedCell() {
        return failedCell;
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
            } else if (s.stateOnly && world instanceof WorldStructureAccess access && s.nonEmptyCount >= 16) {
                if (!scanSparse(access, budget, s)) {
                    return;
                }
            } else {
                int local = s.nextIndex(cursor);
                while (local >= 0) {
                    BlockMatcher matcher = structure.matcher(s.paletteAtRank(rank));
                    if (!budget.takeCell(!s.stateOnly && (matcher.hasPredicate() || matcher.requiresTileNbt()))) {
                        return;
                    }
                    int x = ox + s.offsetX + (local & 15);
                    int y = oy + s.offsetY + (local >>> 8);
                    int z = oz + s.offsetZ + ((local >>> 4) & 15);
                    rank++;
                    if (!accept(world, x, y, z, matcher)) {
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
                BlockMatcher matcher = structure.matcher(slice.paletteIndex(cell));
                if (!budget.takeCell(matcher.hasPredicate() || matcher.requiresTileNbt())) {
                    return;
                }
                if (!accept(world, x + slice.x(cell), y + slice.y(cell), z + slice.z(cell), matcher)) {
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

    // Only pure state matchers use this view. A palette ID is valid for one section
    // and one uninterrupted scan. Reuse the 2-way stamp-versioned cache across sections
    // so 5-8 bit sections never allocate per-section tables and alternating matchers do not thrash.
    private static final class SectionView {
        private static final int SETS = 32;
        private static final int MASK = SETS - 1;
        final PackedBlockSection packed = new PackedBlockSection();
        private int[] stamps;
        private int[] keys;
        private MatchFailure[] results;
        private int stamp;

        SectionView open(Chunk chunk, int sy) {
            if (!packed.bind(chunk, sy)) {
                return null;
            }
            if (++stamp == 0) {
                if (stamps != null) {
                    Arrays.fill(stamps, 0);
                }
                stamp = 1;
            }
            return this;
        }

        void clear() {
            packed.clear();
        }

        MatchFailure match(int local, int matcherIndex, BlockMatcher matcher) {
            int id = packed.idAt(local);
            int key = (matcherIndex << 8) | id;
            if (stamps == null) {
                stamps = new int[SETS * 2];
                keys = new int[SETS * 2];
                results = new MatchFailure[SETS * 2];
            }
            int slot = ((id ^ (matcherIndex * 0x9e3779b9)) & MASK) << 1;
            if (stamps[slot] == stamp && keys[slot] == key) {
                return results[slot];
            }
            int second = slot + 1;
            if (stamps[second] == stamp && keys[second] == key) {
                return results[second];
            }
            MatchFailure failure = matcher.match(packed.state(id), null);
            if (stamps[slot] == stamp) {
                stamps[second] = stamp;
                keys[second] = keys[slot];
                results[second] = results[slot];
            }
            stamps[slot] = stamp;
            keys[slot] = key;
            results[slot] = failure;
            return failure;
        }
    }

    private SectionView[] sectionViews() {
        if (sectionViews == null) {
            sectionViews =
                    new SectionView[] {new SectionView(), new SectionView(), new SectionView(), new SectionView()};
        }
        return sectionViews;
    }

    private static void clearViews(SectionView[] views) {
        for (int i = 0; i < views.length; i++) {
            views[i].clear();
        }
    }

    // Sparse masks must not touch a missing column until the first required cell
    // in it. Reuse a column and its section only within this uninterrupted slice.
    private boolean scanSparse(WorldStructureAccess world, ScanBudget budget, StructureSection s) {
        // A 16x16 blueprint section intersects at most two columns along each axis.
        int baseX = (ox + s.offsetX) >> 4, baseZ = (oz + s.offsetZ) >> 4;
        Chunk[] columns = new Chunk[4];
        SectionView[] scratch = sectionViews();
        SectionView[] views = new SectionView[4];
        int sy = 0, opened = 0;
        try {
            for (int local = s.nextIndex(cursor); local >= 0; local = s.nextIndex(cursor)) {
                if (!budget.takeCell(false)) return false;
                int x = ox + s.offsetX + (local & 15);
                int y = oy + s.offsetY + (local >>> 8);
                int z = oz + s.offsetZ + ((local >>> 4) & 15);
                int column = ((x >> 4) - baseX) + 2 * ((z >> 4) - baseZ);
                Chunk chunk = columns[column];
                if (chunk == null) {
                    chunk = world.loadedChunk(x >> 4, z >> 4);
                    if (chunk == null) return unavailable(x, z);
                    columns[column] = chunk;
                }
                if ((y >> 4) != sy) {
                    sy = y >> 4;
                    opened = 0;
                }
                if ((opened & (1 << column)) == 0) {
                    views[column] = scratch[column].open(chunk, sy);
                    opened |= 1 << column;
                }
                SectionView view = views[column];
                int matcherIndex = s.paletteAtRank(rank++);
                BlockMatcher matcher = structure.matcher(matcherIndex);
                MatchFailure failure = view == null
                        ? matcher.match(WorldStructureAccess.read(chunk, x, y, z), null)
                        : view.match(StructureSection.localIndex(x, y, z), matcherIndex, matcher);
                if (failure != null && !reject(x, y, z, matcher, failure)) return false;
                cursor = local + 1;
            }
            return true;
        } finally {
            clearViews(scratch);
        }
    }

    // The clipped edge of a solid structure is still a box. Fetch at most four
    // columns for this slice and keep the same X, Z, Y order as the mask iterator.
    private boolean scanBox(WorldStructureAccess world, ScanBudget budget, StructureSection s) {
        boolean expired = budget.exhausted();
        if (expired && budget.used() != 0) return false;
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

        // Only state-only sections reach here. Never retain a view across a budget yield.
        BlockMatcher uniform = s.uniformPalette < 0 ? null : structure.matcher(s.uniformPalette);
        IBlockState accepted = null;
        int stop = rank + Math.min(s.nonEmptyCount - rank, expired ? 1 : budget.remaining());
        int row = rank / width;
        int x = rank % width, z = row % depth, y = bottom + row / depth;
        int visited = rank;
        int nextCheck = rank + ScanBudget.CHECK_INTERVAL;
        SectionView[] scratch = sectionViews();
        SectionView pNW = null, pNE = null, pSW = null, pSE = null;
        try {
            scan:
            while (visited < stop) {
                if (visited == rank || (y & 15) == 0) {
                    int sy = y >> 4;
                    pNW = scratch[0].open(nw, sy);
                    pNE = ne == nw ? null : scratch[1].open(ne, sy);
                    pSW = sw == nw ? null : scratch[2].open(sw, sy);
                    pSE = se == nw ? null : scratch[3].open(se, sy);
                }
                for (; z < depth && visited < stop; z++) {
                    if (visited >= nextCheck) {
                        if (budget.exhausted()) break scan;
                        nextCheck = visited + ScanBudget.CHECK_INTERVAL;
                    }
                    while (x < width && visited < stop) {
                        Chunk chunk = z < splitZ ? (x < splitX ? nw : ne) : (x < splitX ? sw : se);
                        int end = Math.min(x < splitX ? splitX : width, x + (stop - visited));
                        SectionView view = z < splitZ ? (x < splitX ? pNW : pNE) : (x < splitX ? pSW : pSE);
                        if (uniform != null && view != null && view.packed.hasPackedRows()) {
                            PackedBlockSection packed = view.packed;
                            long values = packed.row(y, front + z);
                            long span = PackedBlockSection.lanes(left + x, end - x);
                            int first = (int) (values >>> (((left + x) & 15) * 4)) & 15;
                            if ((PackedBlockSection.positions(values, first) & span) == span) {
                                IBlockState state = packed.state(first);
                                if (state == accepted || uniform.match(state, null) == null) {
                                    accepted = state;
                                    visited += end - x;
                                    x = end;
                                    continue;
                                }
                            }
                        }
                        // A mixed or failing span needs exact per-cell diagnostics and accounting.
                        for (; x < end; x++, visited++) {
                            int matcherIndex = uniform == null ? s.paletteAtRank(visited) : s.uniformPalette;
                            BlockMatcher matcher = uniform == null ? structure.matcher(matcherIndex) : uniform;
                            MatchFailure failure = view == null
                                    ? matcher.match(WorldStructureAccess.read(chunk, left + x, y, front + z), null)
                                    : view.match(
                                            StructureSection.localIndex(left + x, y, front + z), matcherIndex, matcher);
                            if (failure != null && !reject(left + x, y, front + z, matcher, failure)) {
                                budget.consume(visited - rank + 1);
                                return false;
                            }
                        }
                    }
                    x = 0;
                }
                z = 0;
                y++;
            }
            budget.consume(visited - rank);
            rank = visited;
            return rank == s.nonEmptyCount;
        } finally {
            clearViews(scratch);
        }
    }

    private void finishDirection(CompiledDynamicPattern part, boolean valid) {
        if (valid && repeat > best) {
            best = repeat;
            directions[pattern] = direction;
        }
        if (valid || best >= 0) {
            optionalWitnessesValid = false;
            optionalWitnesses = null;
        } else if (optionalWitnessesValid) {
            if (!hasEndFault) {
                if (hasSliceFault) {
                    optionalWitnesses =
                            new FailedCell(sliceFaultX, sliceFaultY, sliceFaultZ, sliceFaultMatcher, optionalWitnesses);
                } else {
                    optionalWitnessesValid = false;
                    optionalWitnesses = null;
                }
            } else if (!hasFallbackEnd) {
                if (hasSliceFault) {
                    optionalWitnesses =
                            new FailedCell(sliceFaultX, sliceFaultY, sliceFaultZ, sliceFaultMatcher, optionalWitnesses);
                }
                optionalWitnesses = new FailedCell(endFaultX, endFaultY, endFaultZ, endFaultMatcher, optionalWitnesses);
            } else {
                boolean dynamicShorten = repeat > part.minRepeats;
                optionalWitnesses = new FailedCell(
                        fallbackEndX,
                        fallbackEndY,
                        fallbackEndZ,
                        fallbackEndMatcher,
                        optionalWitnesses,
                        dynamicShorten);
                if (hasSliceFault) {
                    optionalWitnesses = new FailedCell(
                            sliceFaultX,
                            sliceFaultY,
                            sliceFaultZ,
                            sliceFaultMatcher,
                            optionalWitnesses,
                            dynamicShorten);
                }
                optionalWitnesses = new FailedCell(
                        endFaultX, endFaultY, endFaultZ, endFaultMatcher, optionalWitnesses, dynamicShorten);
            }
        }
        hasSliceFault = hasEndFault = hasFallbackEnd = false;
        checkingEnd = fallback = false;
        if (best < part.maxRepeats && ++direction < part.directionCount()) {
            repeat = prefix;
            return;
        }
        if (best < 0) {
            if (!failed && optionalWitnessesValid && optionalWitnesses != null) {
                failedCell = optionalWitnesses;
            }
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
        optionalWitnesses = null;
        optionalWitnessesValid = true;
        hasSliceFault = hasEndFault = hasFallbackEnd = false;
    }

    private boolean unavailable(int x, int z) {
        missing = true;
        missingKey = WorldStructureIndex.packChunk(x >> 4, z >> 4);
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
            if (!checkingEnd) {
                sliceFaultX = x;
                sliceFaultY = y;
                sliceFaultZ = z;
                sliceFaultMatcher = matcher;
                hasSliceFault = true;
            } else if (!fallback) {
                endFaultX = x;
                endFaultY = y;
                endFaultZ = z;
                endFaultMatcher = matcher;
                hasEndFault = true;
            } else {
                fallbackEndX = x;
                fallbackEndY = y;
                fallbackEndZ = z;
                fallbackEndMatcher = matcher;
                hasFallbackEnd = true;
            }
            if (!fallback) {
                faultX = x;
                faultY = y;
                faultZ = z;
                candidateFailure = failure;
                candidateMatcher = matcher;
            }
            return false;
        }
        if (!failed) {
            failedCell = new FailedCell(x, y, z, matcher, null);
        }
        failed = true;
        faults.add(x, y, z, StructureDiagnostic.FaultKind.valueOf(failure.name()), matcher);
        complete = !diagnostic;
        return diagnostic;
    }
}
