package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.StructureControllerHost;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.structure.compiled.CompiledDynamicPattern;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureSection;
import com.shiver.mmceu.structure.compiled.StructureVisualUpdates;
import com.shiver.mmceu.structure.spec.StructureOffset;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.IdentityHashMap;
import javax.annotation.Nullable;

public final class WorldStructureIndex {
    private final Long2ObjectOpenHashMap<StructureControllerHost<CompiledStructure>[]> sections =
            new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<StructureControllerHost<CompiledStructure>[]> columns =
            new Long2ObjectOpenHashMap<>();
    private final IdentityHashMap<StructureControllerHost<CompiledStructure>, Registration> registrations =
            new IdentityHashMap<>();
    private final IdentityHashMap<CompiledStructure, DynamicLookup> lookups = new IdentityHashMap<>();
    private final ArrayDeque<Registration> pending = new ArrayDeque<>();
    private ArrayDeque<Registration> ready = new ArrayDeque<>();
    private ArrayDeque<Registration> continuations = new ArrayDeque<>();
    private boolean resuming;
    private final Long2IntOpenHashMap nbtSections = new Long2IntOpenHashMap();

    boolean watchesTileNbt() {
        return !nbtSections.isEmpty();
    }

    boolean watchesTileNbt(int x, int y, int z) {
        return !nbtSections.isEmpty() && nbtSections.containsKey(packSection(x >> 4, y >> 4, z >> 4));
    }

    public static long packSection(int cx, int cy, int cz) {
        return ((long) cx & 0x3fffffL) << 42 | ((long) cz & 0x3fffffL) << 20 | (cy & 0xfffffL);
    }

    public static long packChunk(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xffffffffL);
    }

    @Nullable
    public StructureControllerHost<CompiledStructure>[] getAtBlock(int x, int y, int z) {
        return sections.get(packSection(x >> 4, y >> 4, z >> 4));
    }

    @Nullable
    public StructureControllerHost<CompiledStructure>[] getAtChunk(int cx, int cz) {
        return columns.get(packChunk(cx, cz));
    }

    public int size() {
        return registrations.size();
    }

    public int sectionCount() {
        return sections.size();
    }

    public int chunkCount() {
        return columns.size();
    }

    private final StructureVisualUpdates visuals = new StructureVisualUpdates();

    public StructureVisualUpdates visuals() {
        return visuals;
    }

    public int pendingCount() {
        return pending.size() + ready.size() + continuations.size() + visuals.pendingCount();
    }

    // Advance each retry once. Leave unfinished turns at the front and any work enqueued
    // from scan callbacks in pending until the next tick.
    void prepareScans() {
        resuming = false;
        // A controller left over from the previous tick may now be suspended or in backoff.
        while (!ready.isEmpty()) pending.addFirst(ready.removeLast());
        while (!continuations.isEmpty()) pending.addLast(continuations.removeFirst());
        for (int n = pending.size(); n > 0; n--) {
            Registration r = pending.removeFirst();
            if (r.missing != null) {
                r.queued = false;
            } else if (r.delay > 1) {
                r.delay--;
                pending.addLast(r);
            } else {
                ready.addLast(r);
            }
        }
    }

    // Only unfinished scans get a second turn. New requests and retries wait for prepareScans.
    int readyCount() {
        return ready.isEmpty() ? continuations.size() : ready.size();
    }

    void resumeLater(Registration r) {
        if (!r.queued) {
            continuations.addLast(r);
            r.queued = true;
        }
    }

    public void register(StructureControllerHost<CompiledStructure> host) {
        if (registrations.containsKey(host)) {
            return;
        }
        CompiledStructure c = host.compiledStructure();
        int ox = host.originX(), oy = host.originY(), oz = host.originZ();
        LongOpenHashSet keys = new LongOpenHashSet(c.relativeSectionCount());
        LongOpenHashSet chunks = new LongOpenHashSet();
        LongOpenHashSet nbtKeys = c.requiresTileNbt ? new LongOpenHashSet() : null;
        if (nbtKeys != null) {
            for (int i = 0; i < c.nbtCellCount(); i++) {
                net.minecraft.util.math.BlockPos p = c.nbtCell(i);
                nbtKeys.add(packSection((ox + p.getX()) >> 4, (oy + p.getY()) >> 4, (oz + p.getZ()) >> 4));
            }
        }
        for (int i = 0; i < c.sectionCount(); i++) {
            StructureSection s = c.section(i);
            int x = ox + s.offsetX, y = oy + s.offsetY, z = oz + s.offsetZ;
            // A translated solid box touches every section in its bounds. A sparse one
            // can leave holes, so avoid indexing its empty columns.
            if (((x | y | z) & 15) == 0) {
                keys.add(packSection(x >> 4, y >> 4, z >> 4));
                continue;
            }
            if (s.boxMin >= 0) {
                int x1 = x + (s.boxMin & 15), x2 = x + (s.boxMax & 15);
                int z1 = z + ((s.boxMin >>> 4) & 15), z2 = z + ((s.boxMax >>> 4) & 15);
                int y1 = y + (s.boxMin >>> 8), y2 = y + (s.boxMax >>> 8);
                for (int cy = y1 >> 4; cy <= y2 >> 4; cy++) {
                    for (int cz = z1 >> 4; cz <= z2 >> 4; cz++) {
                        for (int cx = x1 >> 4; cx <= x2 >> 4; cx++) {
                            keys.add(packSection(cx, cy, cz));
                        }
                    }
                }
                continue;
            }
            for (int j = s.nextIndex(0); j >= 0; j = s.nextIndex(j + 1)) {
                keys.add(packSection((x + (j & 15)) >> 4, (y + (j >>> 8)) >> 4, (z + ((j >>> 4) & 15)) >> 4));
            }
        }
        DynamicLookup lookup = null;
        if (c.dynamicPatternCount() != 0) {
            lookup = lookups.computeIfAbsent(c, DynamicLookup::new);
            lookup.users++;
            for (IntIterator it = lookup.cells.keySet().iterator(); it.hasNext(); ) {
                int key = it.nextInt();
                keys.add(packSection(
                        (ox + StructureOffset.x(key)) >> 4,
                        (oy + StructureOffset.y(key)) >> 4,
                        (oz + StructureOffset.z(key)) >> 4));
            }
            if (nbtKeys != null && lookup.nbtCells != null) {
                for (IntIterator it = lookup.nbtCells.iterator(); it.hasNext(); ) {
                    int key = it.nextInt();
                    nbtKeys.add(packSection(
                            (ox + StructureOffset.x(key)) >> 4,
                            (oy + StructureOffset.y(key)) >> 4,
                            (oz + StructureOffset.z(key)) >> 4));
                }
            }
        }
        for (it.unimi.dsi.fastutil.longs.LongIterator it = keys.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            chunks.add(packChunk((int) (key >> 42), (int) (key << 22 >> 42)));
        }
        long[] required = chunks.toLongArray();
        for (int i = 0; i < c.modifierCount(); i++) {
            for (var entry : c.modifier(i).cells.entrySet()) {
                net.minecraft.util.math.BlockPos p = entry.getKey();
                int cx = (ox + p.getX()) >> 4, cy = (oy + p.getY()) >> 4, cz = (oz + p.getZ()) >> 4;
                long sectionKey = packSection(cx, cy, cz);
                keys.add(sectionKey);
                chunks.add(packChunk(cx, cz));
                if (nbtKeys != null && entry.getValue().requiresTileNbt()) {
                    nbtKeys.add(sectionKey);
                }
            }
        }
        Registration r = new Registration(host, keys.toLongArray(), required, lookup);
        r.watchedChunks = c.modifierCount() == 0 ? required : chunks.toLongArray();
        r.nbtSections = nbtKeys == null || nbtKeys.isEmpty() ? null : nbtKeys.toLongArray();
        for (long key : r.sections) {
            add(sections, key, host);
        }
        for (long key : r.watchedChunks) {
            add(columns, key, host);
        }
        if (r.nbtSections != null) {
            for (long key : r.nbtSections) {
                nbtSections.addTo(key, 1);
            }
        }
        registrations.put(host, r);
        if (host.structureState() == StructureState.UNFORMED) {
            enqueue(r);
        }
    }

    public void unregister(StructureControllerHost<CompiledStructure> host) {
        Registration r = registrations.remove(host);
        if (r == null) {
            return;
        }
        if (r.nbtSections != null) {
            for (long key : r.nbtSections) {
                if (nbtSections.addTo(key, -1) == 1) {
                    nbtSections.remove(key);
                }
            }
        }
        if (r.queued && !pending.remove(r) && !ready.remove(r)) continuations.remove(r);
        for (long key : r.sections) {
            remove(sections, key, host);
        }
        for (long key : r.watchedChunks) {
            remove(columns, key, host);
        }
        if (r.lookup != null && --r.lookup.users == 0) {
            lookups.remove(r.structure);
        }
    }

    public void clear() {
        visuals.clear();
        pending.clear();
        ready.clear();
        continuations.clear();
        sections.clear();
        columns.clear();
        lookups.clear();
        registrations.clear();
        nbtSections.clear();
    }

    @SuppressWarnings("unchecked")
    private static void add(
            Long2ObjectOpenHashMap<StructureControllerHost<CompiledStructure>[]> map,
            long key,
            StructureControllerHost<CompiledStructure> host) {
        StructureControllerHost<CompiledStructure>[] old = map.get(key);
        StructureControllerHost<CompiledStructure>[] next =
                old == null ? new StructureControllerHost[1] : Arrays.copyOf(old, old.length + 1);
        next[next.length - 1] = host;
        map.put(key, next);
    }

    private static void remove(
            Long2ObjectOpenHashMap<StructureControllerHost<CompiledStructure>[]> map,
            long key,
            StructureControllerHost<CompiledStructure> host) {
        StructureControllerHost<CompiledStructure>[] old = map.get(key);
        if (old.length == 1) {
            map.remove(key);
            return;
        }
        int i = 0;
        while (old[i] != host) {
            i++;
        }
        StructureControllerHost<CompiledStructure>[] next = Arrays.copyOf(old, old.length - 1);
        System.arraycopy(old, i + 1, next, i, next.length - i);
        map.put(key, next);
    }

    Registration registration(StructureControllerHost<CompiledStructure> host) {
        return registrations.get(host);
    }

    void enqueue(Registration r) {
        if (!r.queued && registrations.get(r.host) == r) {
            pending.addLast(r);
            r.queued = true;
        }
    }

    @Nullable
    Registration pollReady() {
        if (ready.isEmpty()) {
            var previous = ready;
            ready = continuations;
            continuations = previous;
            resuming = true;
        }
        Registration r = ready.removeFirst();
        r.queued = false;
        // A callback may have replaced an unfinished scan or retry with a fresh request.
        if (resuming && r.scan == null && r.retryCell == null) {
            if (r.missing == null) enqueue(r);
            return null;
        }
        return r;
    }

    static final class Registration {
        final StructureControllerHost<CompiledStructure> host;
        final CompiledStructure structure;
        final long[] sections, chunks;
        long[] watchedChunks, nbtSections;

        boolean required(long chunk) {
            if (chunks == watchedChunks) {
                return true;
            }
            for (long key : chunks) {
                if (key == chunk) {
                    return true;
                }
            }
            return false;
        }

        final DynamicLookup lookup;
        LongOpenHashSet missing;
        SlicedScanSession scan;
        FailedCell failedCell, retryCell;
        com.shiver.mmceu.api.structure.MatchFailure retryHeadFailure;
        int[] directions;
        java.util.Map<java.util.UUID, java.util.function.Consumer<com.shiver.mmceu.api.structure.StructureDiagnostic>>
                requests;
        boolean queued, diagnostic, dirtyWhileSuspended;
        int delay = 1, backoff = 20;

        Registration(
                StructureControllerHost<CompiledStructure> host, long[] sections, long[] chunks, DynamicLookup lookup) {
            this.host = host;
            this.structure = host.compiledStructure();
            this.sections = sections;
            this.chunks = chunks;
            this.lookup = lookup;
        }
    }

    public static final class DynamicLookup {
        // Upper word selects the pattern. The lower word indexes its expanded body or marks an end.
        private static final long NO_BODY = 0xffffffffL;

        static int repeatIndex(long hit, int sliceSize) {
            return (int) hit < 0 ? Integer.MAX_VALUE : (int) hit / sliceSize;
        }

        final Int2LongOpenHashMap cells;
        private final Int2LongOpenHashMap[] alternatives = new Int2LongOpenHashMap[6];
        private it.unimi.dsi.fastutil.ints.IntOpenHashSet nbtCells;

        boolean needsNbt(int x, int y, int z) {
            return nbtCells != null && nbtCells.contains(key(x, y, z));
        }

        int users;

        public static int key(int x, int y, int z) {
            return StructureOffset.pack(x, y, z);
        }

        long body(int key, int direction) {
            return alternatives[direction].get(key);
        }

        DynamicLookup(CompiledStructure c) {
            cells = new Int2LongOpenHashMap(c.maxBlockCount - c.totalBlockCount);
            cells.defaultReturnValue(-1);
            alternatives[0] = cells;
            for (int p = 0; p < c.dynamicPatternCount(); p++) {
                final long patternId = (long) p << 32;
                CompiledDynamicPattern pattern = c.dynamicPattern(p);
                pattern.visitPossible((d, r, x, y, z, slice) -> {
                    if (alternatives[d] == null) {
                        alternatives[d] = new Int2LongOpenHashMap();
                        alternatives[d].defaultReturnValue(-1);
                    }
                    for (int j = 0; j < slice.size(); j++) {
                        int key = key(x + slice.x(j), y + slice.y(j), z + slice.z(j));
                        if (c.matcher(slice.paletteIndex(j)).requiresTileNbt()) {
                            if (nbtCells == null) {
                                nbtCells = new it.unimi.dsi.fastutil.ints.IntOpenHashSet();
                            }
                            nbtCells.add(key);
                        }
                        if ((d != 0 || slice == pattern.end) && !cells.containsKey(key)) {
                            cells.put(key, patternId | NO_BODY);
                        }
                        if (slice == pattern.slice) {
                            alternatives[d].put(key, patternId | ((long) r * slice.size() + j));
                        }
                    }
                });
            }
        }
    }
}
