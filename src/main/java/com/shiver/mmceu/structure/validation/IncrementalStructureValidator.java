package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureControllerHost;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.structure.compiled.CompiledDynamicPattern;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.validation.WorldStructureIndex.Registration;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Objects;
import java.util.function.LongSupplier;

public final class IncrementalStructureValidator {
    public static final int DEFAULT_MAX_CELLS_PER_TICK = 1_048_576;
    private final WorldStructureIndex index;
    private final int maxCellsPerTick;
    private final LongSupplier clock;

    public IncrementalStructureValidator(WorldStructureIndex index) {
        this(index, DEFAULT_MAX_CELLS_PER_TICK);
    }

    public IncrementalStructureValidator(WorldStructureIndex index, int maxCellsPerTick) {
        this(index, maxCellsPerTick, System::nanoTime);
    }

    IncrementalStructureValidator(WorldStructureIndex index, int maxCellsPerTick, LongSupplier clock) {
        if (maxCellsPerTick <= 0) {
            throw new IllegalArgumentException("Expected positive scan budget");
        }
        this.index = Objects.requireNonNull(index);
        this.maxCellsPerTick = maxCellsPerTick;
        this.clock = Objects.requireNonNull(clock);
    }

    public void onBlockChanged(StructureAccess world, int wx, int wy, int wz) {
        onBlockChanged(world, wx, wy, wz, true);
    }

    public void onBlockChanged(StructureAccess world, int wx, int wy, int wz, boolean stateChanged) {
        StructureControllerHost<CompiledStructure>[] hosts = index.getAtBlock(wx, wy, wz);
        if (hosts == null) {
            return;
        }
        for (StructureControllerHost<CompiledStructure> host : hosts) {
            Registration r = index.registration(host);
            if (r == null) {
                continue;
            }
            CompiledStructure c = r.structure;
            if (!stateChanged && !c.requiresTileNbt) continue;
            int x = wx - host.originX(), y = wy - host.originY(), z = wz - host.originZ();
            int[] optional = c.modifierCount() == 0 ? null : c.modifiersAt(x, y, z);
            if (optional == null
                    && (x < c.minX || x > c.maxX || y < c.minY || y > c.maxY || z < c.minZ || z > c.maxZ)) {
                continue;
            }
            if (optional != null && !stateChanged) {
                boolean nbt = false;
                net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(x, y, z);
                for (int i : optional) {
                    nbt |= c.modifier(i).cells.get(pos).requiresTileNbt();
                }
                if (!nbt) {
                    optional = null;
                }
            }
            if (host.structureState() == StructureState.UNFORMED) {
                BlockMatcher fixed = stateChanged ? null : c.matcherAt(x, y, z);
                if (stateChanged
                        || optional != null
                        || fixed != null && fixed.requiresTileNbt()
                        || r.lookup != null && r.lookup.needsNbt(x, y, z)) {
                    // A repair event at the scan's first cell needs no separate probe, and
                    // breaking an earlier dynamic slice can make a shorter repeat valid.
                    FailedCell fault = r.failedCell;
                    if (fault != null
                            && ((fault.next == null
                                            && fault.x == wx
                                            && fault.y == wy
                                            && fault.z == wz
                                            && fault.firstIn(c, x, y, z))
                                    || (fault.clearOnDynamicChange
                                            && r.lookup != null
                                            && r.lookup.cells.containsKey(
                                                    WorldStructureIndex.DynamicLookup.key(x, y, z))))) {
                        r.failedCell = null;
                        r.retryCell = null;
                        r.retryHeadFailure = null;
                    }
                    refresh(r, r.diagnostic);
                }
                continue;
            }
            int id = c.paletteIndexAt(x, y, z);
            FunctionalSlot slot = null;
            CompiledDynamicPattern extension = null;
            int dynamicIndex = -1, segment = -1;
            if (id >= 0) {
                if (c.functionalSlots.size() != 0) {
                    slot = c.functionalSlots.at(x, y, z);
                }
            } else if (r.lookup != null && r.lookup.cells.containsKey(WorldStructureIndex.DynamicLookup.key(x, y, z))) {
                int key = WorldStructureIndex.DynamicLookup.key(x, y, z);
                long hit = r.lookup.cells.get(key);
                int p = (int) (hit >>> 32);
                int[] active = host.activeDynamicRepeats();
                if (p >= active.length) {
                    continue;
                }
                int direction = r.directions == null ? host.activeDynamicDirection(p) : r.directions[p];
                CompiledDynamicPattern pattern = c.dynamicPattern(p).direction(direction);
                if (direction != 0) {
                    hit = r.lookup.body(key, direction);
                }
                int repeat = WorldStructureIndex.DynamicLookup.repeatIndex(hit, pattern.slice.size());
                CompiledDynamicPattern.RepeatableSlice slice;
                if (repeat < active[p]) {
                    slice = pattern.slice;
                    id = slice.paletteIndex((int) hit % slice.size());
                } else {
                    repeat = active[p];
                    slice = pattern.end;
                    if (slice != null) {
                        id = slice.paletteIndexAt(
                                x - pattern.offsetX(repeat), y - pattern.offsetY(repeat), z - pattern.offsetZ(repeat));
                    }
                    if (repeat < pattern.maxRepeats && (stateChanged || r.lookup.needsNbt(x, y, z))) {
                        if (id < 0) {
                            refresh(r, r.diagnostic);
                        } else {
                            extension = pattern;
                        }
                    }
                    if (id < 0) {
                        if (optional != null && host.structureState() == StructureState.FORMED) {
                            host.onModifiersChanged(optional);
                        }
                        continue;
                    }
                }
                dynamicIndex = p;
                segment = repeat;
                slot = slice.functionalSlots.at(
                        x - pattern.offsetX(repeat), y - pattern.offsetY(repeat), z - pattern.offsetZ(repeat));
            }
            if (id < 0 || !stateChanged && !c.matcher(id).requiresTileNbt()) {
                if (optional != null && host.structureState() == StructureState.FORMED) {
                    host.onModifiersChanged(optional);
                }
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
            net.minecraft.block.state.IBlockState current = world.getBlockState(wx, wy, wz);
            MatchFailure failure = matcher.match(
                    world, wx, wy, wz, current, matcher.requiresTileNbt() ? world.getTileNbt(wx, wy, wz) : null);
            if (failure != null) {
                if (extension != null) {
                    int next = extension.slice.paletteIndexAt(
                            x - extension.offsetX(segment),
                            y - extension.offsetY(segment),
                            z - extension.offsetZ(segment));
                    if (next >= 0
                            && c.matcher(next)
                                            .match(
                                                    world,
                                                    wx,
                                                    wy,
                                                    wz,
                                                    current,
                                                    c.matcher(next).requiresTileNbt()
                                                            ? world.getTileNbt(wx, wy, wz)
                                                            : null)
                                    == null) {
                        refresh(r, r.diagnostic);
                        continue;
                    }
                }
                broken(
                        r,
                        StructureDiagnostic.single(wx, wy, wz, failure, matcher),
                        dynamicIndex < 0 ? new FailedCell(wx, wy, wz, matcher, null) : null);
                if (dynamicIndex >= 0) {
                    refresh(r, r.diagnostic);
                }
            } else {
                if (r.scan != null) {
                    refresh(r, r.diagnostic);
                }
                if (optional != null && slot == null) {
                    host.onModifiersChanged(optional);
                }
                if (stateChanged && matcher.acceptsColorable()) {
                    host.onColorableChanged(wx, wy, wz);
                }
                if (slot != null) {
                    if (dynamicIndex < 0) {
                        host.onFunctionalSlotChanged(slot, wx, wy, wz);
                    } else {
                        host.onDynamicSlotChanged(slot, wx, wy, wz, dynamicIndex, segment);
                    }
                }
            }
        }
    }

    public void requestRefresh(StructureControllerHost<CompiledStructure> host, boolean diagnostic) {
        Registration r = index.registration(host);
        if (r != null) {
            r.failedCell = null;
            r.retryCell = null;
            r.retryHeadFailure = null;
            refresh(r, diagnostic);
        }
    }

    public boolean requestDiagnostic(
            StructureControllerHost<CompiledStructure> host,
            java.util.UUID player,
            java.util.function.Consumer<StructureDiagnostic> result) {
        Registration r = index.registration(host);
        if (r == null || r.missing != null) {
            return false;
        }
        if (r.requests == null) {
            r.requests = new java.util.LinkedHashMap<>();
        }
        r.requests.put(player, Objects.requireNonNull(result));
        if (!r.diagnostic) {
            refresh(r, true);
        }
        return true;
    }

    private void refresh(Registration r, boolean diagnostic) {
        r.scan = null;
        r.retryCell = null;
        r.retryHeadFailure = null;
        r.delay = 1;
        r.backoff = 20;
        r.diagnostic = diagnostic || r.requests != null;
        if (r.missing == null) {
            index.enqueue(r);
        } else {
            r.dirtyWhileSuspended = true;
        }
    }

    void checkAvailability(StructureAccess world, StructureControllerHost<CompiledStructure> host) {
        Registration r = index.registration(host);
        if (r != null) {
            available(world, r);
        }
    }

    public void onChunkUnload(int cx, int cz) {
        StructureControllerHost<CompiledStructure>[] hosts = index.getAtChunk(cx, cz);
        if (hosts == null) {
            return;
        }
        for (StructureControllerHost<CompiledStructure> host : hosts) {
            Registration r = index.registration(host);
            if (r == null) {
                continue;
            }
            long key = WorldStructureIndex.packChunk(cx, cz);
            if (r.required(key)) {
                suspend(r, key);
            } else {
                host.onModifierChunkChanged(cx, cz, false);
            }
        }
    }

    private static void suspend(Registration r, long chunk) {
        boolean first = r.missing == null;
        if (first) {
            r.missing = new LongOpenHashSet();
        }
        r.missing.add(chunk);
        if (r.scan != null || r.retryCell != null || r.queued) {
            r.dirtyWhileSuspended = true;
        }
        r.scan = null;
        r.retryCell = null;
        r.retryHeadFailure = null;
        if (first && r.host.structureState() != StructureState.PARTIAL_UNLOADED) {
            r.host.onPartialUnloaded();
        }
    }

    public void onChunkLoad(StructureAccess world, int cx, int cz) {
        StructureControllerHost<CompiledStructure>[] hosts = index.getAtChunk(cx, cz);
        if (hosts == null || !world.isChunkLoaded(cx, cz)) {
            return;
        }
        long key = WorldStructureIndex.packChunk(cx, cz);
        for (StructureControllerHost<CompiledStructure> host : hosts) {
            Registration r = index.registration(host);
            if (r == null) {
                continue;
            }
            if (!r.required(key)) {
                host.onModifierChunkChanged(cx, cz, true);
                continue;
            }
            if (r.missing == null || !r.missing.remove(key) || !r.missing.isEmpty()) {
                continue;
            }
            if (!available(world, r)) {
                continue;
            }
            r.missing = null;
            host.onChunksRestored();
            if (host.structureState() == StructureState.UNFORMED || r.dirtyWhileSuspended) {
                refresh(r, r.diagnostic);
            }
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

    public int tick(StructureAccess world) {
        int scanned = scan(world);
        return scanned + index.visuals().tick();
    }

    private int scan(StructureAccess world) {
        index.prepareScans();
        if (index.readyCount() == 0) return 0;
        ScanBudget budget = new ScanBudget(maxCellsPerTick, clock);
        while (index.readyCount() > 0 && budget.beginJob(index.readyCount())) {
            Registration r = index.pollReady();
            // Earlier scans can invalidate a queued controller synchronously.
            if (r == null || r.missing != null) continue;
            if (r.delay > 1) {
                index.enqueue(r);
                continue;
            }
            boolean resuming = r.scan != null;
            if (!r.diagnostic && r.failedCell != null && !retry(world, r, budget)) {
                continue;
            }
            if (!resuming && !available(world, r)) {
                continue;
            }
            if (!resuming) {
                r.failedCell = null;
                r.retryCell = null;
                r.retryHeadFailure = null;
                r.scan = new SlicedScanSession(r.host, r.diagnostic);
            }
            SlicedScanSession scan = r.scan;
            scan.advance(world, budget);
            if (r.scan != scan || index.registration(r.host) != r) {
                continue;
            }
            if (scan.missingChunk()) {
                suspend(r, scan.missingKey());
                continue;
            }
            if (!scan.complete()) {
                index.resumeLater(r);
                continue;
            }
            if (resuming && !scan.failed() && !available(world, r)) {
                continue;
            }
            r.scan = null;
            r.diagnostic = false;
            java.util.Map<java.util.UUID, java.util.function.Consumer<StructureDiagnostic>> requests = r.requests;
            r.requests = null;
            if (scan.failed()) {
                broken(r, scan.diagnostic(), scan.failedCell());
            } else {
                r.backoff = 20;
                r.directions = scan.directions();
                r.host.onStructureFormed(scan.repeats(), r.directions);
                r.host.onDiagnosticUpdated(scan.diagnostic());
            }
            if (requests != null) {
                requests.values().forEach(callback -> callback.accept(scan.diagnostic()));
            }
        }
        return budget.used();
    }

    private boolean retry(StructureAccess world, Registration r, ScanBudget budget) {
        FailedCell head = r.failedCell;
        FailedCell cell = r.retryCell != null ? r.retryCell : head;
        while (cell != null) {
            int x = cell.x, y = cell.y, z = cell.z;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                r.retryCell = null;
                r.retryHeadFailure = null;
                suspend(r, WorldStructureIndex.packChunk(x >> 4, z >> 4));
                return false;
            }
            // Every witness in the chain must remain broken to rule out formation. Once any
            // witness passes, the regular scan checks everything in order, including earlier predicates and tile data.
            BlockMatcher matcher = cell.matcher;
            if (!budget.takeCell(matcher.hasPredicate() || matcher.requiresTileNbt())) {
                r.retryCell = cell;
                index.resumeLater(r);
                return false;
            }
            MatchFailure failure = matcher.match(
                    world,
                    x,
                    y,
                    z,
                    world.getBlockState(x, y, z),
                    matcher.requiresTileNbt() ? world.getTileNbt(x, y, z) : null);
            if (index.registration(r.host) != r
                    || r.failedCell != head
                    || r.diagnostic
                    || r.queued
                    || r.missing != null) {
                r.retryCell = null;
                r.retryHeadFailure = null;
                return false;
            }
            if (failure == null) {
                r.retryCell = null;
                r.retryHeadFailure = null;
                return true;
            }
            if (cell == head) r.retryHeadFailure = failure;
            cell = cell.next;
        }
        MatchFailure headFailure = r.retryHeadFailure;
        r.retryCell = null;
        r.retryHeadFailure = null;
        broken(r, StructureDiagnostic.single(head.x, head.y, head.z, headFailure, head.matcher), head);
        return false;
    }

    private void broken(Registration r, StructureDiagnostic diagnostic, FailedCell known) {
        r.scan = null;
        r.retryCell = null;
        r.retryHeadFailure = null;
        r.diagnostic = r.requests != null;
        retryLater(r);
        if (r.host.structureState() == StructureState.FORMED) {
            r.host.onStructureBroken(diagnostic);
        }
        if (index.registration(r.host) != r) {
            return;
        }
        r.failedCell = known != null
                ? known
                : FailedCell.from(r.structure, r.host.originX(), r.host.originY(), r.host.originZ(), diagnostic);
        r.host.onDiagnosticUpdated(diagnostic);
        index.enqueue(r);
    }

    private static void retryLater(Registration r) {
        r.delay = r.diagnostic ? 1 : r.backoff;
        r.backoff = Math.min(160, r.backoff * 2);
    }
}
