package com.shiver.mmceu.recipe;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static com.shiver.mmceu.recipe.RecipeDiagnosticProbe.Reason.ENVIRONMENT;
import static com.shiver.mmceu.recipe.RecipeDiagnosticProbe.Reason.MAGIC;
import static com.shiver.mmceu.recipe.RecipeDiagnosticProbe.Reason.MODE;
import static com.shiver.mmceu.recipe.RecipeDiagnosticProbe.Reason.NONE;
import static com.shiver.mmceu.recipe.RecipeDiagnosticProbe.Reason.NO_RECIPES;
import static com.shiver.mmceu.recipe.RecipeDiagnosticProbe.Reason.SMART;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.recipe.*;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.*;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.component.ModifierLedger;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import org.junit.BeforeClass;
import org.junit.Test;

public class RecipeDiagnosticProbeTest {
    private final ResourceLocation machine = new ResourceLocation("mmceu:diagnostics");
    private final ResourceTypeRegistry types = new ResourceTypeRegistry();
    private final RecipeDiagnosticProbe probe = new RecipeDiagnosticProbe();
    private final FlatItemStorage items = new FlatItemStorage(1), output = new FlatItemStorage(1);
    private final ModifierLedger modifiers;
    private final RecipeInventory inventory;
    private final MagicResourceType mana = MagicResourceType.of("mana");
    private final AtomicInteger time = new AtomicInteger();

    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    public RecipeDiagnosticProbeTest() {
        BuiltinResources.registerAll(types);
        types.register(mana);
        modifiers = new ModifierLedger(types.size(), () -> {});
        inventory = new RecipeInventory.Builder(types)
                .add(ITEM, INPUT, "", 0, items)
                .add(ITEM, OUTPUT, "", 0, output)
                .build();
    }

    private CompiledRecipe.Builder recipe(String name) {
        return new CompiledRecipe.Builder(machine, new ResourceLocation("mmceu", name));
    }

    private RecipeQuery query(int mode) {
        return new RecipeQuery(inventory, mode, mode, modifiers.resolved(), 1, false, new ConditionContext() {
            @Override
            public long worldTime() {
                return time.get();
            }
        });
    }

    private CompiledRecipeBook book(CompiledRecipe.Builder... recipes) {
        return new CompiledRecipeBook(
                types,
                machine,
                Arrays.asList(Arrays.stream(recipes)
                        .map(b -> b.build(types::ordinalOf))
                        .toArray(CompiledRecipe[]::new)));
    }

    private RecipeDiagnosticProbe.Result inspect(CompiledRecipeBook book) {
        return probe.inspect(book, query(0), null, false, null);
    }

    @Test
    public void highestFractionWinsWithoutConsumingOrInvokingProviders() {
        var book = book(
                recipe("unrelated")
                        .priority(90)
                        .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(40, true))),
                recipe("near")
                        .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.COAL, 0, 1)))
                        .add(new RecipeRequirement<>(
                                FLUID, INPUT, new FluidRequirementStack(FluidRegistry.WATER, 250))));
        items.setStackInSlot(0, new ItemStack(Items.COAL));
        var cause = inspect(book);
        assertEquals(RecipeDiagnosticProbe.Reason.FLUID, cause.reason);
        assertEquals(FluidRegistry.WATER.getUnlocalizedName(), cause.detail);
        assertEquals("near", cause.recipe.getPath());
        assertEquals(1, cause.satisfied);
        assertEquals(2, cause.total);
        assertSame(cause, inspect(book));
        assertEquals(1, items.getSlotDirect(0).getCount());
        items.setStackInSlot(0, ItemStack.EMPTY);
        assertNotSame(cause, inspect(book));
    }

    @Test
    public void cacheTracksEnvironmentModesModifiersAndOutputRevision() {
        var book = book(recipe("time")
                .modes(2)
                .when(new RecipeCondition() {
                    @Override
                    public boolean test(ConditionContext ctx) {
                        long t = ctx.worldTime() % 24000L;
                        return t >= 10 && t <= 20;
                    }

                    @Override
                    public String failureKey() {
                        return "mmceu.condition.time_of_day";
                    }
                })
                .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.EMERALD, 0, 1))));
        assertEquals(MODE, inspect(book).reason);
        assertEquals(ENVIRONMENT, probe.inspect(book, query(1), null, false, null).reason);
        output.setStackInSlot(0, new ItemStack(Items.COAL, 64));
        time.set(15);
        var full = probe.inspect(book, query(1), null, false, null);
        assertEquals(RecipeDiagnosticProbe.Reason.OUTPUT, full.reason);
        assertSame(full, probe.inspect(book, query(1), null, false, null));
        modifiers.set(ModifierLedger.Layer.SCRIPT, 7, new ModifierLedger.Factor(0, .75, 1, 1));
        assertNotSame(full, probe.inspect(book, query(1), null, false, null));
        time.set(22);
        assertEquals(ENVIRONMENT, probe.inspect(book, query(1), null, false, null).reason);
        output.setStackInSlot(0, ItemStack.EMPTY);
        time.set(16);
        assertEquals(NONE, probe.inspect(book, query(1), null, false, null).reason);
        assertTrue(output.getSlotDirect(0).isEmpty());
    }

    @Test
    public void cacheHitSkipsCandidateEvaluationAndNeverExecutesPreCheck() {
        AtomicInteger evaluations = new AtomicInteger();
        var book = book(recipe("cached")
                .when(new RecipeCondition() {
                    public boolean test(ConditionContext context) {
                        evaluations.incrementAndGet();
                        return !context.raining();
                    }

                    public String failureKey() {
                        return "rain";
                    }
                })
                .preCheck(ctx -> fail("Diagnostics must not execute recipe callbacks"))
                .add(new RecipeRequirement<>(FLUID, INPUT, new FluidRequirementStack(FluidRegistry.WATER, 4))));
        var result = inspect(book);
        assertEquals(RecipeDiagnosticProbe.Reason.FLUID, result.reason);
        assertSame(result, inspect(book));
        assertEquals(1, evaluations.get());
    }

    @Test
    public void resourcesSmartGatesAndEmptyBook() {
        assertEquals(NO_RECIPES, inspect(book()).reason);
        assertEquals(
                SMART,
                inspect(book(recipe("smart")
                                .controls(
                                        Collections.emptyMap(),
                                        Collections.singletonList(new SmartInterfaceRequirement("heat", 2, 3)))))
                        .reason);
        var magic = inspect(book(
                recipe("mana").add(new RecipeRequirement<>(mana, INPUT, mana.cost("", 32, 0, Integer.MAX_VALUE)))));
        assertEquals(MAGIC, magic.reason);
        assertEquals("jei.mmceu.mana", magic.detail);
        assertEquals(
                RecipeDiagnosticProbe.Reason.ENERGY,
                inspect(book(recipe("energy")
                                .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(16, true)))))
                        .reason);
        assertEquals(
                RecipeDiagnosticProbe.Reason.ITEM,
                inspect(book(recipe("item")
                                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.COAL, 0, 1)))))
                        .reason);
    }
}
