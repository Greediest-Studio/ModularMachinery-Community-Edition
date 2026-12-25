package com.shiver.mmceu.recipe.loader;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class ReloadLeakAndConsistencyTest {
    private static final ResourceLocation ID = NamespaceAliases.parse("reload");

    @BeforeClass
    public static void setup() {
        Bootstrap.register();
    }

    private static RecipeDefinitionIR recipe(String name, Item item, boolean active, int generation) {
        List<RecipeRequirement<?, ?, ?>> requirements = new ArrayList<>();
        requirements.add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(item, 0, 1)));
        if (active) {
            requirements.add(new RecipeRequirement<>(
                    ENERGY, INPUT, new EnergyRequirementStack(1, true), true, 1, "", true, false));
        }
        requirements.add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.DIAMOND, 0, 1)));
        return new RecipeDefinitionIR(
                "reload/" + generation,
                name,
                ID.toString(),
                100 + generation,
                0,
                1,
                ~0,
                requirements,
                Collections.emptyList(),
                Collections.emptyList(),
                false,
                false,
                "");
    }

    private static RegistrySnapshot build(ControllerFixture f, int n) {
        StructureBlueprint.Builder blueprint = StructureBlueprint.builder()
                .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH);
        if (n >= 12) {
            blueprint.place(2, 0, 0, BlockMatcher.wildcard(Blocks.STONE));
        }
        MachineDefinitionIR machine = new MachineDefinitionIR(
                "reload/" + n,
                new MachineMeta(ID, "reload", "Reload", n, Collections.emptyList(), 1, false),
                blueprint.build(),
                new MachineBehaviorSpec(1, MachineBehaviorSpec.FailurePolicy.STILL, Collections.emptyList(), false),
                new MachineVisualSpec(null, false, null, n));
        DefinitionIRBundle.Builder bundle = new DefinitionIRBundle.Builder()
                .add(machine)
                .add(recipe(n == 8 ? "replaced" : "wait", Items.IRON_INGOT, false, n))
                .add(recipe("active", Items.GOLD_INGOT, true, n));
        if (n % 2 == 0) {
            bundle.add(recipe("extra", Items.EMERALD, false, n));
        }
        RegistrySnapshot snapshot =
                new RegistrySnapshotCompiler(f.types, new AdapterRegistry(), 3).compile(bundle.build());
        assertTrue(snapshot.report.diagnostics.toString(), snapshot.report.valid());
        return snapshot;
    }

    private static final class Gate extends CompiledRecipeDriver {
        CountDownLatch entered, release;

        Gate(RegistrySnapshot initial) {
            super(initial.books.get(ID));
        }

        @Override
        public Callable<CommitProposal> search(SearchProposal input) {
            Callable<CommitProposal> job = super.search(input);
            CountDownLatch ready = entered, resume = release;
            if (ready == null) {
                return job;
            }
            return () -> {
                ready.countDown();
                if (!resume.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Worker timeout");
                }
                return job.call();
            };
        }
    }

    private static final class Run {
        final RegistryHolder holder = new RegistryHolder();
        final TileController[] tiles = new TileController[4];
        final CompiledRecipeDriver[] drivers = new CompiledRecipeDriver[4];
        final List<WeakReference<RegistrySnapshot>> old = new ArrayList<>();
        final List<WeakReference<Object>> components = new ArrayList<>();
        final ControllerFixture f;
        final Gate probe;
        long tick;
        int migrated, cancelled;

        Run(ControllerFixture f) {
            this.f = f;
            RegistrySnapshot initial = build(f, 0);
            probe = new Gate(initial);
            for (int i = 0; i < tiles.length; i++) {
                drivers[i] = i == 3 ? probe : new CompiledRecipeDriver(initial.books.get(ID));
                TileController t = new TileController(initial.machines.get(ID), EnumFacing.NORTH, f.types, drivers[i]);
                t.setPos(new BlockPos(i * 64, 0, 0));
                t.attach(f.scheduler, f.index, f, holder);
                tiles[i] = t;
            }
            f.hatches[2].storage.getEnergy().setEnergyLong(5000);
            f.form();
        }

        void step() throws Exception {
            for (ControllerFixture.Hatch h : f.hatches) {
                h.tick = tick + 1;
            }
            f.scheduler.tick(++tick);
            f.scheduler.awaitIdle();
        }

        void launch() throws Exception {
            for (int i = 1; i <= 2; i++) {
                if (tiles[i].slots().get(0).active()) {
                    continue;
                }
                f.hatches[i].tick = tick + 1;
                f.hatches[i]
                        .storage
                        .getItems()
                        .setStackInSlot(0, new ItemStack(i == 1 ? Items.IRON_INGOT : Items.GOLD_INGOT));
                tiles[i].requestSearch();
            }
            step();
            for (int i = 0; i < tiles.length; i++) {
                long deferred = f.scheduler.stats().deferredCommits;
                step();
                if (f.scheduler.stats().deferredCommits == deferred) {
                    break;
                }
            }
            assertEquals(MachineState.SLEEP, tiles[0].state());
            assertEquals(MachineState.TIMED_WAIT, tiles[1].state());
            assertEquals(MachineState.ACTIVE_TICK, tiles[2].state());
        }

        void reload(int n) throws Exception {
            launch();
            RegistrySnapshot next = build(f, n);
            boolean safe = n == 5 || n == 15;
            for (TileController tile : tiles) {
                tile.reloadPolicy(safe ? ReloadPolicy.SAFE_CANCEL : ReloadPolicy.MIGRATE_IF_COMPATIBLE);
            }
            probe.invalidateInventory();
            f.hatches[3].tick = tick + 1;
            f.hatches[3].storage.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
            probe.entered = new CountDownLatch(1);
            probe.release = new CountDownLatch(1);
            tiles[3].requestSearch();
            f.scheduler.tick(++tick);
            assertTrue(probe.entered.await(4, TimeUnit.SECONDS));
            long conflicts = f.scheduler.stats().casConflicts;
            SearchVersionSnapshot captured = tiles[3].captureVersions();
            long elapsed = tiles[1].slots().get(0).elapsedTicks();
            long energy = f.hatches[2].storage.getEnergy().getEnergyLong();
            try {
                RegistrySnapshot previous = holder.swap(next);
                if (n > 1) {
                    old.add(new WeakReference<>(previous));
                    MachineDefinition machine = previous.machines.get(ID);
                    components.add(new WeakReference<>(machine));
                    components.add(new WeakReference<>(machine.compiled.get(EnumFacing.NORTH)));
                    components.add(new WeakReference<>(previous.books.get(ID)));
                    components.add(new WeakReference<>(previous.books.get(ID).get(NamespaceAliases.parse("active"))));
                }
                assertFalse(tiles[3].matches(captured));
                assertTrue(tiles[3].registrySnapshotVersion() > captured.registrySnapshotVersion);
                for (int i = 0; i < tiles.length; i++) {
                    assertSame(next.machines.get(ID), tiles[i].structure().definition);
                    assertSame(
                            next.machines.get(ID).compiled.get(EnumFacing.NORTH),
                            tiles[i].structure().compiledStructure());
                    assertSame(next.books.get(ID), drivers[i].book());
                    assertEquals(next.snapshotVersion, tiles[i].registrySnapshotVersion());
                    assertEquals(n, tiles[i].color());
                }
                if (safe || n == 8 || n == 9 || n == 12) {
                    assertFalse(tiles[1].slots().get(0).active());
                    assertTrue(f.index.pendingCount() > 0);
                    cancelled++;
                } else {
                    assertEquals(elapsed, tiles[1].slots().get(0).elapsedTicks());
                    assertEquals(MachineState.TIMED_WAIT, tiles[1].state());
                    migrated++;
                }
                assertEquals(!safe && n != 12, tiles[2].slots().get(0).active());
                assertEquals(energy, f.hatches[2].storage.getEnergy().getEnergyLong());
                assertEquals(4, f.index.size());
                f.hatches[3].storage.getItems().setStackInSlot(0, ItemStack.EMPTY);
            } finally {
                probe.release.countDown();
                probe.entered = null;
            }
            f.scheduler.awaitIdle();
            f.form();
            step();
            assertEquals(conflicts + 1, f.scheduler.stats().casConflicts);
            assertEquals(0, f.scheduler.searchErrors());
            assertFalse(tiles[3].slots().get(0).active());
            if (!safe && n != 12) {
                assertEquals(energy - 1, f.hatches[2].storage.getEnergy().getEnergyLong());
            }
        }

        void finish() throws Exception {
            for (int i = 0; i < 125; i++) {
                step();
            }
            for (int i = 1; i <= 2; i++) {
                assertEquals(1, f.hatches[i].storage.getItems().countItemMeta(Items.DIAMOND, 0));
            }
            launch();
            assertEquals(120, tiles[1].slots().get(0).durationTicks());
            assertEquals(120, tiles[2].slots().get(0).durationTicks());
            assertEquals(20, f.scheduler.stats().casConflicts);
        }
    }

    @Test
    public void twentyLiveReloadsRejectStaleWorkersAndReleaseAllOldGraphs() throws Exception {
        try (ControllerFixture f = new ControllerFixture(4, 1, 6)) {
            Run run = new Run(f);
            for (int n = 1; n <= 20; n++) {
                run.reload(n);
            }
            run.finish();
            assertEquals(19, run.old.size());
            for (int attempt = 0; attempt < 40 && (live(run.old) + live(run.components) > 0); attempt++) {
                System.gc();
                Thread.sleep(25);
            }
            assertEquals("Retained registry generations", 0, live(run.old));
            assertEquals("Retained definitions, structures, books or running recipes", 0, live(run.components));
            assertSame(run.holder.current().books.get(ID), run.probe.book());
            assertEquals(4, f.index.size());
            System.out.println("5A swaps=20 controllers=4 staleCAS=" + f.scheduler.stats().casConflicts
                    + " timedMigrations=" + run.migrated + " timedCancelled=" + run.cancelled
                    + " collected=19/19 components=76/76 latestDuration=120");
            for (TileController tile : run.tiles) {
                tile.detach();
            }
        }
    }

    private static int live(List<? extends WeakReference<?>> refs) {
        int count = 0;
        for (WeakReference<?> ref : refs) {
            if (ref.get() != null) {
                count++;
            }
        }
        return count;
    }

    @Test
    public void removedMachinesStayUnformedAndCanReturnWithoutRetainingTheOldBook() throws Exception {
        try (ControllerFixture f = new ControllerFixture(4, 1, 6)) {
            Run run = new Run(f);
            run.launch();
            RegistrySnapshot empty = new RegistrySnapshotCompiler(f.types, new AdapterRegistry(), 1)
                    .compile(new DefinitionIRBundle.Builder().build());
            run.holder.swap(empty);
            assertEquals(0, f.index.size());
            assertNull(run.drivers[1].book());
            assertNull(run.tiles[2].structure().compiledStructure());
            assertFalse(run.tiles[1].canRun());
            run.holder.swap(build(f, 2));
            f.form();
            run.launch();
            assertEquals(102, run.tiles[1].slots().get(0).durationTicks());
            assertThrows(IllegalArgumentException.class, () -> run.holder.swap(empty));
            for (TileController tile : run.tiles) {
                tile.detach();
            }
        }
    }

    @Test
    public void listenerObservesPublishedVersionAndUnregistrationIsEffective() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            RegistryHolder holder = new RegistryHolder();
            AtomicInteger calls = new AtomicInteger();
            ReloadListener listener = next -> {
                assertSame(holder.current(), next);
                calls.incrementAndGet();
            };
            holder.register(listener);
            holder.register(listener);
            RegistrySnapshot first = build(f, 1);
            assertNull(holder.swap(first));
            holder.unregister(listener);
            assertSame(first, holder.swap(build(f, 2)));
            assertEquals(1, calls.get());
        }
    }
}
