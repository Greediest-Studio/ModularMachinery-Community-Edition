package com.shiver.mmceu.assembly;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/** One manager per server world. All players share one deadline and one visited-cell budget. */
public final class AssemblyManager {
    private final ArrayDeque<AssemblySession> queue = new ArrayDeque<>();
    private final Map<UUID, AssemblySession> active = new HashMap<>();
    private final int maxBlocksPerTick;
    private final long maxNanosPerTick;
    private final LongSupplier clock;

    public AssemblyManager() { this(com.shiver.mmceu.core.config.MMCEUConfig.current.runtime.assemblyBlocksPerTick, 1_000_000L); }
    public AssemblyManager(int maxBlocksPerTick, long maxNanosPerTick) {
        this(maxBlocksPerTick, maxNanosPerTick, System::nanoTime);
    }

    AssemblyManager(int blocks, long nanos, LongSupplier clock) {
        if (blocks < 1 || nanos < 1) throw new IllegalArgumentException("Budgets must be positive");
        maxBlocksPerTick = blocks;
        maxNanosPerTick = nanos;
        this.clock = clock;
    }

    public void start(AssemblySession session) {
        if (session.status() != AssemblySession.Status.RUNNING && session.status() != AssemblySession.Status.COMPLETED) {
            throw new IllegalArgumentException("Stopped session");
        }
        if (active.get(session.playerId) == session) return;
        cancel(session.playerId);
        if (session.remaining() == 0) return;
        active.put(session.playerId, session);
        queue.addLast(session);
    }

    public void cancel(UUID playerId) {
        AssemblySession session = active.remove(playerId);
        if (session != null) {
            session.cancel();
            queue.remove(session);
        }
    }

    public int activeCount() { return active.size(); }

    public TickSummary tickAll(AssemblyWorldAccess world) {
        long start = clock.getAsLong();
        int visited = 0, changed = 0, finished = 0;
        long now = start, longest = 0;
        while (!queue.isEmpty() && visited < maxBlocksPerTick) {
            // A world edit is indivisible. Reserve the longest observed step before starting another.
            if (clock.getAsLong() - start >= maxNanosPerTick - longest) break;
            AssemblySession session = queue.removeFirst();
            int before = session.changed();
            try {
                session.step(world);
            } catch (RuntimeException failure) {
                active.remove(session.playerId, session);
                session.cancel();
                throw failure;
            }
            visited++;
            changed += session.changed() - before;
            if (session.status() == AssemblySession.Status.RUNNING) queue.addLast(session);
            else {
                active.remove(session.playerId, session);
                finished++;
            }
            long end = clock.getAsLong();
            longest = Math.max(longest, end - now);
            now = end;
        }
        return new TickSummary(visited, changed, finished, active.size(), clock.getAsLong() - start);
    }

    public static final class TickSummary {
        public final int visited, changed, finished, active;
        public final long elapsedNanos;

        private TickSummary(int visited, int changed, int finished, int active, long elapsedNanos) {
            this.visited = visited;
            this.changed = changed;
            this.finished = finished;
            this.active = active;
            this.elapsedNanos = elapsedNanos;
        }
    }
}
