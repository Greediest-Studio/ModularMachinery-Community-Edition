package com.shiver.mmceu.benchmark;

import static com.shiver.mmceu.api.hatch.HatchRole.INPUT;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.ParallelRecipeSolver;
import com.shiver.mmceu.recipe.ParallelRecipeSolver.Match;
import com.shiver.mmceu.recipe.RecipeInventory;
import com.shiver.mmceu.recipe.RecipeQuery;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;
import org.junit.BeforeClass;
import org.junit.Test;

public class InvertedRecipeIndexBenchmarkTest {
    private static final int SIZE = 5000, SAMPLES = 50000;
    private static final ResourceLocation MACHINE = new ResourceLocation("mmceu:index_test");
    private static final ResourceTypeRegistry TYPES = new ResourceTypeRegistry();
    private static final String ORE = "mmceu4aIndexIron";

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        BuiltinResources.registerAll(TYPES);
        OreDictionary.registerOre(ORE, new ItemStack(Items.IRON_INGOT));
    }

    private static CompiledRecipeBook build() {
        Random random = new Random(0x4a5eedL);
        List<CompiledRecipe> recipes = new ArrayList<>(SIZE);
        FlatItemStorage extra = new FlatItemStorage(1);
        extra.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, 12));
        for (int i = 0; i < SIZE; i++) {
            CompiledRecipe.Builder r = new CompiledRecipe.Builder(MACHINE, new ResourceLocation("mmceu", "batch_" + i))
                    .priority(random.nextInt(128))
                    .parallel(1 + random.nextInt(32))
                    .modes(i % 503 == 0 ? 8 : 1 + random.nextInt(15));
            int meta = random.nextInt(1024);
            r.add(new RecipeRequirement<>(
                    ITEM, INPUT, new ItemRequirementStack(Items.DYE, meta, 1 + random.nextInt(8))));
            if (i % 3 == 0) {
                r.add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(ORE, 1 + random.nextInt(4))));
            }
            if (i % 4 == 0) {
                r.add(new RecipeRequirement<>(
                        FLUID, INPUT, new FluidRequirementStack(FluidRegistry.WATER, 10 + random.nextInt(500))));
            }
            if (i % 7 == 0) {
                r.add(new RecipeRequirement<>(
                        ITEM, INPUT, new ItemRequirementStack(Items.REDSTONE, 0, 1), false, 0, "", true, false));
            }
            if (i % 503 == 0) {
                r.add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 2)));
                r.preCheck(ctx -> ctx.supply(ITEM, "", extra));
            }
            recipes.add(r.build(TYPES::ordinalOf));
        }
        return new CompiledRecipeBook(TYPES, MACHINE, recipes);
    }

    private static final class Workload {
        final FlatItemStorage items = new FlatItemStorage(4);
        final FlatFluidStorage fluids = new FlatFluidStorage(1, 10000);
        final RecipeInventory inventory = new RecipeInventory.Builder(TYPES)
                .add(ITEM, INPUT, "", 0, items)
                .add(FLUID, INPUT, "", 0, fluids)
                .build();
        final RecipeQuery[] queries = new RecipeQuery[8];
        final Random random = new Random(0x4a2026L);

        Workload() {
            ModifierLedger mods = new ModifierLedger(3, () -> {});
            for (int i = 0; i < queries.length; i++) {
                if (i == 4) {
                    mods.set(ModifierLedger.Layer.SCRIPT, 1, new ModifierLedger.Factor(1, 0, 1, 1));
                }
                queries[i] = new RecipeQuery(inventory, i % 4, i, mods.resolved(), 16, false, ConditionContext.EMPTY);
            }
        }

        RecipeQuery randomize() {
            items.setStackInSlot(0, new ItemStack(Items.DYE, 1 + random.nextInt(64), random.nextInt(1280)));
            items.setStackInSlot(1, new ItemStack(Items.IRON_INGOT, random.nextInt(32)));
            items.setStackInSlot(2, random.nextBoolean() ? new ItemStack(Items.REDSTONE) : ItemStack.EMPTY);
            items.setStackInSlot(3, new ItemStack(Items.DYE, 1 + random.nextInt(32), random.nextInt(1280)));
            fluids.drain(10000, true);
            if (random.nextBoolean()) {
                fluids.fill(new FluidStack(FluidRegistry.WATER, 1 + random.nextInt(5000)), true);
            }
            return queries[random.nextInt(queries.length)];
        }
    }

    private static void report(String tier, RollingMicrosWindow.Snapshot s) {
        System.out.printf(
                Locale.ROOT,
                "%s n=%d us P50=%.3f P95=%.3f P99=%.3f Avg=%.6f Max=%.3f%n",
                tier,
                s.count,
                s.p50Micros,
                s.p95Micros,
                s.p99Micros,
                s.avgMicros,
                s.maxMicros);
    }

    @Test
    public void mixedRecipesMatchLinearOracleAndMeetAllThreeLatencyGates() {
        CompiledRecipeBook book = build();
        Workload work = new Workload();
        ParallelRecipeSolver reference = new ParallelRecipeSolver();
        assertEquals(SIZE, book.size());
        RollingMicrosWindow l3 = new RollingMicrosWindow(SAMPLES);
        int checked = 0, hits = 0, misses = 0;
        for (int i = 0; i < 15000; i++) {
            book.find(work.randomize(), null);
        }
        for (int i = 0; i < SAMPLES; i++) {
            RecipeQuery q = work.randomize();
            long start = System.nanoTime();
            Match result = book.find(q, null);
            l3.recordNanos(System.nanoTime() - start);
            if (result == null) {
                misses++;
            } else {
                hits++;
            }
            if (i % 50 == 0) {
                Match linear = null;
                for (int rank = 0; rank < book.size() && linear == null; rank++) {
                    linear = reference.solve(book.at(rank), q);
                }
                assertSame(linear == null ? null : linear.recipe, result == null ? null : result.recipe);
                if (linear != null) {
                    assertEquals(linear.parallel, result.parallel);
                }
                checked++;
            }
        }
        assertTrue(hits > 0 && misses > 0);
        System.out.printf(
                "recipes=%d hits=%d misses=%d linearMatches=%d/%d%n", book.size(), hits, misses, checked, SAMPLES / 50);
        report("L3", l3.snapshot());
        CompiledRecipeBook.Cache cache = new CompiledRecipeBook.Cache();
        RecipeQuery stable = work.queries[0];
        Match previous;
        do {
            work.randomize();
            previous = book.find(stable, cache);
        } while (previous == null);
        RollingMicrosWindow l1 = new RollingMicrosWindow(SAMPLES);
        for (int i = 0; i < 15000; i++) {
            book.find(stable, cache);
        }
        long before = cache.l1Hits();
        for (int i = 0; i < SAMPLES; i++) {
            long start = System.nanoTime();
            Match result = book.find(stable, cache);
            l1.recordNanos(System.nanoTime() - start);
            assertSame(previous.recipe, result.recipe);
            assertEquals(previous.parallel, result.parallel);
        }
        assertEquals(SAMPLES, cache.l1Hits() - before);
        report("L1", l1.snapshot());
        for (int i = 0; i < work.items.getSlots(); i++) {
            work.items.setStackInSlot(i, ItemStack.EMPTY);
        }
        assertNull(book.find(stable, cache));
        for (int i = 0; i < 15000; i++) {
            book.find(stable, cache);
        }
        before = cache.l2Hits();
        RollingMicrosWindow l2 = new RollingMicrosWindow(SAMPLES);
        for (int i = 0; i < SAMPLES; i++) {
            long start = System.nanoTime();
            Match result = book.find(stable, cache);
            l2.recordNanos(System.nanoTime() - start);
            assertNull(result);
        }
        assertEquals(SAMPLES, cache.l2Hits() - before);
        report("L2", l2.snapshot());
        assertTrue("L3 P99 us " + l3.snapshot().p99Micros, l3.snapshot().p99Micros < 50);
        assertTrue("L1 P99 us " + l1.snapshot().p99Micros, l1.snapshot().p99Micros < 2);
        assertTrue("L2 P99 us " + l2.snapshot().p99Micros, l2.snapshot().p99Micros < 0.2);
    }
}
