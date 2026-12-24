package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.recipe.*;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.*;
import com.shiver.mmceu.hatch.storage.*;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.ParallelRecipeSolver.Match;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static org.junit.Assert.*;

public class ParallelSolverTransactionTest {
    private static final ResourceLocation MACHINE = new ResourceLocation("mmceu:test_controller");
    private static final ResourceTypeRegistry TYPES = new ResourceTypeRegistry();
    private static final String ORE = "mmceu4aIron";
    private final ModifierLedger modifiers = new ModifierLedger(3, () -> {});
    private final ParallelRecipeSolver solver = new ParallelRecipeSolver();

    @BeforeClass public static void init() {
        Bootstrap.register();
        BuiltinResources.registerAll(TYPES);
        OreDictionary.registerOre(ORE, new ItemStack(Items.IRON_INGOT));
        OreDictionary.registerOre(ORE, new ItemStack(Items.GOLD_INGOT));
        OreDictionary.registerOre("mmceu4aOnlyIron", new ItemStack(Items.IRON_INGOT));
    }

    private static CompiledRecipe.Builder recipe(String id) {
        return new CompiledRecipe.Builder(MACHINE, new ResourceLocation("mmceu", id));
    }
    private static RecipeRequirement<?, ?, ?> item(Item item, long n) {
        return new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(item, 0, n));
    }
    private static RecipeRequirement<?, ?, ?> water(long n) {
        return new RecipeRequirement<>(FLUID, INPUT, new FluidRequirementStack(FluidRegistry.WATER, n));
    }
    private static FlatItemStorage iron(int n) {
        FlatItemStorage items = new FlatItemStorage(2);
        items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, n));
        return items;
    }
    private static FlatFluidStorage tank(int amount) {
        FlatFluidStorage h = new FlatFluidStorage(1, 2000);
        h.fill(new FluidStack(FluidRegistry.WATER, amount), true);
        return h;
    }
    private RecipeQuery query(RecipeInventory inventory) {
        return new RecipeQuery(inventory, 0, 0, modifiers.resolved(), Integer.MAX_VALUE, false, ConditionContext.EMPTY);
    }
    private static RecipeInventory.Builder inventory() { return new RecipeInventory.Builder(TYPES); }

    @Test public void mergedWaterAndIndependentReservationsBothSpendTheSameTankOnce() {
        FlatFluidStorage h = tank(100);
        RecipeQuery q = query(inventory().add(FLUID, INPUT, "", 0, h).add(FLUID, INPUT, "", 0, h).build());
        CompiledRecipe merged = recipe("merged").add(water(100)).add(water(100)).build(TYPES::ordinalOf);
        assertEquals(1, merged.input(0).size());
        assertEquals(200, ((FluidRequirementStack) merged.input(0).get(0).stack).amount());
        CompiledRecipe separate = recipe("two").add(water(100))
                .add(new RecipeRequirement<>(FLUID, INPUT, new FluidRequirementStack(FluidRegistry.WATER, 100),
                        false, 1, "", false, false)).build(TYPES::ordinalOf);
        assertTrue(separate.hasOverlappingInputs);
        assertNull(solver.solve(merged, q));
        assertNull(solver.solve(separate, q));
        h.fill(new FluidStack(FluidRegistry.WATER, 100), true);
        assertEquals(1, solver.solve(merged, q).parallel);
        Match match = solver.solve(separate, q);
        assertEquals(1, match.parallel);
        assertTrue(match.execution().start());
        assertNull(h.getTankDirect(0));
    }

    @Test public void dictionaryAndExactKeysShareBalancesAndPreferRestrictedInputs() {
        FlatItemStorage items = iron(1);
        RecipeQuery q = query(inventory().add(ITEM, INPUT, "", 0, items).build());
        CompiledRecipe r = recipe("ore").add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(ORE, 1)))
                .add(item(Items.IRON_INGOT, 1)).build(TYPES::ordinalOf);
        assertNull(solver.solve(r, q));
        items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 5));
        assertEquals(2, solver.solve(r, q).parallel);
        items.setStackInSlot(1, new ItemStack(Items.GOLD_INGOT, 5));
        Match match = solver.solve(r, q);
        assertEquals(5, match.parallel);
        assertTrue(match.execution().start());
        assertTrue(items.getSlotDirect(0).isEmpty());
        assertTrue(items.getSlotDirect(1).isEmpty());
    }

    @Test public void overlappingOreAliasesReassignTheFlexibleLineBeforeCommitting() {
        FlatItemStorage items = iron(3);
        items.setStackInSlot(1, new ItemStack(Items.GOLD_INGOT, 2));
        CompiledRecipe r = recipe("aliases")
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(ORE, 1)))
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack("mmceu4aOnlyIron", 1)))
                .build(TYPES::ordinalOf);
        Match match = solver.solve(r, query(inventory().add(ITEM, INPUT, "", 0, items).build()));
        assertEquals(2, match.parallel);
        assertTrue(match.execution().start());
        assertEquals(1, items.countItemMeta(Items.IRON_INGOT, 0) + items.countItemMeta(Items.GOLD_INGOT, 0));
    }

    @Test public void longEnergyNeverNarrowsAndOverflowCannotTurnIntoFreeInputs() {
        LongEnergyStorage fe = new LongEnergyStorage(Long.MAX_VALUE);
        fe.setEnergyLong(12000000000L);
        RecipeQuery q = query(inventory().add(ENERGY, INPUT, "", 0, fe).build());
        CompiledRecipe r = recipe("fe").add(new RecipeRequirement<>(ENERGY, INPUT,
                new EnergyRequirementStack(4000000000L, false))).build(TYPES::ordinalOf);
        Match match = solver.solve(r, q);
        assertEquals(3, match.parallel);
        assertTrue(match.execution().start());
        assertEquals(0, fe.getEnergyLong());
        fe.setEnergyLong(Long.MAX_VALUE);
        assertNull(solver.solve(recipe("overflow").add(new RecipeRequirement<>(ENERGY, INPUT,
                new EnergyRequirementStack(Long.MAX_VALUE, false))).add(new RecipeRequirement<>(ENERGY, INPUT,
                new EnergyRequirementStack(1, false))).build(TYPES::ordinalOf), q));
    }

    @Test public void competingOutputsAndLateCapacityLossNeverPublishPartialProducts() {
        FlatItemStorage box = new FlatItemStorage(1);
        FlatFluidStorage fluid = new FlatFluidStorage(new int[]{150, 150}, true);
        RecipeInventory inv = inventory().add(ITEM, OUTPUT, "", 0, box).add(FLUID, OUTPUT, "", 0, fluid).build();
        RecipeRequirement<?, ?, ?> iron = new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1));
        RecipeRequirement<?, ?, ?> gold = new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1));
        RecipeRequirement<?, ?, ?> output = new RecipeRequirement<>(FLUID, OUTPUT, new FluidRequirementStack(FluidRegistry.WATER, 50));
        assertNull(solver.solve(recipe("compete").add(iron).add(gold).build(TYPES::ordinalOf), query(inv)));
        CompiledRecipe r = recipe("output").add(iron).add(output).add(output).build(TYPES::ordinalOf);
        assertEquals(1, r.output(1).size());
        Match m = solver.solve(r, query(inv));
        assertEquals(1, m.parallel);
        RecipeExecution execution = m.execution();
        assertTrue(execution.start());
        fluid.fill(new FluidStack(FluidRegistry.WATER, 100), true);
        assertFalse(execution.finish(inv));
        assertTrue(box.getSlotDirect(0).isEmpty());
        assertEquals(100, fluid.getTankDirect(0).amount);
        fluid.drain(100, true);
        assertTrue(execution.finish(inv));
        assertFalse(execution.finish(inv));
        assertEquals(1, box.getSlotDirect(0).getCount());
        assertEquals(100, fluid.getTankDirect(0).amount);
    }

    @Test public void commitExceptionRestoresEarlierItemFluidAndFailingEnergyInReverseOrder() {
        FlatItemStorage items = iron(1);
        FlatFluidStorage fluids = tank(100);
        LongEnergyStorage energy = new LongEnergyStorage(20);
        energy.setEnergyLong(20);
        StringBuilder order = new StringBuilder();
        items.setChangeListener(() -> order.append('I'));
        fluids.setChangeListener(() -> order.append('F'));
        energy.setChangeListener(() -> {
            order.append('E');
            if (energy.getEnergyLong() == 0) throw new IllegalStateException("commit failure");
        });
        RecipeInventory inv = inventory().add(ITEM, INPUT, "", 0, items).add(FLUID, INPUT, "", 0, fluids)
                .add(ENERGY, INPUT, "", 0, energy).build();
        CompiledRecipe r = recipe("rollback").add(item(Items.IRON_INGOT, 1)).add(water(100))
                .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(20, false))).build(TYPES::ordinalOf);
        RecipeExecution execution = solver.solve(r, query(inv)).execution();
        assertThrows(IllegalStateException.class, execution::start);
        assertEquals("IFEEFI", order.toString());
        assertEquals(1, items.getSlotDirect(0).getCount());
        assertEquals(100, fluids.getTankDirect(0).amount);
        assertEquals(20, energy.getEnergyLong());
    }

    @Test public void isolatedZeroCannotCombineWithOneAndGroupTwoWinsWithoutTouchingSharedIron() {
        FlatItemStorage first = iron(1), third = iron(1);
        FlatFluidStorage second = tank(100), thirdTank = tank(100);
        CompiledRecipe r = recipe("group").add(item(Items.IRON_INGOT, 1)).add(water(100)).build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(r));
        RecipeInventory.Builder separate = inventory().add(ITEM, INPUT, "", 0, false, first).add(FLUID, INPUT, "", 1, second);
        assertNull(book.find(query(separate.build()), null));
        RecipeInventory.Builder shared = inventory().add(ITEM, INPUT, "", 0, first).add(FLUID, INPUT, "", 1, second);
        assertEquals(1, book.find(query(shared.build()), null).group);
        for (RecipeInventory.Builder builder : Arrays.asList(shared, separate)) {
            Match m = book.find(query(builder.add(ITEM, INPUT, "", 2, third).add(FLUID, INPUT, "", 2, thirdTank).build()), null);
            assertEquals(2, m.group);
            if (builder == separate) assertTrue(m.execution().start());
        }
        assertEquals(1, first.getSlotDirect(0).getCount());
        assertEquals(100, second.getTankDirect(0).amount);
        assertTrue(third.getSlotDirect(0).isEmpty());
        assertNull(thirdTank.getTankDirect(0));
    }

    @Test public void sharedStockRaisesTheCapWithoutCountingTheSamePhysicalSourceTwice() {
        FlatItemStorage common = iron(4), local = iron(3);
        RecipeInventory inv = inventory().add(ITEM, INPUT, "", 0, common).add(ITEM, INPUT, "", 7, local)
                .add(ITEM, INPUT, "", 7, local).build();
        CompiledRecipe r = recipe("shared").add(item(Items.IRON_INGOT, 1)).build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(r));
        CompiledRecipeBook.Cache cache = new CompiledRecipeBook.Cache();
        assertEquals(7, book.find(query(inv), cache).parallel);
        Match cached = book.find(query(inv), cache);
        assertEquals(7, cached.parallel);
        assertTrue(cached.execution().start());
        assertTrue(common.getSlotDirect(0).isEmpty());
        assertTrue(local.getSlotDirect(0).isEmpty());
        assertNull(book.find(query(inv), cache));
    }

    @Test public void fluidListenerThrowingAfterSwapRestoresBothStores() {
        FlatFluidStorage fluid = tank(100);
        FlatItemStorage items = iron(1);
        fluid.setChangeListener(() -> {
            if (fluid.getTankDirect(0) == null) throw new IllegalStateException("post-swap listener");
        });
        RecipeInventory inv = inventory().add(ITEM, INPUT, "", 0, items).add(FLUID, INPUT, "", 0, fluid).build();
        CompiledRecipe r = recipe("swap").add(item(Items.IRON_INGOT, 1)).add(water(100)).build(TYPES::ordinalOf);
        RecipeExecution run = solver.solve(r, query(inv)).execution();
        assertThrows(IllegalStateException.class, run::start);
        assertEquals(100, fluid.getTankDirect(0).amount);
        assertEquals(1, items.getSlotDirect(0).getCount());
    }

    @Test public void zeroCostHooksAndDynamicCancellationBypassNegativeCaching() {
        RecipeInventory empty = inventory().build();
        CompiledRecipe zero = recipe("zero").parallel(7).add(item(Items.IRON_INGOT, 1)).build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(zero));
        CompiledRecipeBook.Cache cache = new CompiledRecipeBook.Cache();
        assertNull(book.find(query(empty), cache));
        modifiers.set(ModifierLedger.Layer.UPGRADE, 10, new ModifierLedger.Factor(0, 0, 1, 1));
        Match free = book.find(query(empty), cache);
        assertEquals(7, free.parallel);
        assertTrue(free.execution().start());
        modifiers.set(ModifierLedger.Layer.UPGRADE, 10, null);
        FlatItemStorage supplement = iron(5);
        AtomicBoolean allow = new AtomicBoolean();
        CompiledRecipe hook = recipe("hook").duration(10).add(item(Items.IRON_INGOT, 2)).add(water(50)).preCheck(ctx -> {
            if (!allow.get()) { ctx.cancel("locked"); return; }
            assertFalse(ctx.inputsMutated());
            ctx.supply(ITEM, "", supplement);
            ctx.multiply(FLUID, 0, 1, 0.5);
            assertTrue(ctx.inputsMutated() && ctx.modifiersMutated());
        }).build(TYPES::ordinalOf);
        book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(hook));
        assertNull(book.find(query(empty), cache));
        allow.set(true);
        Match match = book.find(query(empty), cache);
        assertEquals(2, match.parallel);
        assertEquals(5, match.duration);
        assertTrue(match.execution().start());
        assertEquals(1, supplement.getSlotDirect(0).getCount());
        assertEquals(0, cache.l2Hits());
    }

    @Test public void selectorsNbtAndCatalystsAreNotMergedOrConsumedTwice() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("tier", 2);
        ItemStack stack = new ItemStack(Items.IRON_INGOT, 4);
        stack.setTagCompound(tag);
        FlatItemStorage a = iron(8), b = iron(1);
        b.setStackInSlot(0, stack);
        CompiledRecipe r = recipe("tags").add(new RecipeRequirement<>(ITEM, INPUT,
                new ItemRequirementStack(Items.IRON_INGOT, 0, tag, 2), false, 1, "b", true, false))
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1),
                        false, 0, "a", true, false)).build(TYPES::ordinalOf);
        assertEquals(2, r.input(0).size());
        assertNull(solver.solve(r, query(inventory().add(ITEM, INPUT, "a", 0, b).build())));
        Match match = solver.solve(r, query(inventory().add(ITEM, INPUT, "a", 0, a).add(ITEM, INPUT, "b", 0, b).build()));
        assertEquals(2, match.parallel);
        assertTrue(match.execution().start());
        assertEquals(8, a.getSlotDirect(0).getCount());
        assertTrue(b.getSlotDirect(0).isEmpty());
    }

    private static TileController attach(ControllerFixture f, int i, CompiledRecipeDriver driver) {
        TileController tile = new TileController(f.definition, EnumFacing.NORTH, f.types, driver);
        tile.setPos(new BlockPos(64 * i, 0, 0));
        tile.attach(f.scheduler, f.index, f);
        return tile;
    }

    @Test(timeout = 15000) public void twoRealControllersRaceOneInputAndRejectAModeChangeDuringSearch() throws Exception {
        try (ControllerFixture f = new ControllerFixture(2, 1, 6)) {
            f.hatches[1] = f.hatches[0];
            FlatItemStorage items = f.hatches[0].storage.getItems();
            items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
            CompiledRecipe r = recipe("race").modes(1).duration(3).add(item(Items.IRON_INGOT, 1))
                    .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                    .build(f.types::ordinalOf);
            CompiledRecipeBook book = new CompiledRecipeBook(f.types, MACHINE, Collections.singletonList(r));
            CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
            TileController first = attach(f, 0, new CompiledRecipeDriver(book) {
                @Override public Callable<CommitProposal> search(SearchProposal input) {
                    Callable<CommitProposal> job = super.search(input);
                    return () -> {
                        entered.countDown();
                        if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("gate timeout");
                        return job.call();
                    };
                }
            });
            TileController second = attach(f, 1, new CompiledRecipeDriver(book));
            f.form();
            f.scheduler.tick(1);
            assertTrue(entered.await(4, TimeUnit.SECONDS));
            first.selectMode(1);
            release.countDown();
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            assertFalse(first.slots().get(0).active());
            assertTrue(second.slots().get(0).active());
            assertEquals(0, items.countItemMeta(Items.IRON_INGOT, 0));
            f.scheduler.awaitIdle();
            f.scheduler.tick(5);
            assertEquals(1, items.countItemMeta(Items.GOLD_INGOT, 0));
            first.selectMode(0);
            f.hatches[0].tick = 6;
            items.setStackInSlot(1, new ItemStack(Items.IRON_INGOT));
            f.scheduler.tick(6);
            f.scheduler.awaitIdle();
            f.scheduler.tick(7);
            assertEquals(2, f.scheduler.stats().committedCount);
            assertEquals(0, items.countItemMeta(Items.IRON_INGOT, 0));
            f.scheduler.tick(10);
            assertEquals(2, items.countItemMeta(Items.GOLD_INGOT, 0));
            assertEquals(0, f.scheduler.searchErrors());
        }
    }

    @Test public void activePerTickBindingsSurviveReloadWithoutChargingStartupTwice() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            HybridMultiStorage h = f.hatches[0].storage;
            h.getEnergy().setEnergyLong(30);
            h.getFluids().fill(new FluidStack(FluidRegistry.WATER, 60), true);
            h.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
            CompiledRecipe r = recipe("tick").duration(3).add(item(Items.IRON_INGOT, 1))
                    .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(10, true), true, 1, "primary", true, false))
                    .add(new RecipeRequirement<>(FLUID, INPUT, new FluidRequirementStack(FluidRegistry.WATER, 20), true, 1, "primary", true, false))
                    .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                    .build(f.types::ordinalOf);
            CompiledRecipeBook book = new CompiledRecipeBook(f.types, MACHINE, Collections.singletonList(r));
            TileController tile = attach(f, 0, new CompiledRecipeDriver(book));
            f.form();
            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            f.scheduler.tick(3);
            assertEquals(20, h.getEnergy().getEnergyLong());
            NBTTagCompound data = tile.writeToNBT(new NBTTagCompound());
            tile.detach();
            tile = new TileController(f.definition, EnumFacing.NORTH, f.types, new CompiledRecipeDriver(book));
            tile.readFromNBT(data);
            tile.attach(f.scheduler, f.index, f);
            f.form();
            f.scheduler.tick(4);
            f.scheduler.tick(5);
            assertEquals(0, h.getEnergy().getEnergyLong());
            assertNull(h.getFluids().getTankDirect(0));
            assertEquals(1, h.getItems().countItemMeta(Items.GOLD_INGOT, 0));
            assertEquals(1, f.scheduler.stats().committedCount);
        }
    }

    @Test public void emptyItemsAndAlternativesDoNotGateFluidOnlyOrZeroCostRecipes() {
        FlatItemStorage empty = new FlatItemStorage(27);
        FlatFluidStorage fluid = tank(100);
        RecipeInventory inv = inventory().add(ITEM, INPUT, "", 0, empty).add(FLUID, INPUT, "", 0, fluid).build();
        CompiledRecipe plain = recipe("plain").add(item(Items.IRON_INGOT, 1)).build(TYPES::ordinalOf);
        ItemRequirementStack choice = new ItemRequirementStack(Arrays.asList(
                new ItemRequirementStack(Items.IRON_INGOT, 0, 1), new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)), 1);
        CompiledRecipe alternatives = recipe("array").add(new RecipeRequirement<>(ITEM, INPUT, choice)).build(TYPES::ordinalOf);
        CompiledRecipe liquid = recipe("liquid").add(water(100)).build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Arrays.asList(plain, alternatives, liquid));
        long before = empty.getRevision();
        assertNull(solver.solve(plain, query(inv)));
        assertNull(solver.solve(alternatives, query(inv)));
        assertSame(liquid, book.find(query(inv), null).recipe);
        assertEquals(100, fluid.getTankDirect(0).amount);
        assertEquals(before, empty.getRevision());
        for (CompiledRecipe r : Arrays.asList(plain, alternatives, liquid)) {
            modifiers.set(ModifierLedger.Layer.UPGRADE, 10, new ModifierLedger.Factor(r.input(0).ordinal, 0, 1, 1));
            Match free = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(r))
                    .find(query(inventory().build()), null);
            assertNotNull(free);
            assertTrue(free.execution().start());
        }
    }

    @Test public void sharedFluidCompletesOneGroupWithoutPoolingIsolatedGroupsAndDrainsLocalFirst() {
        FlatFluidStorage local = tank(40), shared = tank(70);
        CompiledRecipe r = recipe("mix").add(water(100)).build(TYPES::ordinalOf);
        RecipeInventory.Builder inv = inventory().add(FLUID, INPUT, "", 3, local);
        assertNull(solver.solve(r, query(inv.build())));
        assertNull(solver.solve(r, query(inv.add(FLUID, INPUT, "", 4, tank(60)).build())));
        Match m = solver.solve(r, query(inventory().add(FLUID, INPUT, "", 0, shared)
                .add(FLUID, INPUT, "", 3, local).build()));
        assertEquals(3, m.group);
        assertEquals(40, local.getTankDirect(0).amount);
        assertEquals(70, shared.getTankDirect(0).amount);
        assertTrue(m.execution().start());
        assertNull(local.getTankDirect(0));
        assertEquals(10, shared.getTankDirect(0).amount);
    }

    @Test public void liquidRequiresMatchingKindQuantityAndTagAndCachesStayInventoryLocal() {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("grade", 3);
        CompiledRecipe recipe = recipe("tagged").add(new RecipeRequirement<>(FLUID, INPUT,
                new FluidRequirementStack(FluidRegistry.WATER, data, 100))).build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(recipe));
        CompiledRecipeBook.Cache cache = new CompiledRecipeBook.Cache();
        for (FluidStack stack : Arrays.asList(new FluidStack(FluidRegistry.WATER, 100, data),
                new FluidStack(FluidRegistry.LAVA, 100, data), new FluidStack(FluidRegistry.WATER, 99, data),
                new FluidStack(FluidRegistry.WATER, 100), new FluidStack(FluidRegistry.WATER, 100, data))) {
            FlatFluidStorage tank = new FlatFluidStorage(1, 1000);
            tank.fill(stack, true);
            RecipeQuery q = query(inventory().add(FLUID, INPUT, "", 0, tank).build());
            boolean expected = stack.amount == 100 && stack.tag != null && stack.getFluid() == FluidRegistry.WATER;
            assertEquals(expected, book.find(q, cache) != null);
            assertEquals(expected, book.find(q, cache) != null);
            assertEquals(stack.amount, tank.getTankDirect(0).amount);
        }
    }

    @Test public void zeroRollSkipsEmptyInventoryButCustomRequirementStillUsesItsOwnCheck() {
        CompiledRecipe rolled = com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder
                .newBuilder("roll", MACHINE.toString(), 10)
                .item(new ItemRequirementStack(Items.IRON_INGOT, 0, 1), INPUT).setMinMaxAmount(0, 0)
                .definition().compile(TYPES);
        RecipeQuery empty = query(inventory().build());
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(rolled));
        assertTrue(book.find(empty, null).execution().start());
        CompiledRecipe custom = recipe("custom").add(new RecipeRequirement<>(ITEM, INPUT,
                new ItemRequirementStack(Items.IRON_INGOT, 0, 1), false, 1, "", false, false))
                .build(TYPES::ordinalOf);
        assertNull(solver.solve(custom, empty));
        assertNotNull(solver.solve(custom, query(inventory().add(ITEM, INPUT, "", 0, iron(1)).build())));
    }

    @Test public void emptyInputsReadOnceAndNeverProbeOutput() {
        class ItemsProbe extends net.minecraftforge.items.ItemStackHandler implements com.shiver.mmceu.api.resource.ResourceHandler {
            int reads;
            ItemsProbe() { super(27); }
            @Override public ItemStack getStackInSlot(int slot) { reads++; return super.getStackInSlot(slot); }
        }
        class TankProbe extends net.minecraftforge.fluids.FluidTank implements com.shiver.mmceu.api.resource.ResourceHandler {
            int reads;
            TankProbe() { super(1000); }
            @Override public net.minecraftforge.fluids.capability.IFluidTankProperties[] getTankProperties() {
                reads++;
                return super.getTankProperties();
            }
        }
        ItemsProbe items = new ItemsProbe();
        TankProbe input = new TankProbe(), output = new TankProbe();
        input.fill(new FluidStack(FluidRegistry.WATER, 99), true);
        RecipeInventory inv = inventory().add(ITEM, INPUT, "", 1, items)
                .add(FLUID, INPUT, "", 1, input).add(FLUID, OUTPUT, "", 1, output).build();
        RecipeRequirement<?, ?, ?> result = new RecipeRequirement<>(FLUID, OUTPUT,
                new FluidRequirementStack(FluidRegistry.LAVA, 1));
        for (RecipeRequirement<?, ?, ?> missing : Arrays.asList(water(100), item(Items.IRON_INGOT, 1),
                new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Collections.singletonList(
                        new ItemRequirementStack(Items.IRON_INGOT, 0, 1)), 1)))) {
            assertNull(solver.solve(recipe("empty").add(missing).add(result).build(TYPES::ordinalOf), query(inv)));
        }
        assertEquals(27, items.reads);
        assertEquals(1, input.reads);
        assertEquals(0, output.reads);
        assertEquals(99, input.getFluidAmount());
    }
}
