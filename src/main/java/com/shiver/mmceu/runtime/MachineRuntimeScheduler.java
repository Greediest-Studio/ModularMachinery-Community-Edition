package com.shiver.mmceu.runtime;

import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.machine.ScheduledMachine;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public final class MachineRuntimeScheduler implements AutoCloseable {
    private final Thread owner = Thread.currentThread();
    private final Long2ObjectOpenHashMap<Entry> registered = new Long2ObjectOpenHashMap<>();
    private final SharedHatchGroupResolver groups = new SharedHatchGroupResolver();
    private final HashedTimingWheel wheel;
    private final Consumer<HashedTimingWheel.TimerEntry> onExpiry = this::expire;
    private final ArrayDeque<Entry> wakeups = new ArrayDeque<>();
    private final MainThreadCommitBudget commits;
    private final AsyncWorkerPool workers;
    private final int capacity;
    private final long budgetNanos;
    private Entry[] active = new Entry[16];
    private Entry[] frame = new Entry[16];
    private int activeCount, waitingCount, outstanding;
    private long tick, submitted, conflicts, committed, deferred;
    private boolean started, closed;

    public MachineRuntimeScheduler(int workerCount) {
        this(workerCount, 1024, MainThreadCommitBudget.DEFAULT_NANOS, System::nanoTime);
    }

    public MachineRuntimeScheduler(int workerCount, int capacity, long budgetNanos, LongSupplier clock) {
        this(workerCount, capacity, budgetNanos, clock, 0);
    }

    public MachineRuntimeScheduler(
            int workerCount, int capacity, long budgetNanos, LongSupplier clock, long initialTick) {
        tick = initialTick;
        wheel = new HashedTimingWheel(tick);
        this.capacity = capacity;
        this.budgetNanos = budgetNanos;
        commits = new MainThreadCommitBudget(capacity, clock);
        workers = new AsyncWorkerPool(workerCount);
    }

    private static final class Entry {
        final ScheduledMachine machine;
        final AsyncWorkerPool.Generation token = new AsyncWorkerPool.Generation();
        final Int2ObjectOpenHashMap<Timer> timers = new Int2ObjectOpenHashMap<>();
        int index = -1;
        boolean queued, removed, activeSlots, waiting, paused;

        Entry(ScheduledMachine machine) {
            this.machine = machine;
        }
    }

    private final class Timer extends HashedTimingWheel.TimerEntry implements MainThreadCommitBudget.CommitTask {
        final Entry entry;
        final int slot;
        long remaining;
        boolean queued;

        Timer(Entry entry, int slot) {
            this.entry = entry;
            this.slot = slot;
        }

        @Override
        public void commit() {
            outstanding--;
            queued = false;
            if (entry.removed || entry.timers.get(slot) != this || entry.paused) {
                return;
            }
            if (!entry.machine.canRun()) {
                wake(entry);
                return;
            }
            entry.timers.remove(slot);
            entry.machine.onTimedSlotComplete(slot, tick);
            if (!entry.removed) {
                wake(entry);
            }
        }
    }

    private void checkOwnerThread() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Controller thread required");
        }
    }

    private void checkOwner() {
        checkOwnerThread();
        if (closed) {
            throw new IllegalStateException("Scheduler closed");
        }
    }

    public void register(ScheduledMachine machine) {
        checkOwner();
        groups.register(machine);
        Entry entry = new Entry(machine);
        registered.put(machine.schedulerId(), entry);
        wake(entry);
    }

    public void unregister(ScheduledMachine machine) {
        if (closed) {
            return;
        }
        checkOwner();
        Entry entry = registered.get(machine.schedulerId());
        if (entry == null || entry.machine != machine) {
            return;
        }
        registered.remove(machine.schedulerId());
        groups.unregister(machine);
        entry.removed = true;
        entry.token.next();
        if (entry.queued) {
            wakeups.remove(entry);
        }
        for (Timer timer : entry.timers.values()) {
            wheel.cancel(timer);
        }
        entry.timers.clear();
        refresh(entry);
    }

    public void notifyWakeup(ScheduledMachine machine) {
        notifyChange(machine, false);
    }

    public void notifyTopologyChanged(ScheduledMachine machine) {
        notifyChange(machine, true);
    }

    private void notifyChange(ScheduledMachine machine, boolean topologyChanged) {
        checkOwnerThread();
        // World unload can disconnect AE2 grids after server stopping closed the scheduler,
        // while hatches are still subscribed. No further tick can consume these notifications.
        if (closed) {
            return;
        }
        if (topologyChanged) {
            groups.topologyChanged();
        }
        Entry entry = registered.get(machine.schedulerId());
        if (entry != null && entry.machine == machine) {
            wake(entry);
        }
    }

    public long currentTick() {
        return tick;
    }

    public void restoreSlots(ScheduledMachine machine, boolean activeSlots, int slot, long remaining) {
        checkOwner();
        Entry entry = registered.get(machine.schedulerId());
        if (entry == null || entry.machine != machine) {
            throw new IllegalArgumentException("Unknown controller");
        }
        entry.activeSlots = activeSlots;
        if (slot >= 0 && !entry.timers.containsKey(slot)) {
            Timer timer = new Timer(entry, slot);
            timer.remaining = Math.max(1, remaining);
            if (!entry.paused) {
                wheel.schedule(Math.addExact(tick, timer.remaining), timer);
            }
            entry.timers.put(slot, timer);
        }
        refresh(entry);
    }

    public void cancelTimedSlot(ScheduledMachine machine, int slot) {
        checkOwner();
        Entry entry = registered.get(machine.schedulerId());
        if (entry == null || entry.machine != machine) {
            return;
        }
        Timer timer = entry.timers.remove(slot);
        if (timer != null) {
            wheel.cancel(timer);
        }
        refresh(entry);
    }

    private void wake(Entry entry) {
        entry.token.next();
        boolean canRun = entry.machine.canRun();
        boolean paused = !canRun || entry.machine.progressPaused();
        if (paused != entry.paused) {
            entry.paused = paused;
            for (Timer timer : entry.timers.values()) {
                if (paused) {
                    timer.remaining = Math.max(1, timer.targetTick() - tick);
                    wheel.cancel(timer);
                } else if (!timer.queued) {
                    wheel.schedule(Math.addExact(tick, timer.remaining), timer);
                }
            }
        }
        refresh(entry);
        if (!entry.queued && canRun) {
            entry.queued = true;
            wakeups.addLast(entry);
        }
    }

    private void refresh(Entry entry) {
        boolean run = !entry.removed && (entry.machine.hasMachineTickEvent() || (entry.activeSlots && !entry.paused));
        if (run && entry.index < 0) {
            if (activeCount == active.length) {
                active = Arrays.copyOf(active, activeCount * 2);
                frame = Arrays.copyOf(frame, active.length);
            }
            entry.index = activeCount;
            active[activeCount++] = entry;
        } else if (!run && entry.index >= 0) {
            Entry last = active[--activeCount];
            active[entry.index] = last;
            last.index = entry.index;
            active[activeCount] = null;
            entry.index = -1;
        }
        boolean waiting = !run && !entry.paused && !entry.removed && !entry.timers.isEmpty();
        if (entry.waiting != waiting) {
            waitingCount += waiting ? 1 : -1;
            entry.waiting = waiting;
        }
    }

    public void tick(long currentTick) {
        checkOwner();
        if (started && currentTick <= tick) {
            throw new IllegalArgumentException("Expected a new tick");
        }
        started = true;
        tick = currentTick;
        wheel.advanceTo(currentTick, onExpiry);
        int ready = commits.pendingCount();
        int count = activeCount;
        if (count > 0) {
            System.arraycopy(active, 0, frame, 0, count);
        }
        deferred += ready - commits.drainWithinBudget(budgetNanos, ready);
        for (int i = 0; i < count; i++) {
            Entry entry = frame[i];
            frame[i] = null;
            if (entry.index < 0) {
                continue;
            }
            boolean hadActive = entry.activeSlots;
            entry.activeSlots = entry.machine.tickActive(tick);
            if (!entry.removed) {
                if (hadActive && !entry.activeSlots) {
                    wake(entry);
                } else {
                    refresh(entry);
                }
            }
        }
        // Include wakeups from commits and active slots, but do not spin on jobs requeued by dispatch.
        int limit = wakeups.size();
        int available = Math.min(limit, capacity - outstanding);
        Runnable[] independent = available >= 8 ? new Runnable[available] : null;
        int countJobs = 0;
        try {
            while (limit-- > 0 && outstanding < capacity && !wakeups.isEmpty()) {
                Entry entry = wakeups.removeFirst();
                entry.queued = false;
                SearchJob job = dispatch(entry, independent != null);
                if (job != null) independent[countJobs++] = job;
            }
        } finally {
            if (countJobs > 0) workers.submitIndependent(independent, countJobs);
        }
    }

    private void expire(HashedTimingWheel.TimerEntry node) {
        Timer timer = (Timer) node;
        if (outstanding == capacity) {
            wheel.schedule(Math.addExact(tick, 1), timer);
            deferred++;
            return;
        }
        if (!commits.submit(timer)) {
            throw new IllegalStateException("Missing timer reservation");
        }
        timer.queued = true;
        outstanding++;
    }

    private SearchJob dispatch(Entry entry, boolean batch) {
        ScheduledMachine machine = entry.machine;
        if (!machine.canRun() || !machine.needsRecipeSearch()) {
            return null;
        }
        if (!groups.ready(machine)) {
            entry.queued = true;
            wakeups.addLast(entry);
            return null;
        }
        SearchProposal input = machine.prepareSearch(tick);
        if (input == null) {
            return null;
        }
        AsyncWorkerPool.SerialQueue queue = groups.serialQueue(machine.schedulerId());
        // A cached search has no worker computation. Shared groups retain FIFO ordering.
        CommitProposal ready = queue == null ? input.readyResult() : null;
        SearchJob job = new SearchJob(entry, input.versions, ready == null ? machine.buildAsyncSearch(input) : null);
        outstanding++;
        groups.submitted(machine);
        if (ready != null) {
            job.result = ready;
            job.publish();
            return null;
        }
        submitted++;
        if (batch && queue == null) return job;
        workers.submit(entry.token, job.generation, queue, job::search, job::publish);
        return null;
    }

    private final class SearchJob implements Runnable, MainThreadCommitBudget.CommitTask {
        private final Entry entry;
        private final long generation;
        private final SearchVersionSnapshot versions;
        private final Callable<CommitProposal> search;
        private CommitProposal result;

        SearchJob(Entry entry, SearchVersionSnapshot versions, Callable<CommitProposal> search) {
            this.entry = entry;
            this.generation = entry.token.next();
            this.versions = versions;
            this.search = search;
        }

        @Override
        public void run() {
            try {
                if (entry.token.valid(generation)) search();
            } finally {
                // Every reservation, including cancellation and failure, must reach commit().
                publish();
            }
        }

        private void search() {
            try {
                result = search.call();
            } catch (Exception failure) {
                throw new IllegalStateException("Recipe search failed", failure);
            }
        }

        void publish() {
            if (!commits.submit(this)) {
                throw new IllegalStateException("Missing commit reservation");
            }
        }

        @Override
        public void commit() {
            outstanding--;
            groups.finished(entry.machine);
            if (!entry.removed && versions.registrySnapshotVersion != entry.machine.registrySnapshotVersion()) {
                conflicts++;
                if (entry.token.valid(generation)) {
                    wake(entry);
                }
                return;
            }
            if (!entry.token.valid(generation) || result == null) {
                return;
            }
            ScheduledMachine machine = entry.machine;
            if (result.versions != versions || !machine.matches(versions)) {
                conflicts++;
                wake(entry);
                return;
            }
            if (!machine.canRun() || entry.timers.containsKey(result.slotIndex)) {
                return;
            }
            int requestedSlot = result.slotIndex;
            result = machine.resolveProposal(result);
            if (result == null || entry.removed) {
                return;
            }
            if (result.versions != versions
                    || result.slotIndex != requestedSlot
                    || !entry.token.valid(generation)
                    || !machine.canRun()
                    || !machine.matches(versions)) {
                conflicts++;
                wake(entry);
                return;
            }
            long finish = 0;
            if (result.timedWait()) {
                HashedTimingWheel.rounds(result.durationTicks);
                finish = Math.addExact(tick, result.durationTicks);
            }
            if (!machine.commitProposal(result, tick)) {
                if (!entry.removed && machine.needsRecipeSearch()) {
                    wake(entry);
                }
                return;
            }
            committed++;
            if (entry.removed) {
                return;
            }
            if (result.timedWait() && !entry.timers.containsKey(result.slotIndex)) {
                Timer timer = new Timer(entry, result.slotIndex);
                entry.timers.put(timer.slot, timer);
                if (entry.paused) {
                    timer.remaining = result.durationTicks;
                } else {
                    wheel.schedule(finish, timer);
                }
            } else if (!result.timedWait()) {
                entry.activeSlots = true;
            }
            refresh(entry);
            if (machine.needsRecipeSearch()) {
                wake(entry);
            }
        }
    }

    public void awaitIdle() throws InterruptedException {
        workers.awaitIdle();
    }

    public long searchErrors() {
        return workers.errorCount();
    }

    public Stats stats() {
        checkOwner();
        return new Stats(
                registered.size() - waitingCount - activeCount,
                waitingCount,
                activeCount,
                submitted,
                conflicts,
                committed,
                deferred);
    }

    public static final class Stats {
        public final int sleepingCount, timedWaitCount, activeTickCount;
        public final long asyncSubmitted, casConflicts, committedCount, deferredCommits;

        Stats(int sleep, int waiting, int active, long submitted, long conflicts, long commits, long deferred) {
            sleepingCount = sleep;
            timedWaitCount = waiting;
            activeTickCount = active;
            asyncSubmitted = submitted;
            casConflicts = conflicts;
            committedCount = commits;
            deferredCommits = deferred;
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        checkOwner();
        for (Entry entry : registered.values()) {
            entry.token.next();
        }
        closed = true;
        workers.shutdown();
    }
}
