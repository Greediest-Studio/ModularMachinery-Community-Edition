package com.shiver.mmceu.runtime;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot.HatchVersions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

public class MachineRuntimeSchedulerTest {
    private static MachineRuntimeScheduler scheduler() {
        return new MachineRuntimeScheduler(3, 128, 1_500_000, () -> 0L);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue("Worker did not reach gate", latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static final class CachedHost extends Host {
        CachedHost(long id, long... shared) {
            super(id, shared);
            demand = true;
        }

        @Override
        public SearchProposal prepareSearch(long tick) {
            return new SearchProposal(captureVersions()) {
                @Override
                public CommitProposal readyResult() {
                    return new CommitProposal(versions, 0, 20, false, false, false);
                }
            };
        }
    }

    @Test
    public void readyResultsStillWaitForBudgetAndRejectStaleVersions() {
        AtomicLong clock = new AtomicLong();
        try (MachineRuntimeScheduler scheduler = new MachineRuntimeScheduler(1, 2, 1, clock::getAndIncrement)) {
            CachedHost a = new CachedHost(1), b = new CachedHost(2);
            scheduler.register(a);
            scheduler.register(b);
            scheduler.tick(1);
            assertEquals(0, scheduler.stats().asyncSubmitted);
            assertEquals(0, a.commits + b.commits);
            scheduler.tick(2);
            assertEquals(1, a.commits);
            assertEquals(0, b.commits);
            b.revisions.set(0, 12);
            scheduler.tick(3);
            assertEquals(0, b.commits);
            assertEquals(1, scheduler.stats().casConflicts);
            scheduler.tick(4);
            scheduler.tick(5);
            assertEquals(1, b.commits);
        }
    }

    @Test
    public void readyResultCannotOvertakeEarlierSharedHatchSearch() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            Host a = new Host(1, 73);
            CachedHost b = new CachedHost(2, 73);
            a.demand = true;
            a.gate = () -> {
                entered.countDown();
                await(release);
            };
            scheduler.register(a);
            scheduler.register(b);
            scheduler.tick(1);
            try {
                await(entered);
                scheduler.tick(2);
                assertEquals(0, b.commits);
            } finally {
                release.countDown();
            }
            scheduler.awaitIdle();
            scheduler.tick(3);
            assertEquals(1, a.commits);
            assertEquals(1, b.commits);
            assertEquals(2, scheduler.stats().asyncSubmitted);
        }
    }

    @Test
    public void sleepingMachinesReceiveNoTicksAndPushesCoalesce() throws Exception {
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            Host idle = new Host(1), scripted = new Host(2);
            scripted.machineEvent = true;
            scheduler.register(idle);
            scheduler.register(scripted);
            for (int i = 1; i <= 1000; i++) {
                scheduler.tick(i);
            }
            assertEquals(0, idle.ticks);
            assertEquals(0, idle.searches);
            assertEquals(1000, scripted.events);
            assertEquals(0, scripted.searches);
            assertEquals(1, scheduler.stats().activeTickCount);
            assertEquals(1, scheduler.stats().sleepingCount);
            idle.demand = true;
            scheduler.notifyWakeup(idle);
            scheduler.notifyWakeup(idle);
            scheduler.tick(1001);
            scheduler.awaitIdle();
            scheduler.tick(1002);
            assertEquals(1, idle.commits);
            assertEquals(1, scheduler.stats().asyncSubmitted);
            assertEquals(1, scheduler.stats().timedWaitCount);
            scripted.machineEvent = false;
            scheduler.notifyWakeup(scripted);
            assertEquals(0, scheduler.stats().activeTickCount);
            scripted.machineEvent = true;
            scripted.enabled = false;
            scheduler.notifyWakeup(scripted);
            scheduler.tick(1003);
            assertEquals(1003, scripted.events);
        }
    }

    @Test
    public void recipeFactoryAndResourceTicksNeverJumpButMachineEventsCanCoexistWithTimers() throws Exception {
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            Host plain = new Host(0),
                    machine = new Host(1),
                    recipe = new Host(2),
                    factory = new Host(3),
                    cost = new Host(4);
            machine.machineEvent = true;
            recipe.recipeEvent = true;
            factory.factoryEvent = true;
            cost.perTick = true;
            for (Host host : new Host[] {plain, machine, recipe, factory, cost}) {
                host.demand = true;
                scheduler.register(host);
            }
            scheduler.tick(1);
            scheduler.awaitIdle();
            scheduler.tick(2);
            assertEquals(5, scheduler.stats().committedCount);
            assertEquals(1, scheduler.stats().timedWaitCount);
            assertEquals(4, scheduler.stats().activeTickCount);
            for (int i = 3; i <= 6; i++) {
                scheduler.tick(i);
            }
            assertEquals(0, plain.completions + machine.completions);
            scheduler.tick(7);
            assertEquals(7, plain.finish);
            assertEquals(7, machine.finish);
            assertEquals(0, plain.ticks);
            assertEquals(0, machine.recipeTicks);
            assertEquals(7, machine.events);
            for (Host host : new Host[] {recipe, factory, cost}) {
                assertEquals(5, host.recipeTicks);
                assertEquals(0, host.completions);
            }
            assertEquals(4, scheduler.stats().sleepingCount);
            assertEquals(1, scheduler.stats().activeTickCount);
            assertEquals(0, scheduler.stats().timedWaitCount);
        }
    }

    @Test
    public void unregisterDuringEventDoesNotSkipTheSwappedPeer() {
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            Host first = new Host(1), last = new Host(3);
            Host middle = new Host(2) {
                @Override
                public boolean tickActive(long tick) {
                    scheduler.unregister(first);
                    return super.tickActive(tick);
                }
            };
            for (Host host : new Host[] {first, middle, last}) {
                host.machineEvent = true;
                scheduler.register(host);
            }
            scheduler.tick(1);
            scheduler.tick(2);
            assertEquals(1, first.events);
            assertEquals(2, middle.events);
            assertEquals(2, last.events);
            assertEquals(2, scheduler.stats().activeTickCount);
        }
    }

    @Test
    public void twoTimedSlotsOnOneHostCompleteIndependently() throws Exception {
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            List<Integer> slots = new ArrayList<>();
            Host host = new Host(1) {
                @Override
                public void onTimedSlotComplete(int index, long tick) {
                    slots.add(index);
                    super.onTimedSlotComplete(index, tick);
                }
            };
            host.demand = true;
            scheduler.register(host);
            scheduler.tick(1);
            scheduler.awaitIdle();
            scheduler.tick(2);
            host.slot = 1;
            host.duration = 1;
            host.demand = true;
            scheduler.notifyWakeup(host);
            scheduler.tick(3);
            scheduler.awaitIdle();
            scheduler.tick(4);
            scheduler.tick(5);
            assertEquals(Arrays.asList(1), slots);
            assertEquals(1, scheduler.stats().timedWaitCount);
            scheduler.tick(7);
            assertEquals(Arrays.asList(1, 0), slots);
            assertEquals(1, scheduler.stats().sleepingCount);
        }
    }

    @Test
    public void frozenVectorRejectsChangesEvenWhenRevisionIsRestored() {
        long[] input = {0, 3, 5};
        HatchVersions hatches = new HatchVersions(input);
        SearchVersionSnapshot snapshot = new SearchVersionSnapshot(hatches, 1, 2, 3, 4);
        input[1] = 0;
        snapshot.hatchRevisions()[1] = 7;
        assertEquals(3, snapshot.hatchRevision(1));
        assertTrue(snapshot.matches(hatches, 1, 2, 3, 4));
        hatches.set(1, 8);
        hatches.set(1, 3);
        new SearchVersionSnapshot(hatches, 1, 2, 3, 4);
        assertFalse(snapshot.matches(hatches, 1, 2, 3, 4));
    }

    @Test(timeout = 20000)
    public void allFiveRacingChangesAreRejectedAndSearchedAgainInTheCommitTick() throws Exception {
        for (int axis = 0; axis < 5; axis++) {
            try (MachineRuntimeScheduler scheduler = scheduler()) {
                Host host = new Host(1);
                host.demand = true;
                CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
                host.gate = () -> {
                    assertNotSame(host.owner, Thread.currentThread());
                    entered.countDown();
                    await(release);
                };
                scheduler.register(host);
                scheduler.tick(1);
                await(entered);
                switch (axis) {
                    case 0:
                        host.revisions.set(2, 77);
                        break;
                    case 1:
                        host.mode++;
                        break;
                    case 2:
                        host.structure++;
                        break;
                    case 3:
                        host.modifier++;
                        break;
                    case 4:
                        host.registry++;
                        break;
                    default:
                        throw new AssertionError();
                }
                release.countDown();
                scheduler.awaitIdle();
                scheduler.tick(2);
                assertEquals(1, scheduler.stats().casConflicts);
                assertEquals(0, host.commits);
                assertEquals(2, host.searches);
                scheduler.awaitIdle();
                scheduler.tick(3);
                assertEquals(2, host.searches);
                assertEquals(1, host.commits);
                assertEquals(0, scheduler.searchErrors());
            }
        }
    }

    @Test(timeout = 10000)
    public void sharedHatchSearchesRunInOrderWhileAnIndependentMachineRunsInParallel() throws Exception {
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            Host first = new Host(1, 42), second = new Host(2, 42), independent = new Host(3, 99);
            CountDownLatch entered = new CountDownLatch(1), overlap = new CountDownLatch(1);
            List<Integer> order = new ArrayList<>();
            first.gate = () -> {
                order.add(1);
                entered.countDown();
                await(overlap);
                order.add(2);
            };
            second.gate = () -> order.add(3);
            independent.gate = () -> {
                await(entered);
                overlap.countDown();
            };
            for (Host machine : new Host[] {first, second, independent}) {
                machine.demand = true;
                scheduler.register(machine);
            }
            scheduler.tick(1);
            scheduler.awaitIdle();
            assertEquals(0, scheduler.searchErrors());
            assertEquals(Arrays.asList(1, 2, 3), order);
            scheduler.tick(2);
            assertEquals(3, scheduler.stats().committedCount);
        }
    }

    @Test
    public void physicalHatchWithOneItemCannotBeDebitedTwice() throws Exception {
        AtomicInteger stock = new AtomicInteger(1);
        HatchVersions shared = new HatchVersions(0);
        class ConsumerHost extends Host {
            ConsumerHost(long id) {
                super(id, 77);
                revisions = shared;
                demand = true;
            }

            @Override
            public Callable<CommitProposal> buildAsyncSearch(SearchProposal input) {
                return stock.get() == 0 ? () -> null : super.buildAsyncSearch(input);
            }

            @Override
            public boolean commitProposal(CommitProposal proposal, long tick) {
                assertEquals(1, stock.getAndDecrement());
                revisions.set(0, 1);
                return super.commitProposal(proposal, tick);
            }
        }
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            Host a = new ConsumerHost(1), b = new ConsumerHost(2);
            scheduler.register(a);
            scheduler.register(b);
            scheduler.tick(1);
            scheduler.awaitIdle();
            scheduler.tick(2);
            assertEquals(1, scheduler.stats().casConflicts);
            scheduler.tick(3);
            scheduler.awaitIdle();
            scheduler.tick(4);
            assertEquals(1, a.commits);
            assertEquals(0, b.commits);
            assertEquals(2, b.searches);
            assertEquals(0, stock.get());
            assertEquals(1, scheduler.stats().committedCount);
            assertEquals(3, scheduler.stats().asyncSubmitted);
        }
    }

    @Test(timeout = 10000)
    public void independentBurstReleasesEveryReservationEvenAfterWorkerFailure() throws Exception {
        try (var scheduler = new MachineRuntimeScheduler(3, 16, Long.MAX_VALUE, () -> 0L)) {
            Host[] machines = new Host[16];
            for (int i = 0; i < machines.length; i++) {
                Host host = machines[i] = new Host(i);
                host.demand = true;
                scheduler.register(host);
            }
            machines[7].gate = () -> {
                throw new IllegalStateException("failed search");
            };
            scheduler.tick(1);
            scheduler.awaitIdle();
            scheduler.tick(2);
            assertEquals(1, scheduler.searchErrors());
            assertEquals(15, scheduler.stats().committedCount);
            assertEquals(0, machines[7].commits);
            machines[7].gate = () -> {};
            scheduler.notifyWakeup(machines[7]);
            scheduler.tick(3);
            scheduler.awaitIdle();
            scheduler.tick(4);
            assertEquals(1, machines[7].commits);
        }
    }

    @Test
    public void boundedSubmissionsDeferWithoutDroppingResultsOrStarvingWaiters() throws Exception {
        AtomicLong clock = new AtomicLong();
        try (MachineRuntimeScheduler scheduler = new MachineRuntimeScheduler(2, 2, 10, () -> clock.getAndAdd(10))) {
            for (int i = 0; i < 6; i++) {
                Host host = new Host(i);
                host.demand = true;
                host.duration = 500;
                scheduler.register(host);
            }
            scheduler.tick(1);
            assertEquals(2, scheduler.stats().asyncSubmitted);
            for (int i = 2; i <= 7; i++) {
                scheduler.awaitIdle();
                scheduler.tick(i);
                assertEquals(i - 1, scheduler.stats().committedCount);
            }
            assertTrue(scheduler.stats().deferredCommits > 0);
            assertEquals(6, scheduler.stats().timedWaitCount);
        }
    }

    @Test
    public void simultaneousFinishesRespectBudgetAndUnregisterInvalidatesDeferredCallback() throws Exception {
        AtomicLong clock = new AtomicLong();
        try (MachineRuntimeScheduler scheduler = new MachineRuntimeScheduler(1, 3, 10, () -> clock.getAndAdd(10))) {
            Host a = new Host(1), b = new Host(2), c = new Host(3);
            for (Host host : new Host[] {a, b, c}) {
                host.demand = true;
                host.duration = 7 - host.id;
                scheduler.register(host);
            }
            scheduler.tick(1);
            scheduler.awaitIdle();
            for (int tick = 2; tick <= 7; tick++) {
                scheduler.tick(tick);
            }
            assertEquals(3, scheduler.stats().timedWaitCount);
            scheduler.tick(8);
            assertEquals(8, a.finish);
            assertEquals(0, b.completions + c.completions);
            scheduler.unregister(c);
            scheduler.tick(9);
            scheduler.tick(10);
            assertEquals(9, b.finish);
            assertEquals(0, c.completions);
            assertEquals(0, scheduler.stats().timedWaitCount);
        }
    }

    @Test(timeout = 10000)
    public void mergingGroupsWaitsOnlyForTheAffectedInFlightSearches() throws Exception {
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            Host a = new Host(1, 7), b = new Host(2, 8), independent = new Host(3, 9);
            CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
            a.gate = () -> {
                entered.countDown();
                await(release);
            };
            a.demand = true;
            scheduler.register(a);
            scheduler.register(b);
            scheduler.register(independent);
            scheduler.tick(1);
            await(entered);
            b.hatches = new long[] {7};
            b.demand = independent.demand = true;
            scheduler.notifyTopologyChanged(b);
            scheduler.notifyWakeup(independent);
            scheduler.tick(2);
            assertEquals(0, b.searches);
            assertEquals(1, independent.searches);
            release.countDown();
            scheduler.awaitIdle();
            scheduler.tick(3);
            scheduler.tick(4);
            scheduler.awaitIdle();
            scheduler.tick(5);
            assertEquals(1, b.commits);
            assertEquals(0, scheduler.searchErrors());
        }
    }

    @Test
    public void pauseResumeCancelAndUnregisterDoNotLeakTimedCallbacks() throws Exception {
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            Host host = new Host(1), removed = new Host(2), cancelled = new Host(3);
            for (Host machine : new Host[] {host, removed, cancelled}) {
                machine.demand = true;
                scheduler.register(machine);
            }
            scheduler.tick(1);
            scheduler.awaitIdle();
            scheduler.tick(2);
            scheduler.tick(3);
            scheduler.unregister(removed);
            scheduler.cancelTimedSlot(cancelled, 0);
            host.enabled = false;
            scheduler.notifyWakeup(host);
            scheduler.tick(100);
            assertEquals(0, host.completions);
            host.enabled = true;
            scheduler.notifyWakeup(host);
            scheduler.tick(103);
            assertEquals(0, host.completions);
            scheduler.tick(104);
            assertEquals(104, host.finish);
            assertEquals(0, removed.completions + cancelled.completions);
            assertEquals(2, scheduler.stats().sleepingCount);
        }
    }

    @Test
    public void obsoleteResultsCannotCommitAfterReplacementOrModeWakeup() throws Exception {
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            Host old = new Host(1), changing = new Host(2);
            old.demand = changing.demand = true;
            scheduler.register(old);
            scheduler.register(changing);
            scheduler.tick(1);
            scheduler.awaitIdle();
            scheduler.unregister(old);
            scheduler.register(new Host(1));
            changing.mode++;
            scheduler.notifyWakeup(changing);
            scheduler.tick(2);
            assertEquals(0, old.commits + changing.commits);
            scheduler.awaitIdle();
            scheduler.tick(3);
            assertEquals(1, changing.commits);
            assertEquals(0, old.commits);
        }
    }

    @Test
    public void timedAndActiveCompletionsDispatchInTheSameTick() throws Exception {
        try (MachineRuntimeScheduler scheduler = scheduler()) {
            Host timed = new Host(1) {
                @Override
                public void onTimedSlotComplete(int index, long tick) {
                    super.onTimedSlotComplete(index, tick);
                    demand = true;
                }
            };
            Host active = new Host(2) {
                @Override
                public boolean tickActive(long tick) {
                    demand = true;
                    return false;
                }
            };
            scheduler.register(timed);
            scheduler.register(active);
            scheduler.restoreSlots(timed, false, 0, 2);
            scheduler.tick(1);
            scheduler.restoreSlots(active, true, -1, 0);
            scheduler.tick(2);
            assertEquals(1, timed.completions);
            assertEquals(1, timed.searches);
            assertEquals(1, active.searches);
            assertEquals(0, timed.commits + active.commits);
            scheduler.awaitIdle();
            scheduler.tick(3);
            assertEquals(2, timed.commits + active.commits);
        }
    }
}
