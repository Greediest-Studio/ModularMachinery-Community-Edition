package com.shiver.mmceu.structure;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureControllerHost;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.structure.WorldStructureIndex.Registration;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Objects;

/** Main-thread event dispatch and bounded work queue. Formed controllers have no periodic task. */
public final class IncrementalStructureValidator {
    public static final int DEFAULT_MAX_CELLS_PER_TICK = 2048;
    private final WorldStructureIndex index;
    private final int budget;

    public IncrementalStructureValidator(WorldStructureIndex index) { this(index, DEFAULT_MAX_CELLS_PER_TICK); }

    public IncrementalStructureValidator(WorldStructureIndex index, int maxCellsPerTick) {
        if (maxCellsPerTick <= 0) throw new IllegalArgumentException("Expected positive scan budget");
        this.index = Objects.requireNonNull(index);
        this.budget = maxCellsPerTick;
    }

    public void onBlockChanged(StructureAccess world, int wx, int wy, int wz) {
        StructureControllerHost<CompiledStructure>[] hosts = index.getAtBlock(wx, wy, wz);
        if (hosts == null) return;
        for (StructureControllerHost<CompiledStructure> host : hosts) {
            Registration r = index.registration(host);
            if (r == null) continue;
            CompiledStructure c = r.structure;
            int x = wx - host.originX(), y = wy - host.originY(), z = wz - host.originZ();
            if (x < c.minX || x > c.maxX || y < c.minY || y > c.maxY || z < c.minZ || z > c.maxZ) continue;
            if (host.structureState() == StructureState.UNFORMED) {
                refresh(r, r.diagnostic);
                continue;
            }
            int id = c.paletteIndexAt(x, y, z);
            FunctionalSlot slot;
            int dynamicIndex = -1, segment = -1;
            if (id >= 0) {
                slot = c.functionalSlots.at(x, y, z);
            } else if (r.lookup != null) {
                int key = WorldStructureIndex.DynamicLookup.key(x, y, z);
                long hit = r.lookup.cells.get(key);
                if (hit < 0) continue;
                int p = (int) hit >>> 8;
                int[] active = host.activeDynamicRepeats();
                if (p >= active.length) continue;
                int direction = r.directions == null ? host.activeDynamicDirection(p) : r.directions[p];
                CompiledDynamicPattern pattern = c.dynamicPattern(p).direction(direction);
                if (direction != 0) hit = r.lookup.body(key, direction);
                int repeat = (int) hit & 255;
                CompiledDynamicPattern.RepeatableSlice slice;
                if (repeat < active[p]) {
                    slice = pattern.slice;
                    id = slice.paletteIndex((int) (hit >>> 32));
                } else {
                    if (pattern.end == null) continue;
                    repeat = active[p];
                    slice = pattern.end;
                    id = slice.paletteIndexAt(x - pattern.offsetX(repeat), y - pattern.offsetY(repeat),
                            z - pattern.offsetZ(repeat));
                    if (id < 0) continue;
                }
                dynamicIndex = p;
                segment = repeat;
                slot = slice.functionalSlots.at(x - pattern.offsetX(repeat), y - pattern.offsetY(repeat),
                        z - pattern.offsetZ(repeat));
            } else {
                continue;
            }
            if (host.structureState() == StructureState.PARTIAL_UNLOADED) {
                r.dirtyWhileSuspended = true;
                continue;
            }
            if (!world.isChunkLoaded(wx >> 4, wz >> 4)) {
                suspend(r, WorldStructureIndex.packChunk(wx >> 4, wz >> 4));
                r.dirtyWhileSuspended = true;
                continue;
            }
            BlockMatcher matcher = c.matcher(id);
            MatchFailure failure = matcher.match(world, wx, wy, wz, world.getBlockState(wx, wy, wz),
                    matcher.requiresTileNbt() ? world.getTileNbt(wx, wy, wz) : null);
            if (failure != null) {
                broken(r, StructureDiagnostic.single(wx, wy, wz, failure, matcher));
            } else {
                if (r.scan != null) refresh(r, r.diagnostic);
                if (slot != null) {
                    if (dynamicIndex < 0) host.onFunctionalSlotChanged(slot, wx, wy, wz);
                    else host.onDynamicSlotChanged(slot, wx, wy, wz, dynamicIndex, segment);
                }
            }
        }
    }

    public void requestRefresh(StructureControllerHost<CompiledStructure> host, boolean diagnostic) {
        Registration r = index.registration(host);
        if (r != null) refresh(r, diagnostic);
    }

    /** Reply once, after the complete diagnostic scan. Coalesce repeat requests from the same player. */
    public boolean requestDiagnostic(StructureControllerHost<CompiledStructure> host, java.util.UUID player,
                                     java.util.function.Consumer<StructureDiagnostic> result) {
        Registration r = index.registration(host);
        if (r == null || r.missing != null) return false;
        if (r.requests == null) r.requests = new java.util.LinkedHashMap<>();
        r.requests.put(player, Objects.requireNonNull(result));
        if (!r.diagnostic) refresh(r, true);
        return true;
    }

    private void refresh(Registration r, boolean diagnostic) {
        r.scan = null;
        r.delay = 1;
        r.backoff = 20;
        r.diagnostic = diagnostic || r.requests != null;
        if (r.missing == null) index.enqueue(r);
        else r.dirtyWhileSuspended = true;
    }

    void checkAvailability(StructureAccess world, StructureControllerHost<CompiledStructure> host) {
        Registration r = index.registration(host);
        if (r != null) available(world, r);
    }

    public void onChunkUnload(int cx, int cz) {
        StructureControllerHost<CompiledStructure>[] hosts = index.getAtChunk(cx, cz);
        if (hosts == null) return;
        for (StructureControllerHost<CompiledStructure> host : hosts) {
            Registration r = index.registration(host);
            if (r != null) suspend(r, WorldStructureIndex.packChunk(cx, cz));
        }
    }

    private static void suspend(Registration r, long chunk) {
        boolean first = r.missing == null;
        if (first) r.missing = new LongOpenHashSet();
        r.missing.add(chunk);
        if (r.scan != null || r.queued) r.dirtyWhileSuspended = true;
        r.scan = null;
        if (first && r.host.structureState() != StructureState.PARTIAL_UNLOADED) r.host.onPartialUnloaded();
    }

    public void onChunkLoad(StructureAccess world, int cx, int cz) {
        StructureControllerHost<CompiledStructure>[] hosts = index.getAtChunk(cx, cz);
        if (hosts == null || !world.isChunkLoaded(cx, cz)) return;
        long key = WorldStructureIndex.packChunk(cx, cz);
        for (StructureControllerHost<CompiledStructure> host : hosts) {
            Registration r = index.registration(host);
            if (r == null || r.missing == null || !r.missing.remove(key) || !r.missing.isEmpty()) continue;
            if (!available(world, r)) continue;
            r.missing = null;
            host.onChunksRestored();
            if (host.structureState() == StructureState.UNFORMED || r.dirtyWhileSuspended) refresh(r, r.diagnostic);
            r.dirtyWhileSuspended = false;
        }
    }

    private static boolean available(StructureAccess world, Registration r) {
        boolean loaded = true;
        for (long key : r.chunks) {
            if (!world.isChunkLoaded((int) (key >> 32), (int) key)) {
                suspend(r, key);
                loaded = false;
            }
        }
        return loaded;
    }

    /** One shared world budget. Rotate unfinished jobs behind waiting controllers for fairness. */
    public int tick(StructureAccess world) {
        int remaining = budget;
        int jobs = index.pendingCount();
        while (jobs-- > 0 && remaining > 0) {
            Registration r = index.poll();
            if (r == null) break;
            if (r.missing != null) continue;
            if (r.delay > 1) {
                r.delay--;
                index.enqueue(r);
                continue;
            }
            if (!available(world, r)) continue;
            if (!r.host.canFormStructure()) {
                StructureDiagnostic.Builder b = new StructureDiagnostic.Builder();
                b.add(r.host.originX(), r.host.originY(), r.host.originZ(),
                        StructureDiagnostic.FaultKind.WRONG_BLOCK, "blueprint");
                broken(r, b.build());
                if (r.requests != null) {
                    java.util.Map<java.util.UUID, java.util.function.Consumer<StructureDiagnostic>> reqs = r.requests;
                    r.requests = null;
                    StructureDiagnostic diag = b.build();
                    reqs.values().forEach(cb -> cb.accept(diag));
                }
                continue;
            }
            if (r.scan == null) r.scan = new SlicedScanSession(r.host, r.diagnostic);
            SlicedScanSession scan = r.scan;
            remaining -= scan.advance(world, remaining);
            if (r.scan != scan || index.registration(r.host) != r) continue;
            if (!scan.complete()) {
                index.enqueue(r);
                continue;
            }
            r.scan = null;
            r.diagnostic = false;
            java.util.Map<java.util.UUID, java.util.function.Consumer<StructureDiagnostic>> requests = r.requests;
            r.requests = null;
            if (scan.failed()) {
                broken(r, scan.diagnostic());
            } else {
                r.backoff = 20;
                r.directions = scan.directions();
                r.host.onStructureFormed(scan.repeats(), r.directions);
                r.host.onDiagnosticUpdated(scan.diagnostic());
            }
            if (requests != null) requests.values().forEach(callback -> callback.accept(scan.diagnostic()));
        }
        return budget - remaining;
    }

    private void broken(Registration r, StructureDiagnostic diagnostic) {
        r.scan = null;
        r.diagnostic = r.requests != null;
        r.delay = r.diagnostic ? 1 : r.backoff;
        r.backoff = Math.min(160, r.backoff * 2);
        if (r.host.structureState() == StructureState.FORMED) r.host.onStructureBroken(diagnostic);
        r.host.onDiagnosticUpdated(diagnostic);
        index.enqueue(r);
    }
}
