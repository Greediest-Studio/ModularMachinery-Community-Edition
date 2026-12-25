package com.shiver.mmceu.benchmark;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;
import com.shiver.mmceu.hatch.storage.HybridMultiStorage;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.ControllerFixture.Driver;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.runtime.MachineRuntimeScheduler.Stats;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.init.Bootstrap;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class LargeScaleRuntimeBenchmarkTest {
    private static final int SLEEP = 200, ACTIVE_FROM = 350, COUNT = 500, TICKS = 10000;

    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void isolatedActiveTickWithTwoRealDebits() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            Driver d = new Driver();
            d.duration = 100000;
            d.automatic = d.cost = true;
            TileController tile = f.attach(0, d);
            HybridMultiStorage storage = f.hatches[0].storage;
            storage.getEnergy().setEnergyLong(150000);
            storage.getFluids().fill(new FluidStack(FluidRegistry.WATER, 80000), true);
            f.form();
            advance(f, 1);
            f.scheduler.awaitIdle();
            advance(f, 2);
            BenchmarkHarness.run("active FE+fluid", 20000, 10000, () -> advance(f, f.scheduler.currentTick() + 1));
            assertEquals(30000, tile.metrics().activeCalls());
            assertEquals(60000, storage.getEnergy().getEnergyLong());
            assertEquals(20000, storage.getFluids().getTankDirect(0).amount);
        }
    }

    @Test
    public void fiveHundredControllersOnTheServerThread() throws Exception {
        try (ControllerFixture f = new ControllerFixture(COUNT, 1, 64)) {
            TileController[] tiles = new TileController[COUNT];
            Driver[] drivers = new Driver[COUNT];
            Set<Thread> workers = ConcurrentHashMap.newKeySet();
            for (int i = 0; i < COUNT; i++) {
                Driver d = drivers[i] = new Driver();
                d.automatic = i >= SLEEP;
                d.cost = i >= ACTIVE_FROM;
                d.duration = d.cost ? 100000 : 160 + i - SLEEP;
                d.gate = () -> workers.add(Thread.currentThread());
                tiles[i] = f.attach(i, d);
                if (d.cost) {
                    HybridMultiStorage storage = f.hatches[i].storage;
                    storage.getEnergy().setEnergyLong(150000);
                    assertEquals(80000, storage.getFluids().fill(new FluidStack(FluidRegistry.WATER, 80000), true));
                }
            }
            f.form();
            assertEquals(COUNT, f.index.size());
            for (TileController tile : tiles) {
                CompiledStructure structure = tile.structure().compiledStructure();
                assertEquals(64, structure.maxX - structure.minX + 1);
                assertEquals(64, structure.maxY - structure.minY + 1);
                assertEquals(64, structure.maxZ - structure.minZ + 1);
                assertEquals(1, tile.sharedHatchIds().length);
            }
            long tick = 0;
            do {
                advance(f, ++tick);
                f.scheduler.awaitIdle();
                assertTrue("startup did not converge", tick < 150);
            } while (f.scheduler.stats().committedCount < COUNT - SLEEP);
            for (Driver d : drivers) {
                d.gate = () -> {};
            }
            for (int n = 0; n < 3000; n++) {
                advance(f, ++tick);
            }
            for (int n = 0; n < 512 && f.scheduler.stats().timedWaitCount != 150; n++) {
                f.scheduler.awaitIdle();
                advance(f, ++tick);
            }
            Stats initial = f.scheduler.stats();
            assertEquals(SLEEP, initial.sleepingCount);
            assertEquals(150, initial.timedWaitCount);
            assertEquals(150, initial.activeTickCount);
            long[] energy = new long[COUNT], calls = new long[COUNT], marks = new long[COUNT];
            int[] fluid = new int[COUNT], completed = new int[COUNT], started = new int[COUNT];
            for (int i = 0; i < COUNT; i++) {
                TileController tile = tiles[i];
                assertEquals(
                        i < SLEEP
                                ? MachineState.SLEEP
                                : i < ACTIVE_FROM ? MachineState.TIMED_WAIT : MachineState.ACTIVE_TICK,
                        tile.state());
                tile.sync().poll(tile, tick, 1, false);
                marks[i] = tile.sync().marks();
                calls[i] = tile.metrics().activeCalls();
                started[i] = drivers[i].starts;
                completed[i] = drivers[i].finishes;
                if (i >= ACTIVE_FROM) {
                    HybridMultiStorage storage = f.hatches[i].storage;
                    energy[i] = storage.getEnergy().getEnergyLong();
                    fluid[i] = storage.getFluids().getTankDirect(0).amount;
                }
            }
            RollingMicrosWindow samples = new RollingMicrosWindow(TICKS);
            int steadyPackets = 0, transitions = 0;
            for (int n = 0; n < TICKS; n++) {
                long begin = System.nanoTime();
                advance(f, ++tick);
                for (int i = 0; i < COUNT; i++) {
                    if (tiles[i].sync().poll(tiles[i], tick, 1, false) != null) {
                        if (i < SLEEP || i >= ACTIVE_FROM) {
                            steadyPackets++;
                        } else {
                            transitions++;
                        }
                    }
                }
                samples.recordNanos(System.nanoTime() - begin);
            }
            Stats end = f.scheduler.stats();
            RollingMicrosWindow.Snapshot s = samples.snapshot();
            long sleepCalls = 0, debits = 0, fe = 0, mb = 0, finishes = 0, restarts = 0;
            for (int i = 0; i < COUNT; i++) {
                TileController tile = tiles[i];
                long activeCalls = tile.metrics().activeCalls() - calls[i];
                if (i >= SLEEP && i < ACTIVE_FROM) {
                    assertEquals(0, activeCalls);
                    assertTrue(drivers[i].finishes > completed[i]);
                    assertTrue(drivers[i].starts > started[i]);
                    finishes += drivers[i].finishes - completed[i];
                    restarts += drivers[i].starts - started[i];
                    continue;
                }
                assertEquals(marks[i], tile.sync().marks());
                if (i < SLEEP) {
                    sleepCalls += activeCalls;
                    continue;
                }
                HybridMultiStorage storage = f.hatches[i].storage;
                long used = energy[i] - storage.getEnergy().getEnergyLong();
                int drained = fluid[i] - storage.getFluids().getTankDirect(0).amount;
                assertEquals(TICKS, activeCalls);
                assertEquals(TICKS * 3L, used);
                assertEquals(TICKS * 2, drained);
                debits += activeCalls;
                fe += used;
                mb += drained;
            }
            f.scheduler.awaitIdle();
            assertFalse(workers.isEmpty());
            CountDownLatch delay = new CountDownLatch(1);
            for (Thread worker : workers) {
                for (int n = 0; n < 100 && worker.getState() != Thread.State.WAITING; n++) {
                    delay.await(2, TimeUnit.MILLISECONDS);
                }
                assertEquals(Thread.State.WAITING, worker.getState());
            }
            System.out.printf(
                    Locale.ROOT,
                    "500 x 64^3 tick=%d us P50=%.3f P95=%.3f P99=%.3f Avg=%.3f Max=%.3f%n",
                    s.count,
                    s.p50Micros,
                    s.p95Micros,
                    s.p99Micros,
                    s.avgMicros,
                    s.maxMicros);
            System.out.printf(
                    "sleepCalls=%d steadyPackets=%d transitionPackets=%d finishes=%d restarts=%d "
                            + "debits=%d FE=%d mB=%d parked=%d%n",
                    sleepCalls, steadyPackets, transitions, finishes, restarts, debits, fe, mb, workers.size());
            System.out.printf(
                    "end sleep/wait/active=%d/%d/%d sample submitted=%d committed=%d CAS=%d deferred=%d errors=%d%n",
                    end.sleepingCount,
                    end.timedWaitCount,
                    end.activeTickCount,
                    end.asyncSubmitted - initial.asyncSubmitted,
                    end.committedCount - initial.committedCount,
                    end.casConflicts - initial.casConflicts,
                    end.deferredCommits - initial.deferredCommits,
                    f.scheduler.searchErrors());
            assertEquals(0, f.scheduler.searchErrors());
            assertEquals(0, sleepCalls);
            assertEquals(0, steadyPackets);
            assertEquals(finishes + restarts, transitions);
            assertEquals(restarts, end.committedCount - initial.committedCount);
            assertEquals(TICKS, s.count);
            assertTrue("Avg us " + s.avgMicros, s.avgMicros < 350);
            assertTrue("P99 us " + s.p99Micros, s.p99Micros < 1000);
        }
    }

    private static void advance(ControllerFixture fixture, long tick) {
        for (ControllerFixture.Hatch hatch : fixture.hatches) {
            hatch.tick = tick;
        }
        fixture.scheduler.tick(tick);
    }
}
