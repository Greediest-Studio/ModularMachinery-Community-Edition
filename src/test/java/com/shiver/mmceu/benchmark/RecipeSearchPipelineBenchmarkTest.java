package com.shiver.mmceu.benchmark;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeCallbacks;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.compat.crafttweaker.event.Phase;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeCheckEvent;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.RecipeDriver;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;

/** Measures caller time only. The wait for the real worker is deliberately outside both intervals. */
public class RecipeSearchPipelineBenchmarkTest {
    private static final ResourceLocation MACHINE = new ResourceLocation("mmceu:test_controller");

    @Test
    public void repeatedFactorySearches() throws Exception {
        Bootstrap.register();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            run(worker, "sparse", 2048, false, false);
            run(worker, "blocked", 128, true, false);
            run(worker, "script", 128, false, true);
        } finally {
            worker.shutdownNow();
        }
    }

    private static void run(ExecutorService worker, String name, int count, boolean blocked, boolean script)
            throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 8, 0)) {
            int[] checks = {0};
            Thread owner = Thread.currentThread();
            RecipeCallbacks.Builder hooks = new RecipeCallbacks.Builder();
            if (script) {
                hooks.add(RecipeCheckEvent.class, event -> {
                    assertSame(owner, Thread.currentThread());
                    if (event.phase == Phase.START) checks[0]++;
                });
            }
            RecipeCallbacks callbacks = hooks.build();
            List<CompiledRecipe> recipes = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int meta = blocked || i == count - 1 ? 0 : i + 1;
                recipes.add(new CompiledRecipe.Builder(MACHINE, new ResourceLocation("mmceu", "recipe_" + i))
                        .priority(i)
                        .maxThreads(1)
                        .parallel(16)
                        .callbacks(callbacks)
                        .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.DYE, meta, 1)))
                        .add(new RecipeRequirement<>(
                                ENERGY, INPUT, new EnergyRequirementStack(3, true), true, 1, "", true, false))
                        .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                        .build(f.types::ordinalOf));
            }
            CompiledRecipeBook book = new CompiledRecipeBook(f.types, MACHINE, recipes);
            var driver = new CraftTweakerIRBridge().driver(book);
            var tile = new TileController(f.definition, EnumFacing.NORTH, f.types, driver);
            var storage = f.hatches[0].storage;
            storage.getItems().setStackInSlot(0, new ItemStack(Items.DYE, 32, 0));
            if (blocked) storage.getItems().setStackInSlot(1, new ItemStack(Items.IRON_INGOT, 64));
            tile.attach(f.scheduler, f.index, f);
            // The validator has a wall-clock budget. A cold JVM may spend an entire slice
            // loading classes, so let it resume as it would on subsequent server ticks.
            for (int tick = 0; !tile.canRun() && tick < 100; tick++) {
                f.validator.tick(f);
            }
            assertTrue("Controller must form before measuring search", tile.canRun());
            final int warmup = 3000;
            long[] samples = new long[5000];
            for (int i = -warmup; i < samples.length; i++) {
                storage.getEnergy().setEnergyLong(4000 + (i & 1));
                long start = System.nanoTime();
                var request = tile.prepareSearch(i + warmup + 1);
                var job = tile.buildAsyncSearch(request);
                long prepare = System.nanoTime() - start;
                CommitProposal result = worker.submit(job).get();
                start = System.nanoTime();
                RecipeDriver.Start selected = (RecipeDriver.Start) tile.resolveProposal(result);
                if (i >= 0) samples[i] = prepare + System.nanoTime() - start;
                if (blocked) {
                    assertNull(selected);
                } else {
                    assertEquals(recipes.get(count - 1).id, selected.recipe);
                    assertTrue(selected.parallelism > 0);
                }
            }
            // Misses try both groups. The last recipe fills the parallel cap in the first group.
            if (script) assertEquals((warmup + samples.length) * (count * 2 - 1), checks[0]);
            tile.detach();
            Arrays.sort(samples);
            System.out.printf(
                    Locale.ROOT,
                    "search %s n=%d main-us p50=%.3f p95=%.3f p99=%.3f%n",
                    name,
                    samples.length,
                    samples[samples.length / 2] / 1000.0,
                    samples[samples.length * 95 / 100] / 1000.0,
                    samples[samples.length * 99 / 100] / 1000.0);
        }
    }
}
