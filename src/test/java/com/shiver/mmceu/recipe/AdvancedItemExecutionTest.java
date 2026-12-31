package com.shiver.mmceu.recipe;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.recipe.*;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.crafttweaker.builder.*;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.*;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.ParallelRecipeSolver.Match;
import crafttweaker.api.item.IItemStack;
import crafttweaker.mc1120.item.MCItemStack;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;

public class AdvancedItemExecutionTest {
    private static final ResourceLocation MACHINE = new ResourceLocation("mmceu:advanced");
    private static final ResourceTypeRegistry TYPES = new ResourceTypeRegistry();
    private final ModifierLedger modifiers = new ModifierLedger(3, () -> {});
    private final FlatItemStorage in = new FlatItemStorage(5), out = new FlatItemStorage(1);
    private final RecipeInventory.Builder inventory =
            new RecipeInventory.Builder(TYPES).add(ITEM, INPUT, "", 0, in).add(ITEM, OUTPUT, "", 0, out);

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        BuiltinResources.registerAll(TYPES);
    }

    private static RecipePrimer recipe() {
        return RecipeBuilder.newBuilder("batch", MACHINE.toString(), 10);
    }

    private static ItemRequirementStack item(Item item, int count) {
        return new ItemRequirementStack(item, 0, count);
    }

    private static IItemStack ct(Item item, int count) {
        return new MCItemStack(new ItemStack(item, count));
    }

    private static CompiledRecipe compile(RecipePrimer primer) {
        CompiledRecipe result = primer.definition().compile(TYPES);
        assertNull(result.preCheck);
        return result;
    }

    private Match find(CompiledRecipe recipe, int parallel) {
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(recipe));
        RecipeQuery query =
                new RecipeQuery(inventory.build(), 0, 0, modifiers.resolved(), parallel, false, ConditionContext.EMPTY);
        return book.find(query, null);
    }

    private RecipeExecution restore(RecipeExecution batch, CompiledRecipe recipe) {
        NBTTagCompound data = new NBTTagCompound();
        data.setLong("Duration", batch.duration);
        batch.save(data);
        return new RecipeExecution(recipe, batch.parallel, data, TYPES);
    }

    private static boolean always(CompiledRecipe recipe) throws Exception {
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(recipe));
        java.lang.reflect.Field field = CompiledRecipeBook.class.getDeclaredField("alwaysEvaluateMask");
        field.setAccessible(true);
        return (((long[]) field.get(book))[0] & 1) != 0;
    }

    private static boolean indexedByItem(CompiledRecipe recipe) throws Exception {
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(recipe));
        java.lang.reflect.Field required = CompiledRecipeBook.class.getDeclaredField("resourceRequiredMask");
        required.setAccessible(true);
        return (((long[][]) required.get(book))[TYPES.ordinalOf(ITEM)][0] & 1) != 0;
    }

    @Test
    public void inPlaceDamageSpansToolsAndRollsBackAfterCommitFailure() throws Exception {
        Item tool = Items.IRON_PICKAXE;
        ItemStack nearlyBroken = new ItemStack(tool, 1, tool.getMaxDamage() - 3);
        in.setStackInSlot(0, nearlyBroken);
        in.setStackInSlot(1, new ItemStack(tool, 1, 17));
        in.setStackInSlot(2, new ItemStack(tool));
        CompiledRecipe recipe = compile(recipe().item(item(tool, 1), INPUT)
                .consumeDurability(3)
                .setNBTChecker((c, s) -> ((ItemStack) s.getInternal()).getItemDamage() != 17));
        assertFalse(always(recipe));
        Match match = find(recipe, 4);
        assertEquals(4, match.parallel);
        assertEquals(tool.getMaxDamage() - 3, in.getSlotDirect(0).getItemDamage());
        RecipeExecution batch = match.execution();
        assertTrue(batch.start());
        assertTrue(in.getSlotDirect(0).isEmpty());
        assertEquals(17, in.getSlotDirect(1).getItemDamage());
        assertEquals(9, in.getSlotDirect(2).getItemDamage());
        assertTrue(batch.finish(inventory.build()));
        assertTrue(out.getSlotDirect(0).isEmpty());

        TransactionLog tx = new TransactionLog();
        assertEquals(2, ITEM.damage(in, 2, 4, 2, tx));
        tx.record(new TransactionLog.Action() {
            public void commit() {
                assertEquals(17, in.getSlotDirect(2).getItemDamage());
                throw new IllegalStateException("late failure");
            }

            public void rollback() {}
        });
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(9, in.getSlotDirect(2).getItemDamage());
    }

    @Test
    public void triggeredDurabilityAfterReloadDamagesTheInputInPlace() {
        CompiledRecipe recipe = compile(recipe().item(item(Items.IRON_PICKAXE, 1), INPUT)
                .consumeDurability(5)
                .setTriggerTime(3));
        RecipeExecution batch = find(recipe, 2).execution();
        assertTrue(batch.start());
        RecipeExecution resumed = restore(batch, recipe);
        in.setStackInSlot(0, new ItemStack(Items.IRON_PICKAXE));
        assertEquals(
                com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason.NONE,
                resumed.executeTriggers(inventory.build(), 3));
        assertEquals(10, in.getSlotDirect(0).getItemDamage());
    }

    @Test
    public void transformedInputUsesNewIdentityCountAndNbtOnly() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        ItemStack target = new ItemStack(Items.GOLD_INGOT, 3);
        target.setTagCompound(new NBTTagCompound());
        target.getTagCompound().setBoolean("special", true);
        CompiledRecipe recipe =
                compile(recipe().item(item(Items.IRON_INGOT, 1), INPUT).addItemModifier((c, s) -> {
                    calls.incrementAndGet();
                    assertEquals(Items.IRON_INGOT, ((ItemStack) s.getInternal()).getItem());
                    return new MCItemStack(target.copy());
                }));
        assertFalse(always(recipe));
        assertFalse(indexedByItem(recipe));
        in.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, 6));
        assertNull(find(recipe, 2));
        in.setStackInSlot(1, target);
        calls.set(0);
        Match match = find(recipe, 2);
        assertEquals(1, match.parallel);
        RecipeExecution batch = match.execution();
        assertTrue(batch.start());
        assertTrue(batch.finish(inventory.build()));
        assertEquals(1, calls.get());
        assertTrue(in.getSlotDirect(1).isEmpty());
        assertEquals(6, in.getSlotDirect(0).getCount());
        assertTrue(out.getSlotDirect(0).isEmpty());
    }

    @Test
    public void rangeUsesMaximumThenFreezesOneModifiedProductAcrossRetriesAndSave() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CompiledRecipe recipe = compile(recipe().item(item(Items.IRON_INGOT, 1), INPUT)
                .setMinMaxAmount(2, 4)
                .item(item(Items.GOLD_INGOT, 1), OUTPUT)
                .setMinMaxAmount(3, 6)
                .addItemModifier((c, s) -> {
                    calls.incrementAndGet();
                    return ct(Items.EMERALD, s.getAmount());
                }));
        assertFalse(always(recipe));
        in.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 3));
        assertNull(find(recipe, 1));
        in.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 7));
        out.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, out.getSlotLimit(0) - 5));
        assertNull(find(recipe, 1));
        out.setStackInSlot(0, ItemStack.EMPTY);
        Match match = find(recipe, 3);
        assertEquals(1, match.parallel);
        RecipeExecution batch = match.execution();
        assertTrue(batch.start());
        assertEquals(0, calls.get());
        assertTrue(in.getSlotDirect(0).getCount() >= 3 && in.getSlotDirect(0).getCount() <= 5);
        out.setStackInSlot(0, new ItemStack(Items.DIAMOND));
        assertFalse(batch.finish(inventory.build()));
        batch.recalculate(modifiers.resolved(), TYPES);
        assertFalse(batch.finish(inventory.build()));
        RecipeExecution resumed = restore(batch, recipe);
        out.setStackInSlot(0, ItemStack.EMPTY);
        assertTrue(resumed.finish(inventory.build()));
        assertEquals(1, calls.get());
        assertEquals(Items.EMERALD, out.getSlotDirect(0).getItem());
        assertTrue(out.getSlotDirect(0).getCount() >= 3 && out.getSlotDirect(0).getCount() <= 6);
        CompiledRecipe free =
                compile(recipe().item(item(Items.IRON_INGOT, 1), INPUT).setMinMaxAmount(0, 0));
        assertFalse(always(free));
        assertFalse(indexedByItem(free));
        in.setStackInSlot(0, ItemStack.EMPTY);
        assertNotNull(find(free, 1));
    }

    @Test
    public void unsuccessfulBatchRollCannotReappearWhenModifiersAreRebound() {
        CompiledRecipe recipe = compile(
                recipe().item(item(Items.EMERALD, 1), OUTPUT).setChance(.5f).item(item(Items.DIAMOND, 1), OUTPUT));
        FlatItemStorage extra = new FlatItemStorage(1);
        inventory.add(ITEM, OUTPUT, "", 0, extra);
        RecipeExecution batch = find(recipe, 1).execution();
        assertTrue(batch.start());
        extra.setStackInSlot(0, new ItemStack(Items.COAL));
        out.setStackInSlot(0, new ItemStack(Items.COAL));
        assertFalse(batch.finish(inventory.build(), new ResultChance(42) {
            @Override
            public boolean canWork(float chance) {
                return chance == 1;
            }
        }));
        batch.recalculate(modifiers.resolved(), TYPES);
        out.setStackInSlot(0, ItemStack.EMPTY);
        assertTrue(restore(batch, recipe).finish(inventory.build()));
        assertEquals(Items.DIAMOND, out.getSlotDirect(0).getItem());
    }

    @Test
    public void catalystIsOptionalAndAffectsOnlyOnePaidBatch() throws Exception {
        boolean previous = MMCEUConfig.current.server.enableDurationMultiplier;
        try {
            MMCEUConfig.current.server.enableDurationMultiplier = true;
            FlatItemStorage other = new FlatItemStorage(1);
            LongEnergyStorage energy = new LongEnergyStorage(200);
            energy.setEnergyLong(200);
            inventory.add(ITEM, INPUT, "", 0, other).add(ENERGY, INPUT, "", 0, energy);
            RecipeModifier[] factors = {
                new RecipeModifier("duration", "input", -2, 0, false),
                new RecipeModifier("duration", "input", .5f, 1, false),
                new RecipeModifier("item", "output", 1, 0, false),
                new RecipeModifier("item", "output", 2, 1, false),
                new RecipeModifier("item", "output", .5f, 0, true),
                new RecipeModifier("item", "output", 2, 1, true)
            };
            CompiledRecipe recipe = compile(recipe().item(item(Items.IRON_INGOT, 1), INPUT)
                    .addCatalystInput(ct(Items.GOLD_INGOT, 2), new String[] {"speed"}, factors, true)
                    .addEnergyPerTickInput(4)
                    .item(item(Items.DIAMOND, 1), OUTPUT)
                    .setChance(0));
            assertFalse(always(recipe));
            in.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 4));
            assertEquals(10, find(recipe, 2).duration);
            in.setStackInSlot(1, new ItemStack(Items.GOLD_INGOT, 2));
            Match partial = find(recipe, 2);
            assertEquals(2, partial.parallel);
            assertEquals(10, partial.duration);
            other.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, 2));
            Match match = find(recipe, 2);
            assertEquals(4, match.duration);
            RecipeExecution batch = match.execution();
            assertTrue(batch.start());
            assertTrue(in.getSlotDirect(1).isEmpty());
            assertTrue(other.getSlotDirect(0).isEmpty());
            RecipeExecution resumed = restore(batch, recipe);
            resumed.bind(inventory.build()).debit();
            assertEquals(180, energy.getEnergyLong());
            assertTrue(resumed.finish(inventory.build()));
            assertEquals(8, out.getSlotDirect(0).getCount());
            assertEquals(10, find(recipe, 2).duration);
        } finally {
            MMCEUConfig.current.server.enableDurationMultiplier = previous;
        }
    }

    @Test
    public void arrayCatalystChecksOnceWhenFixedOrReusableAndNeverAnchorsTheIndex() throws Exception {
        for (boolean fixed : new boolean[] {true, false}) {
            IngredientArrayPrimer choices =
                    new IngredientArrayPrimer().add(item(Items.GOLD_INGOT, 2)).add(item(Items.DIAMOND, 1));
            CompiledRecipe recipe = compile(recipe().addCatalystInput(
                            choices,
                            new String[] {"tip"},
                            new RecipeModifier[] {new RecipeModifier("duration", "input", .5f, 1, false)},
                            !fixed)
                    .setChance(fixed ? 1 : 0)
                    .addEnergyPerTickInput(1));
            assertEquals(0, recipe.requiredInputResourceMask & (1 << TYPES.ordinalOf(ITEM)));
            assertFalse(always(recipe));
            LongEnergyStorage energy = new LongEnergyStorage(100);
            energy.setEnergyLong(100);
            inventory.add(ENERGY, INPUT, "", 0, energy);
            in.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, 2));
            Match match = find(recipe, 5);
            assertEquals(5, match.parallel);
            assertEquals(5, match.duration);
            assertTrue(match.execution().start());
            assertEquals(fixed ? 0 : 2, in.getSlotDirect(0).getCount());
        }
    }

    @Test
    public void prunedAdvancedRecipeDoesNotDisableOrdinaryCacheOrCacheScriptRejections() {
        AtomicInteger checks = new AtomicInteger();
        CompiledRecipe scripted = compile(
                recipe().item(item(Items.GOLD_INGOT, 1), INPUT).setNBTChecker((c, s) -> checks.incrementAndGet() > 1));
        CompiledRecipe ordinary = compile(
                RecipeBuilder.newBuilder("ordinary", MACHINE.toString(), 10).item(item(Items.IRON_INGOT, 1), INPUT));
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, java.util.Arrays.asList(scripted, ordinary));
        in.setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        RecipeQuery q =
                new RecipeQuery(inventory.build(), 0, 0, modifiers.resolved(), 1, false, ConditionContext.EMPTY);
        CompiledRecipeBook.Cache cache = new CompiledRecipeBook.Cache();
        assertSame(ordinary, book.find(q, cache).recipe);
        assertSame(ordinary, book.find(q, cache).recipe);
        assertEquals(1, cache.l1Hits());
        assertEquals(0, checks.get());
        in.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT));
        assertNull(book.find(q, cache));
        assertSame(scripted, book.find(q, cache).recipe);
        assertEquals(2, checks.get());
    }

    @Test
    public void nonMergingAndBitmapFilteringHappenBeforeScriptResolution() {
        AtomicInteger calls = new AtomicInteger();
        CompiledRecipe recipe = compile(recipe().item(item(Items.IRON_INGOT, 1), INPUT)
                .item(item(Items.IRON_INGOT, 1), INPUT)
                .setNBTChecker((c, s) -> {
                    calls.incrementAndGet();
                    return true;
                })
                .addCatalystInput(ct(Items.GOLD_INGOT, 1), null, null)
                .item(item(Items.DIAMOND, 1), OUTPUT)
                .setMinMaxAmount(0, 3));
        assertEquals(3, recipe.input(0).size());
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(recipe));
        in.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT));
        assertEquals(0, book.shortlist(inventory.build().snapshot(), 0, modifiers.resolved(), 1)[0][0]);
        in.setStackInSlot(1, new ItemStack(Items.IRON_INGOT, 2));
        assertEquals(1, book.shortlist(inventory.build().snapshot(), 0, modifiers.resolved(), 1)[0][0]);
        assertEquals(0, calls.get());
        assertTrue(find(recipe, 1).execution().start());
        assertEquals(1, calls.get());
        assertTrue(in.getSlotDirect(1).isEmpty());
    }

    @Test
    public void mixedAlternativeCostsAndIndependentCheckerChanceAndWeight() throws Exception {
        IngredientArrayPrimer choices = new IngredientArrayPrimer()
                .add(item(Items.GOLD_INGOT, 2))
                .setChance(0)
                .setChecker((c, s) -> s.getAmount() == 1)
                .add(item(Items.IRON_INGOT, 4))
                .setMinMaxAmount(4, 4)
                .setChecker((c, s) -> true);
        CompiledRecipe recipe = compile(recipe().addIngredientArrayInput(choices));
        assertFalse(always(recipe));
        in.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, 1));
        in.setStackInSlot(1, new ItemStack(Items.IRON_INGOT, 2));
        Match match = find(recipe, 3);
        assertEquals(1, match.parallel);
        assertTrue(match.execution().start());
        assertEquals(1, in.getSlotDirect(0).getCount());
        assertTrue(in.getSlotDirect(1).isEmpty());
        assertNull(find(recipe, 1));
    }

    @Test
    public void weightedProductProbesLargestAndPersistsTheSelectedChild() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        IngredientArrayPrimer choices = new IngredientArrayPrimer()
                .add(item(Items.GOLD_INGOT, 1))
                .setMinMaxAmount(3, 9)
                .setChance(0)
                .add(item(Items.DIAMOND, 2))
                .addItemModifier((c, s) -> {
                    calls.incrementAndGet();
                    return s;
                });
        CompiledRecipe recipe =
                compile(recipe().item(item(Items.IRON_INGOT, 1), INPUT).addRandomItemOutput(choices));
        assertFalse(always(recipe));
        in.setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        out.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, out.getSlotLimit(0) - 8));
        assertNull(find(recipe, 1));
        out.setStackInSlot(0, ItemStack.EMPTY);
        RecipeExecution batch = find(recipe, 1).execution();
        assertTrue(batch.start());
        assertEquals(0, calls.get());
        out.setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        assertFalse(batch.finish(inventory.build()));
        RecipeExecution resumed = restore(batch, recipe);
        out.setStackInSlot(0, ItemStack.EMPTY);
        assertTrue(resumed.finish(inventory.build()));
        assertEquals(1, calls.get());
        assertEquals(Items.DIAMOND, out.getSlotDirect(0).getItem());
        assertEquals(2, out.getSlotDirect(0).getCount());
    }

    @Test
    public void dynamicProviderRunsOnlyAfterCommitAndOverflowNeverBlocksFinish() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CompiledRecipe recipe =
                compile(recipe().item(item(Items.IRON_INGOT, 1), INPUT).addDynamicOutput(c -> {
                    calls.incrementAndGet();
                    return new IItemStack[] {ct(Items.EMERALD, 11)};
                }));
        assertFalse(always(recipe));
        assertNull(find(recipe, 1));
        in.setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        RecipeExecution rejected = find(recipe, 1).execution();
        in.setStackInSlot(0, ItemStack.EMPTY);
        assertFalse(rejected.start());
        assertEquals(0, calls.get());
        in.setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        RecipeExecution batch = find(recipe, 1).execution();
        assertEquals(0, calls.get());
        assertTrue(batch.start());
        assertEquals(0, calls.get());
        batch.prepareDynamicOutputs();
        batch.prepareDynamicOutputs();
        assertEquals(1, calls.get());
        assertThrows(
                UnsupportedOperationException.class,
                () -> batch.dynamicOutputs().clear());
        batch.dynamicOutputs().get(0).setCount(1);
        RecipeExecution resumed = restore(batch, recipe);
        resumed.prepareDynamicOutputs();
        assertEquals(11, resumed.dynamicOutputs().get(0).getCount());
        out.setStackInSlot(0, new ItemStack(Items.COAL));
        assertTrue(resumed.finish(inventory.build()));
        assertEquals(1, calls.get());
        assertEquals(Items.COAL, out.getSlotDirect(0).getItem());
        in.setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        out.setStackInSlot(0, new ItemStack(Items.EMERALD, 60));
        RecipeExecution partial = find(recipe, 1).execution();
        assertTrue(partial.start());
        partial.prepareDynamicOutputs();
        assertTrue(partial.finish(inventory.build()));
        assertEquals(
                "No ordinary output selects a destination",
                60,
                out.getSlotDirect(0).getCount());
        assertEquals(2, calls.get());
    }

    @Test
    public void inheritedArrayRangeRespectsExplicitConstantAndWeights() {
        IngredientArrayPrimer choices = new IngredientArrayPrimer()
                .add(item(Items.COAL, 1))
                .setChance(.5f)
                .add(item(Items.GOLD_INGOT, 1))
                .setMinMaxAmount(1, 1);
        CompiledRecipe r = compile(recipe().addIngredientArrayInput(choices).setMinMaxAmount(2, 4));
        ItemRequirementStack root = (ItemRequirementStack) r.input(0).get(0).stack;
        assertEquals(2, root.alternatives().get(0).minAmount());
        assertEquals(.5f, root.alternatives().get(0).spec.chance, 0);
        in.setStackInSlot(0, new ItemStack(Items.COAL, 3));
        assertNull(find(r, 1));
        in.setStackInSlot(0, new ItemStack(Items.COAL, 4));
        assertNotNull(find(r, 1));
        in.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT));
        assertNotNull(find(r, 1));
    }

    @Test
    public void sharedSlotChecksReusableRowsAndChoicesInEitherOrder() {
        for (boolean first : new boolean[] {false, true}) {
            RecipePrimer primer = recipe();
            if (first) {
                primer.item(item(Items.COAL, 1), INPUT);
            }
            primer.addIngredientArrayInput(
                            new IngredientArrayPrimer().add(item(Items.COAL, 1)).setChance(0))
                    .item(item(Items.COAL, 1), INPUT)
                    .setChance(0);
            if (!first) {
                primer.item(item(Items.COAL, 1), INPUT);
            }
            in.setStackInSlot(0, new ItemStack(Items.COAL));
            assertTrue(find(compile(primer), 1).execution().start());
            assertTrue(in.getSlotDirect(0).isEmpty());
        }
    }

    @Test
    public void staticReusableInputSharesOnePhysicalItemWithThePaidRow() {
        CompiledRecipe r = compile(recipe().item(item(Items.COAL, 1), INPUT)
                .item(item(Items.COAL, 1), INPUT)
                .setChance(0));
        assertFalse(r.hasAdvancedInputs);
        in.setStackInSlot(0, new ItemStack(Items.COAL));
        assertTrue(find(r, 1).execution().start());
        assertTrue(in.getSlotDirect(0).isEmpty());
        assertNull(find(r, 1));
    }

    @Test
    public void emptyDynamicResultStaysFrozenAcrossReload() {
        AtomicInteger calls = new AtomicInteger();
        CompiledRecipe r = compile(recipe().item(item(Items.COAL, 1), INPUT).addDynamicOutput(c -> {
            calls.incrementAndGet();
            return new IItemStack[0];
        }));
        in.setStackInSlot(0, new ItemStack(Items.COAL));
        RecipeExecution batch = find(r, 1).execution();
        assertTrue(batch.start());
        batch.prepareDynamicOutputs();
        restore(batch, r).prepareDynamicOutputs();
        assertEquals(1, calls.get());
    }

    @Test
    public void migrationRejectsChangedArrayWeightsRangesOrProviders() {
        IngredientArrayPrimer choice = new IngredientArrayPrimer().add(item(Items.COAL, 1));
        in.setStackInSlot(0, new ItemStack(Items.COAL, 4));
        RecipeExecution batch =
                find(compile(recipe().addIngredientArrayInput(choice)), 1).execution();
        assertTrue(batch.compatible(compile(recipe().addIngredientArrayInput(choice))));
        assertFalse(batch.compatible(
                compile(recipe().addIngredientArrayInput(choice).addDynamicOutput(c -> null))));
        assertFalse(batch.compatible(compile(recipe().addIngredientArrayInput(choice.setChance(.5f)))));
        assertFalse(batch.compatible(
                compile(recipe().addIngredientArrayInput(choice.setChance(1).setMinMaxAmount(1, 2)))));
    }

    @Test
    public void dynamicItemsUseFirstOrdinaryOutputEvenWhenAnotherDestinationHasRoom() {
        FlatItemStorage b = new FlatItemStorage(2);
        FlatItemStorage a = new FlatItemStorage(2);
        inventory.add(ITEM, OUTPUT, "B", 0, b).add(ITEM, OUTPUT, "A", 0, a);
        CompiledRecipe recipe = compile(recipe().item(item(Items.COAL, 1), INPUT)
                .item(item(Items.GOLD_INGOT, 1), OUTPUT)
                .setTag("A")
                .item(item(Items.IRON_INGOT, 1), OUTPUT)
                .setTag("B")
                .addDynamicOutput(c -> new IItemStack[] {ct(Items.EMERALD, 3)}));
        in.setStackInSlot(0, new ItemStack(Items.COAL, 2));
        for (int batchIndex = 0; batchIndex < 2; batchIndex++) {
            if (batchIndex == 1) a.setStackInSlot(1, new ItemStack(Items.EMERALD, 64));
            RecipeExecution batch = find(recipe, 1).execution();
            assertTrue(batch.start());
            batch.prepareDynamicOutputs();
            assertTrue(restore(batch, recipe).finish(inventory.build()));
            assertEquals(batchIndex + 1, a.countItemMeta(Items.GOLD_INGOT, 0));
            assertEquals(batchIndex + 1, b.countItemMeta(Items.IRON_INGOT, 0));
            assertEquals(batchIndex == 0 ? 3 : 64, a.countItemMeta(Items.EMERALD, 0));
            assertEquals(0, b.countItemMeta(Items.EMERALD, 0));
            assertTrue(out.getStackInSlot(0).isEmpty());
        }
    }
}
