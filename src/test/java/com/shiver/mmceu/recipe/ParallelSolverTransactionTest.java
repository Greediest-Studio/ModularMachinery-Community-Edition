package com.shiver.mmceu.recipe;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.recipe.*;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.*;
import com.shiver.mmceu.hatch.storage.*;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.ParallelRecipeSolver.Match;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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

public class ParallelSolverTransactionTest {
    private static final ResourceLocation MACHINE = new ResourceLocation("mmceu:test_controller");
    private static final ResourceTypeRegistry TYPES = new ResourceTypeRegistry();
    private static final String ORE = "mmceu4aIron";
    private final ModifierLedger modifiers = new ModifierLedger(3, () -> {});
    private final ParallelRecipeSolver solver = new ParallelRecipeSolver();

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        BuiltinResources.registerAll(TYPES);
        OreDictionary.registerOre(ORE, new ItemStack(Items.IRON_INGOT));
        OreDictionary.registerOre(ORE, new ItemStack(Items.GOLD_INGOT));
        OreDictionary.registerOre("mmceu4aOnlyIron", new ItemStack(Items.IRON_INGOT));
    }

    @Test
    public void detachedOreEstimatesExpireWhenNewMembersAreRegistered() {
        String name = "mmceuLateOreTest";
        OreDictionary.registerOre(name, new ItemStack(Items.GOLD_INGOT));
        ItemRequirementStack ore = new ItemRequirementStack(name, 2);
        var requirement =
                new ItemRequirementStack(Arrays.asList(ore, new ItemRequirementStack(Items.DIAMOND, 0, 2)), 2);
        var recipe = recipe("late_ore")
                .add(new RecipeRequirement<>(ITEM, INPUT, requirement))
                .build(TYPES::ordinalOf);
        var book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(recipe));
        var inv = inventory().add(ITEM, INPUT, "", 0, iron(6)).build();
        var q = query(inv);
        var cache = new CompiledRecipeBook.Cache();
        assertNull(book.find(q, cache));
        assertFalse(ore.matches(new ItemStack(Items.IRON_INGOT)));
        var limits = new InputLimits(1, 1, q.cap, q.machineLimit, inv.revision(), q.modifiers, inv.identity);
        assertTrue(limits.valid(q));
        var iron = new ItemStack(Items.IRON_INGOT);
        OreDictionary.registerOre(name, iron);
        // The headless test bootstrap does not run Forge's mod subscriber discovery.
        com.shiver.mmceu.hatch.resource.OreMembership.registered(new OreDictionary.OreRegisterEvent(name, iron));
        assertFalse(limits.valid(q));
        assertEquals(3, book.find(q, cache).parallel);
        var fresh = new InputLimits(1, 1, q.cap, q.machineLimit, inv.revision(), q.modifiers, inv.identity);
        var candidates = book.shortlist(inv.snapshot(), 0, q.modifiers, q.cap, "", q.selections, null, fresh);
        assertEquals(3, fresh.get(0, 0, 1));
        q.limits = fresh;
        assertEquals(3, book.choose(q, candidates).parallel);
    }

    @Test
    public void firstWorkerMatchUsesPublishedOreKeysUntilRegistrationIsDelivered() throws Exception {
        String name = "mmceuPublishedOreTest";
        OreDictionary.registerOre(name, new ItemStack(Items.GOLD_INGOT));
        var ore = new ItemRequirementStack(name, 1);
        var choices = new ItemRequirementStack(Arrays.asList(ore, new ItemRequirementStack(Items.DIAMOND, 0, 1)), 1);
        var r = recipe("published_ore")
                .add(new RecipeRequirement<>(ITEM, INPUT, choices))
                .build(TYPES::ordinalOf);
        var book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(r));
        var inv = inventory().add(ITEM, INPUT, "", 0, iron(2)).build();
        var q = query(inv);
        var snapshot = inv.snapshot(book.inputTypes());
        var ledger = (ItemLedger) snapshot[0][TYPES.ordinalOf(ITEM)];
        var iron = new ItemStack(Items.IRON_INGOT);
        // Headless Forge does not deliver subscriber events. A lazy worker lookup would see this prematurely.
        OreDictionary.registerOre(name, iron);
        assertEquals(
                0L,
                java.util.concurrent.CompletableFuture.supplyAsync(() -> ledger.available(choices.withAmount(2)))
                        .get(10, TimeUnit.SECONDS)
                        .longValue());
        OreMembership.registered(new OreDictionary.OreRegisterEvent(name, iron));
        assertEquals(
                1L,
                java.util.concurrent.CompletableFuture.supplyAsync(
                                () -> book.shortlist(snapshot, 0, q.modifiers, 2)[0][0])
                        .get(10, TimeUnit.SECONDS)
                        .longValue());
    }

    @Test
    public void reusablePanelLimitsParallelismWithoutConsumptionUnlessFixed() {
        for (boolean fixed : new boolean[] {false, true}) {
            var panel = new RecipeRequirement<>(
                    ITEM, INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1), false, 0, "", true, false, fixed);
            var r = recipe("panel").parallel(4).add(panel).build(TYPES::ordinalOf);
            var input = iron(2);
            var inv = inventory().add(ITEM, INPUT, "", 0, input).build();
            var match = solver.solve(r, query(inv));
            assertEquals(fixed ? 4 : 2, match.parallel);
            assertTrue(match.execution().start());
            assertEquals(2, input.getSlotDirect(0).getCount());
        }
    }

    @Test
    public void furnaceExperienceSurvivesSaveAndIndependentExecutions() {
        var recipe = recipe("experience")
                .initialData(data -> data.setFloat("experience", .75f))
                .add(item(Items.IRON_INGOT, 1))
                .build(TYPES::ordinalOf);
        var inv = inventory().add(ITEM, INPUT, "", 0, iron(1)).build();
        var match = solver.solve(recipe, query(inv));
        assertNotNull(match);
        var batch = match.execution();
        batch.recipeData().setFloat("experience", 10);
        assertEquals(.75f, match.execution().recipeData().getFloat("experience"), 0);
        assertTrue(batch.start());
        NBTTagCompound saved = new NBTTagCompound();
        batch.save(saved);
        var restored = new RecipeExecution(recipe, batch.parallel, saved, TYPES);
        assertEquals(.75f, restored.recipeData().getFloat("experience"), 0);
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

    private static RecipeInventory.Builder inventory() {
        return new RecipeInventory.Builder(TYPES);
    }

    @Test
    public void durationRateIsFrozenForInputOutputAndRestoredBatches() {
        boolean previous = MMCEUConfig.current.server.enableDurationMultiplier;
        try {
            for (boolean enabled : new boolean[] {true, false}) {
                MMCEUConfig.current.server.enableDurationMultiplier = enabled;
                modifiers.set(ModifierLedger.Layer.UPGRADE, 1, new ModifierLedger.Factor(2, 1, 1, 0.5));
                CompiledRecipe r = RecipeBuilder.newBuilder("accelerated", MACHINE.toString(), 8)
                        .setParallelized(false)
                        .addEnergyPerTickInput(10)
                        .addEnergyPerTickOutput(3)
                        .definition()
                        .compile(TYPES);
                CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(r));
                int input = enabled ? 20 : 10, output = enabled ? 6 : 3;
                LongEnergyStorage in = new LongEnergyStorage(200), out = new LongEnergyStorage(100);
                RecipeInventory inv = inventory()
                        .add(ENERGY, INPUT, "", 0, in)
                        .add(ENERGY, OUTPUT, "", 0, out)
                        .build();
                in.setEnergyLong(9);
                assertNull(book.find(query(inv), null));
                in.setEnergyLong(10);
                assertNotNull(book.find(query(inv), null));
                in.setEnergyLong(input * 4);
                out.setEnergyLong(98);
                assertNull(book.find(query(inv), null));
                out.setEnergyLong(97);
                assertTrue(book.find(query(inv), null).execution().start());
                out.setEnergyLong(100 - output);
                Match match = book.find(query(inv), null);
                assertEquals(4, match.duration);
                assertEquals(1, match.parallel);
                RecipeExecution execution = match.execution();
                assertTrue(execution.start());
                NBTTagCompound data = new NBTTagCompound();
                data.setLong("Duration", match.duration);
                execution.save(data);
                MMCEUConfig.current.server.enableDurationMultiplier = !enabled;
                out.setEnergyLong(0);
                assertEquals(BlockingReason.NONE, execution.bind(inv).debit());
                assertEquals(input * 3, in.getEnergyLong());
                assertEquals(output, out.getEnergyLong());
                RecipeExecution restored = new RecipeExecution(r, 1, data, TYPES);
                ExecutionSlotPool.TickCost cost = restored.bind(inv);
                for (int tick = 1; tick < match.duration; tick++) {
                    assertEquals(BlockingReason.NONE, cost.debit());
                }
                assertEquals(0, in.getEnergyLong());
                assertEquals(output * 4, out.getEnergyLong());
            }
        } finally {
            MMCEUConfig.current.server.enableDurationMultiplier = previous;
        }
    }

    @Test
    public void startupAndTickEnergyShareABalanceButOnlyTheRateScales() {
        boolean previous = MMCEUConfig.current.server.enableDurationMultiplier;
        MMCEUConfig.current.server.enableDurationMultiplier = true;
        try {
            LongEnergyStorage buffer = new LongEnergyStorage(100);
            buffer.setEnergyLong(49);
            RecipeInventory inv = inventory().add(ENERGY, INPUT, "", 0, buffer).build();
            CompiledRecipe r = recipe("mixed")
                    .duration(8)
                    .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(5, false)))
                    .add(new RecipeRequirement<>(
                            ENERGY, INPUT, new EnergyRequirementStack(10, true), true, 1, "", true, false))
                    .build(TYPES::ordinalOf);
            modifiers.set(ModifierLedger.Layer.UPGRADE, 1, new ModifierLedger.Factor(2, 1, 1, 0.5));
            assertEquals(3, solver.solve(r, query(inv)).parallel);
            buffer.setEnergyLong(30);
            Match match = solver.solve(r, query(inv));
            assertEquals(2, match.parallel);
            RecipeExecution exec = match.execution();
            assertTrue(exec.start());
            assertEquals(20, buffer.getEnergyLong());
            assertEquals(BlockingReason.ENERGY_INSUFFICIENT, exec.bind(inv).debit());
            assertEquals(20, buffer.getEnergyLong());
            buffer.setEnergyLong(40);
            assertEquals(BlockingReason.NONE, exec.bind(inv).debit());
            assertEquals(0, buffer.getEnergyLong());
        } finally {
            MMCEUConfig.current.server.enableDurationMultiplier = previous;
        }
    }

    @Test
    public void addBeforeMultiplicationAndRoundOnlyOnce() {
        FlatItemStorage items = iron(10);
        RecipeInventory inv = inventory().add(ITEM, INPUT, "", 0, items).build();
        CompiledRecipe r = recipe("rounded")
                .duration(10)
                .add(item(Items.IRON_INGOT, 10))
                .preCheck(ctx -> {
                    ctx.multiply(ITEM, 0.5, 1, 0.5);
                    ctx.adjust(ITEM, true, 0.2, 0, 1);
                    ctx.adjust(ITEM, true, 0.6, 0, 1);
                    ctx.addDuration(0.2);
                    ctx.addDuration(0.6);
                })
                .build(TYPES::ordinalOf);
        Match match = solver.solve(r, query(inv));
        assertEquals(5, match.duration);
        assertEquals(2, match.parallel);
        assertTrue(match.execution().start());
        assertTrue(items.getSlotDirect(0).isEmpty());
    }

    @Test
    public void factorySharesBudgetAcrossRunningSlotsAndKeepsRemaindersStable() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 3, 6)) {
            CompiledRecipe r = recipe("factory").duration(20).parallel(6).build(f.types::ordinalOf);
            CompiledRecipeBook book = new CompiledRecipeBook(f.types, MACHINE, Collections.singletonList(r));
            var definition = f.definition;
            var behavior = new com.shiver.mmceu.structure.spec.MachineBehaviorSpec(
                    true, 10, 16, definition.behavior.failurePolicy, Collections.emptyList(), false, false);
            var factory = new com.shiver.mmceu.structure.spec.MachineDefinition(
                    definition.meta, definition.blueprint, behavior, definition.visual);
            TileController tile =
                    new TileController(factory, EnumFacing.NORTH, f.types, new CompiledRecipeDriver(book));
            tile.attach(f.scheduler, f.index, f);
            f.form();
            for (int tick = 1; tick <= 8; tick++) {
                f.scheduler.tick(tick);
                f.scheduler.awaitIdle();
            }
            assertEquals(6, tile.slots().get(0).parallelism());
            assertEquals(5, tile.slots().get(1).parallelism());
            assertEquals(1, tile.slots().get(2).parallelism());
            assertEquals(4, ExecutionSlotPool.availableParallelism(tile.slots(), 10, 0, true));
            assertEquals(3, ExecutionSlotPool.availableParallelism(tile.slots(), 10, 1, true));
            assertEquals(3, ExecutionSlotPool.availableParallelism(tile.slots(), 10, 2, true));
            tile.detach();
        }
    }

    @Test
    public void indexedSearchAdmitsInputsRoundedToZeroAndRechecksTheRateSetting() {
        boolean previous = MMCEUConfig.current.server.enableDurationMultiplier;
        try {
            MMCEUConfig.current.server.enableDurationMultiplier = true;
            modifiers.set(ModifierLedger.Layer.UPGRADE, 1, new ModifierLedger.Factor(0, 0.4, 1, 0.5));
            CompiledRecipe r = recipe("round_zero")
                    .duration(10)
                    .add(item(Items.IRON_INGOT, 1))
                    .add(new RecipeRequirement<>(
                            ENERGY, INPUT, new EnergyRequirementStack(10, true), true, 1, "power", true, false))
                    .build(TYPES::ordinalOf);
            LongEnergyStorage energy = new LongEnergyStorage(10);
            energy.setEnergyLong(10);
            RecipeInventory inv =
                    inventory().add(ENERGY, INPUT, "power", 0, energy).build();
            RecipeQuery q = query(inv);
            CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(r));
            CompiledRecipeBook.Cache cache = new CompiledRecipeBook.Cache();
            Match accelerated = book.find(q, cache);
            assertNotNull(accelerated);
            RecipeExecution startup = accelerated.execution();
            assertTrue(startup.start());
            assertEquals(BlockingReason.ENERGY_INSUFFICIENT, startup.bind(inv).debit());
            MMCEUConfig.current.server.enableDurationMultiplier = false;
            Match match = book.find(q, cache);
            assertEquals(1, match.parallel);
            RecipeExecution execution = match.execution();
            assertTrue(execution.start());
            assertEquals(BlockingReason.NONE, execution.bind(inv).debit());
            assertEquals(0, energy.getEnergyLong());
        } finally {
            MMCEUConfig.current.server.enableDurationMultiplier = previous;
        }
    }

    @Test
    public void mergedWaterAndIndependentReservationsBothSpendTheSameTankOnce() {
        FlatFluidStorage h = tank(100);
        RecipeQuery q = query(inventory()
                .add(FLUID, INPUT, "", 0, h)
                .add(FLUID, INPUT, "", 0, h)
                .build());
        CompiledRecipe merged = recipe("merged").add(water(100)).add(water(100)).build(TYPES::ordinalOf);
        assertEquals(1, merged.input(0).size());
        assertEquals(200, ((FluidRequirementStack) merged.input(0).get(0).stack).amount());
        CompiledRecipe separate = recipe("two")
                .add(water(100))
                .add(new RecipeRequirement<>(
                        FLUID, INPUT, new FluidRequirementStack(FluidRegistry.WATER, 100), false, 1, "", false, false))
                .build(TYPES::ordinalOf);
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

    @Test
    public void dictionaryAndExactKeysShareBalancesAndPreferRestrictedInputs() {
        FlatItemStorage items = iron(1);
        RecipeQuery q = query(inventory().add(ITEM, INPUT, "", 0, items).build());
        CompiledRecipe r = recipe("ore")
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(ORE, 1)))
                .add(item(Items.IRON_INGOT, 1))
                .build(TYPES::ordinalOf);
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

    @Test
    public void overlappingOreAliasesReassignTheFlexibleLineBeforeCommitting() {
        FlatItemStorage items = iron(3);
        items.setStackInSlot(1, new ItemStack(Items.GOLD_INGOT, 2));
        CompiledRecipe r = recipe("aliases")
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(ORE, 1)))
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack("mmceu4aOnlyIron", 1)))
                .build(TYPES::ordinalOf);
        Match match =
                solver.solve(r, query(inventory().add(ITEM, INPUT, "", 0, items).build()));
        assertEquals(2, match.parallel);
        assertTrue(match.execution().start());
        assertEquals(1, items.countItemMeta(Items.IRON_INGOT, 0) + items.countItemMeta(Items.GOLD_INGOT, 0));
    }

    @Test
    public void longEnergyNeverNarrowsAndOverflowCannotTurnIntoFreeInputs() {
        LongEnergyStorage fe = new LongEnergyStorage(Long.MAX_VALUE);
        fe.setEnergyLong(12000000000L);
        RecipeQuery q = query(inventory().add(ENERGY, INPUT, "", 0, fe).build());
        CompiledRecipe r = recipe("fe")
                .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(4000000000L, false)))
                .build(TYPES::ordinalOf);
        Match match = solver.solve(r, q);
        assertEquals(3, match.parallel);
        assertTrue(match.execution().start());
        assertEquals(0, fe.getEnergyLong());
        fe.setEnergyLong(Long.MAX_VALUE);
        assertNull(solver.solve(
                recipe("overflow")
                        .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(Long.MAX_VALUE, false)))
                        .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(1, false)))
                        .build(TYPES::ordinalOf),
                q));
    }

    @Test
    public void competingOutputsAndLateCapacityLossNeverPublishPartialProducts() {
        FlatItemStorage box = new FlatItemStorage(1);
        FlatFluidStorage fluid = new FlatFluidStorage(new int[] {150, 150}, true);
        RecipeInventory inv = inventory()
                .add(ITEM, OUTPUT, "", 0, box)
                .add(FLUID, OUTPUT, "", 0, fluid)
                .build();
        RecipeRequirement<?, ?, ?> iron =
                new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1));
        RecipeRequirement<?, ?, ?> gold =
                new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1));
        RecipeRequirement<?, ?, ?> output =
                new RecipeRequirement<>(FLUID, OUTPUT, new FluidRequirementStack(FluidRegistry.WATER, 50));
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

    @Test
    public void commitExceptionRestoresEarlierItemFluidAndFailingEnergyInReverseOrder() {
        FlatItemStorage items = iron(1);
        FlatFluidStorage fluids = tank(100);
        LongEnergyStorage energy = new LongEnergyStorage(20);
        energy.setEnergyLong(20);
        StringBuilder order = new StringBuilder();
        items.setChangeListener(() -> order.append('I'));
        fluids.setChangeListener(() -> order.append('F'));
        energy.setChangeListener(() -> {
            order.append('E');
            if (energy.getEnergyLong() == 0) {
                throw new IllegalStateException("commit failure");
            }
        });
        RecipeInventory inv = inventory()
                .add(ITEM, INPUT, "", 0, items)
                .add(FLUID, INPUT, "", 0, fluids)
                .add(ENERGY, INPUT, "", 0, energy)
                .build();
        CompiledRecipe r = recipe("rollback")
                .add(item(Items.IRON_INGOT, 1))
                .add(water(100))
                .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(20, false)))
                .build(TYPES::ordinalOf);
        RecipeExecution execution = solver.solve(r, query(inv)).execution();
        assertThrows(IllegalStateException.class, execution::start);
        assertEquals("IFEEFI", order.toString());
        assertEquals(1, items.getSlotDirect(0).getCount());
        assertEquals(100, fluids.getTankDirect(0).amount);
        assertEquals(20, energy.getEnergyLong());
    }

    @Test
    public void nativeOutputLimitMatchesReservationAcrossSlotLayoutsAndNbt() {
        java.util.Random random = new java.util.Random(0x7f046221L);
        for (int n = 0; n < 400; n++) {
            int cap = 1 + random.nextInt(32);
            int cost = 1 + random.nextInt(9);
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("variant", 2);
            ItemRequirementStack item = new ItemRequirementStack(Items.GOLD_INGOT, 0, n % 2 == 0 ? tag : null, cost);
            FlatItemStorage a = new FlatItemStorage(3, 16);
            FlatItemStorage b = new FlatItemStorage(2, 32);
            for (FlatItemStorage h : Arrays.asList(a, b)) {
                for (int i = 0; i < h.getSlots(); i++) {
                    int kind = random.nextInt(4);
                    if (kind == 0) continue;
                    ItemStack stack = new ItemStack(
                            kind == 1 ? Items.IRON_INGOT : Items.GOLD_INGOT, 1 + random.nextInt(h.getSlotLimit(i)));
                    if (kind == 2) stack.setTagCompound(tag.copy());
                    h.setStackInSlot(i, stack);
                }
            }
            int expected = ITEM.computeMaxOutputParallel(Collections.singletonList(item), cap, Arrays.asList(a, b));
            var storage = inventory()
                    .add(ITEM, OUTPUT, "", 0, a)
                    .add(ITEM, OUTPUT, "", 0, b)
                    .build();
            var product = recipe("product")
                    .parallel(cap)
                    .add(new RecipeRequirement<>(ITEM, OUTPUT, item))
                    .build(TYPES::ordinalOf);
            var match = solver.solve(product, query(storage));
            assertEquals("item layout " + n, expected, match == null ? 0 : match.parallel);

            FlatFluidStorage tank = tank(random.nextInt(2001));
            FluidRequirementStack fluid = new FluidRequirementStack(FluidRegistry.WATER, cost * 10);
            int waterCap = FLUID.computeMaxOutputParallel(
                    Collections.singletonList(fluid), cap, Collections.singletonList(tank));
            var liquid = recipe("liquid")
                    .parallel(cap)
                    .add(new RecipeRequirement<>(FLUID, OUTPUT, fluid))
                    .build(TYPES::ordinalOf);
            match = solver.solve(
                    liquid, query(inventory().add(FLUID, OUTPUT, "", 0, tank).build()));
            assertEquals("fluid layout " + n, waterCap, match == null ? 0 : match.parallel);

            LongEnergyStorage battery = new LongEnergyStorage(500, random.nextInt(128) + 1, 500, random.nextInt(501));
            EnergyRequirementStack power = new EnergyRequirementStack(cost, true);
            int powerCap = ENERGY.computeMaxOutputParallel(
                    Collections.singletonList(power), cap, Collections.singletonList(battery));
            var electricity = recipe("power")
                    .parallel(cap)
                    .add(new RecipeRequirement<>(ENERGY, OUTPUT, power, true, 1, "", true, false))
                    .build(TYPES::ordinalOf);
            match = solver.solve(
                    electricity,
                    query(inventory().add(ENERGY, OUTPUT, "", 0, battery).build()));
            assertEquals("energy layout " + n, powerCap, match == null ? 0 : match.parallel);
        }
    }

    @Test
    public void patternViewsExposeNativeHandlersAndKeepFrozenItemsAcrossEnergyChanges() {
        var table = new com.shiver.mmceu.compat.ae2.pattern.PatternSlotTable();
        table.sharedItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 3));
        table.singleItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 2));
        LongEnergyStorage energy = new LongEnergyStorage(100);
        var stock = inventory()
                .add(ITEM, HYBRID, "shared", 0, table.sharedItemHandler())
                .add(ITEM, INPUT, "alias", 0, table.sharedItemHandler())
                .add(ENERGY, INPUT, "", 0, energy)
                .build();
        int item = TYPES.ordinalOf(ITEM);
        var expected = Arrays.asList(table.sharedItems(), table.singleItems());
        assertEquals(expected, stock.scopes[0].handlers(item, true, ""));
        assertEquals(expected, stock.scopes[0].handlers(item, false, "shared"));
        var first = stock.snapshot()[0][item];
        assertEquals(5, ((ItemLedger) first).available(new ItemRequirementStack(Items.IRON_INGOT, 0, 1)));
        energy.setEnergyLong(3);
        stock.refresh();
        assertSame(first, stock.snapshot()[0][item]);
        table.singleItems().shrinkSlot(0, 1);
        stock.refresh();
        assertNotSame(first, stock.snapshot()[0][item]);
    }

    @Test
    public void frozenInputsAreIndependentOfLaterRefreshAndScratchDeductions() {
        FlatItemStorage a = iron(4), b = iron(3);
        LongEnergyStorage energy = new LongEnergyStorage(100);
        energy.setEnergyLong(12);
        RecipeInventory stock = inventory()
                .add(ITEM, INPUT, "", 1, a)
                .add(ITEM, INPUT, "", 2, b)
                .add(ENERGY, INPUT, "", 0, energy)
                .build();
        int item = TYPES.ordinalOf(ITEM), fe = TYPES.ordinalOf(ENERGY);
        var before = stock.snapshot();
        a.shrinkSlot(0, 2);
        energy.setEnergyLong(3);
        stock.refresh();
        var after = stock.snapshot();
        ItemRequirementStack one = new ItemRequirementStack(Items.IRON_INGOT, 0, 1);
        assertEquals(4, ITEM.computeMaxInputParallel(one, 10, before[0][item]));
        assertEquals(2, ITEM.computeMaxInputParallel(one, 10, after[0][item]));
        assertEquals(12, before[1][fe].available(ENERGY.id()));
        assertEquals(3, after[1][fe].available(ENERGY.id()));
        assertSame(before[1][item], after[1][item]);
        var scratch = ITEM.createLedgerView();
        before[1][item].copyResidualsTo(scratch);
        assertTrue(scratch.tryDeduct(one, 3));
        assertEquals(3, ITEM.computeMaxInputParallel(one, 10, after[1][item]));
    }

    @Test
    public void isolatedZeroCannotCombineWithOneAndGroupTwoWinsWithoutTouchingSharedIron() {
        FlatItemStorage first = iron(1), third = iron(1);
        FlatFluidStorage second = tank(100), thirdTank = tank(100);
        CompiledRecipe r =
                recipe("group").add(item(Items.IRON_INGOT, 1)).add(water(100)).build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(r));
        RecipeInventory.Builder separate =
                inventory().add(ITEM, INPUT, "", 0, false, first).add(FLUID, INPUT, "", 1, second);
        assertNull(book.find(query(separate.build()), null));
        RecipeInventory.Builder shared =
                inventory().add(ITEM, INPUT, "", 0, first).add(FLUID, INPUT, "", 1, second);
        assertEquals(1, book.find(query(shared.build()), null).group);
        for (RecipeInventory.Builder builder : Arrays.asList(shared, separate)) {
            Match m = book.find(
                    query(builder.add(ITEM, INPUT, "", 2, third)
                            .add(FLUID, INPUT, "", 2, thirdTank)
                            .build()),
                    null);
            assertEquals(2, m.group);
            if (builder == separate) {
                assertTrue(m.execution().start());
            }
        }
        assertEquals(1, first.getSlotDirect(0).getCount());
        assertEquals(100, second.getTankDirect(0).amount);
        assertTrue(third.getSlotDirect(0).isEmpty());
        assertNull(thirdTank.getTankDirect(0));
    }

    @Test
    public void sharedStockRaisesTheCapWithoutCountingTheSamePhysicalSourceTwice() {
        FlatItemStorage common = iron(4), local = iron(3);
        RecipeInventory inv = inventory()
                .add(ITEM, INPUT, "", 0, common)
                .add(ITEM, INPUT, "", 7, local)
                .add(ITEM, INPUT, "", 7, local)
                .build();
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

    @Test
    public void fluidListenerThrowingAfterSwapRestoresBothStores() {
        FlatFluidStorage fluid = tank(100);
        FlatItemStorage items = iron(1);
        fluid.setChangeListener(() -> {
            if (fluid.getTankDirect(0) == null) {
                throw new IllegalStateException("post-swap listener");
            }
        });
        RecipeInventory inv = inventory()
                .add(ITEM, INPUT, "", 0, items)
                .add(FLUID, INPUT, "", 0, fluid)
                .build();
        CompiledRecipe r =
                recipe("swap").add(item(Items.IRON_INGOT, 1)).add(water(100)).build(TYPES::ordinalOf);
        RecipeExecution run = solver.solve(r, query(inv)).execution();
        assertThrows(IllegalStateException.class, run::start);
        assertEquals(100, fluid.getTankDirect(0).amount);
        assertEquals(1, items.getSlotDirect(0).getCount());
    }

    @Test
    public void zeroCostHooksAndDynamicCancellationBypassNegativeCaching() {
        RecipeInventory empty = inventory().build();
        CompiledRecipe zero =
                recipe("zero").parallel(7).add(item(Items.IRON_INGOT, 1)).build(TYPES::ordinalOf);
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
        CompiledRecipe hook = recipe("hook")
                .duration(10)
                .add(item(Items.IRON_INGOT, 2))
                .add(water(50))
                .preCheck(ctx -> {
                    if (!allow.get()) {
                        ctx.cancel("locked");
                        return;
                    }
                    assertFalse(ctx.inputsMutated());
                    ctx.supply(ITEM, "", supplement);
                    ctx.multiply(FLUID, 0, 1, 0.5);
                    assertTrue(ctx.inputsMutated() && ctx.modifiersMutated());
                })
                .build(TYPES::ordinalOf);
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

    @Test
    public void selectorsNbtAndCatalystsAreNotMergedOrConsumedTwice() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("tier", 2);
        ItemStack stack = new ItemStack(Items.IRON_INGOT, 4);
        stack.setTagCompound(tag);
        FlatItemStorage a = iron(8), b = iron(1);
        b.setStackInSlot(0, stack);
        CompiledRecipe r = recipe("tags")
                .add(new RecipeRequirement<>(
                        ITEM, INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, tag, 2), false, 1, "b", true, false))
                .add(new RecipeRequirement<>(
                        ITEM, INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1), false, 0, "a", true, false))
                .build(TYPES::ordinalOf);
        assertEquals(2, r.input(0).size());
        assertNull(solver.solve(r, query(inventory().add(ITEM, INPUT, "a", 0, b).build())));
        Match match = solver.solve(
                r,
                query(inventory()
                        .add(ITEM, INPUT, "a", 0, a)
                        .add(ITEM, INPUT, "b", 0, b)
                        .build()));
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

    @Test(timeout = 15000)
    public void twoRealControllersRaceOneInputAndRejectAModeChangeDuringSearch() throws Exception {
        try (ControllerFixture f = new ControllerFixture(2, 1, 6)) {
            f.hatches[1] = f.hatches[0];
            FlatItemStorage items = f.hatches[0].storage.getItems();
            items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
            CompiledRecipe r = recipe("race")
                    .modes(1)
                    .duration(3)
                    .add(item(Items.IRON_INGOT, 1))
                    .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                    .build(f.types::ordinalOf);
            CompiledRecipeBook book = new CompiledRecipeBook(f.types, MACHINE, Collections.singletonList(r));
            CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
            TileController first = attach(f, 0, new CompiledRecipeDriver(book) {
                @Override
                public Callable<CommitProposal> search(SearchProposal input) {
                    Callable<CommitProposal> job = super.search(input);
                    return () -> {
                        entered.countDown();
                        if (!release.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("gate timeout");
                        }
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

    @Test
    public void activePerTickBindingsSurviveReloadWithoutChargingStartupTwice() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            HybridMultiStorage h = f.hatches[0].storage;
            h.getEnergy().setEnergyLong(30);
            h.getFluids().fill(new FluidStack(FluidRegistry.WATER, 60), true);
            h.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
            CompiledRecipe r = recipe("tick")
                    .duration(3)
                    .add(item(Items.IRON_INGOT, 1))
                    .add(new RecipeRequirement<>(
                            ENERGY, INPUT, new EnergyRequirementStack(10, true), true, 1, "primary", true, false))
                    .add(new RecipeRequirement<>(
                            FLUID,
                            INPUT,
                            new FluidRequirementStack(FluidRegistry.WATER, 20),
                            true,
                            1,
                            "primary",
                            true,
                            false))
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

    @Test
    public void emptyItemsAndAlternativesDoNotGateFluidOnlyOrZeroCostRecipes() {
        FlatItemStorage empty = new FlatItemStorage(27);
        FlatFluidStorage fluid = tank(100);
        RecipeInventory inv = inventory()
                .add(ITEM, INPUT, "", 0, empty)
                .add(FLUID, INPUT, "", 0, fluid)
                .build();
        CompiledRecipe plain = recipe("plain").add(item(Items.IRON_INGOT, 1)).build(TYPES::ordinalOf);
        ItemRequirementStack choice = new ItemRequirementStack(
                Arrays.asList(
                        new ItemRequirementStack(Items.IRON_INGOT, 0, 1),
                        new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)),
                1);
        CompiledRecipe alternatives = recipe("array")
                .add(new RecipeRequirement<>(ITEM, INPUT, choice))
                .build(TYPES::ordinalOf);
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

    @Test
    public void sharedFluidCompletesOneGroupWithoutPoolingIsolatedGroupsAndDrainsLocalFirst() {
        FlatFluidStorage local = tank(40), shared = tank(70);
        CompiledRecipe r = recipe("mix").add(water(100)).build(TYPES::ordinalOf);
        RecipeInventory.Builder inv = inventory().add(FLUID, INPUT, "", 3, local);
        assertNull(solver.solve(r, query(inv.build())));
        assertNull(solver.solve(r, query(inv.add(FLUID, INPUT, "", 4, tank(60)).build())));
        Match m = solver.solve(
                r,
                query(inventory()
                        .add(FLUID, INPUT, "", 0, shared)
                        .add(FLUID, INPUT, "", 3, local)
                        .build()));
        assertEquals(3, m.group);
        assertEquals(40, local.getTankDirect(0).amount);
        assertEquals(70, shared.getTankDirect(0).amount);
        assertTrue(m.execution().start());
        assertNull(local.getTankDirect(0));
        assertEquals(10, shared.getTankDirect(0).amount);
    }

    @Test
    public void liquidRequiresMatchingKindQuantityAndTagAndCachesStayInventoryLocal() {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("grade", 3);
        CompiledRecipe recipe = recipe("tagged")
                .add(new RecipeRequirement<>(FLUID, INPUT, new FluidRequirementStack(FluidRegistry.WATER, data, 100)))
                .build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(recipe));
        CompiledRecipeBook.Cache cache = new CompiledRecipeBook.Cache();
        for (FluidStack stack : Arrays.asList(
                new FluidStack(FluidRegistry.WATER, 100, data),
                new FluidStack(FluidRegistry.LAVA, 100, data),
                new FluidStack(FluidRegistry.WATER, 99, data),
                new FluidStack(FluidRegistry.WATER, 100),
                new FluidStack(FluidRegistry.WATER, 100, data))) {
            FlatFluidStorage tank = new FlatFluidStorage(1, 1000);
            tank.fill(stack, true);
            RecipeQuery q = query(inventory().add(FLUID, INPUT, "", 0, tank).build());
            boolean expected = stack.amount == 100 && stack.tag != null && stack.getFluid() == FluidRegistry.WATER;
            assertEquals(expected, book.find(q, cache) != null);
            assertEquals(expected, book.find(q, cache) != null);
            assertEquals(stack.amount, tank.getTankDirect(0).amount);
        }
    }

    @Test
    public void zeroRollSkipsEmptyInventoryButCustomRequirementStillUsesItsOwnCheck() {
        CompiledRecipe rolled = com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder.newBuilder(
                        "roll", MACHINE.toString(), 10)
                .item(new ItemRequirementStack(Items.IRON_INGOT, 0, 1), INPUT)
                .setMinMaxAmount(0, 0)
                .definition()
                .compile(TYPES);
        RecipeQuery empty = query(inventory().build());
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(rolled));
        assertTrue(book.find(empty, null).execution().start());
        CompiledRecipe custom = recipe("custom")
                .add(new RecipeRequirement<>(
                        ITEM, INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1), false, 1, "", false, false))
                .build(TYPES::ordinalOf);
        assertNull(solver.solve(custom, empty));
        assertNotNull(solver.solve(
                custom, query(inventory().add(ITEM, INPUT, "", 0, iron(1)).build())));
    }

    private static final class ItemsProbe extends net.minecraftforge.items.ItemStackHandler
            implements com.shiver.mmceu.api.resource.ResourceHandler {
        int reads;

        ItemsProbe() {
            super(27);
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            reads++;
            return super.getStackInSlot(slot);
        }
    }

    private static final class TankProbe extends net.minecraftforge.fluids.FluidTank
            implements com.shiver.mmceu.api.resource.ResourceHandler {
        int reads;

        TankProbe() {
            super(1000);
        }

        @Override
        public net.minecraftforge.fluids.capability.IFluidTankProperties[] getTankProperties() {
            reads++;
            return super.getTankProperties();
        }
    }

    @Test
    public void emptyInputsReadOnceAndNeverProbeOutput() {
        ItemsProbe items = new ItemsProbe();
        TankProbe input = new TankProbe(), output = new TankProbe();
        input.fill(new FluidStack(FluidRegistry.WATER, 99), true);
        RecipeInventory inv = inventory()
                .add(ITEM, INPUT, "", 1, items)
                .add(FLUID, INPUT, "", 1, input)
                .add(FLUID, OUTPUT, "", 1, output)
                .build();
        RecipeRequirement<?, ?, ?> result =
                new RecipeRequirement<>(FLUID, OUTPUT, new FluidRequirementStack(FluidRegistry.LAVA, 1));
        for (RecipeRequirement<?, ?, ?> missing : Arrays.asList(
                water(100),
                item(Items.IRON_INGOT, 1),
                new RecipeRequirement<>(
                        ITEM,
                        INPUT,
                        new ItemRequirementStack(
                                Collections.singletonList(new ItemRequirementStack(Items.IRON_INGOT, 0, 1)), 1)))) {
            assertNull(solver.solve(recipe("empty").add(missing).add(result).build(TYPES::ordinalOf), query(inv)));
        }
        assertEquals(27, items.reads);
        assertEquals(1, input.reads);
        assertEquals(0, output.reads);
        assertEquals(99, input.getFluidAmount());
    }

    @Test
    public void scaledTriggersRearmOnlyOnRetreatAndRememberPaidLinesAfterLoad() {
        LongEnergyStorage buffer = new LongEnergyStorage(100);
        buffer.setEnergyLong(100);
        RecipeInventory inv = inventory().add(ENERGY, INPUT, "", 0, buffer).build();
        modifiers.set(ModifierLedger.Layer.UPGRADE, 8, new ModifierLedger.Factor(2, 1, 1, .5));
        CompiledRecipe r = recipe("trigger")
                .duration(10)
                .parallel(1)
                .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(10, false))
                        .withExecutionOptions(false, 4, false, false))
                .add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(2, false))
                        .withExecutionOptions(false, 4, true, false))
                .build(TYPES::ordinalOf);
        RecipeExecution batch = solver.solve(r, query(inv)).execution();
        assertTrue(batch.start());
        assertEquals(5, batch.duration);
        batch.executeTriggers(inv, 1);
        assertEquals(100, buffer.getEnergyLong());
        assertEquals(BlockingReason.NONE, batch.executeTriggers(inv, 2));
        batch.executeTriggers(inv, 2);
        batch.executeTriggers(inv, 4);
        assertEquals(88, buffer.getEnergyLong());
        NBTTagCompound saved = new NBTTagCompound();
        saved.setLong("Duration", 5);
        batch.save(saved);
        RecipeExecution restored = new RecipeExecution(r, 1, saved, TYPES);
        restored.executeTriggers(inv, 2);
        assertEquals(88, buffer.getEnergyLong());
        restored.progressChanged(1, 5);
        restored.executeTriggers(inv, 2);
        assertEquals(86, buffer.getEnergyLong());
    }

    @Test
    public void tickChanceIsIndependentAndBlockedOutputRollSurvivesSave() {
        LongEnergyStorage buffer = new LongEnergyStorage(400);
        buffer.setEnergyLong(400);
        LongEnergyStorage output = new LongEnergyStorage(1);
        RecipeInventory inv = inventory()
                .add(ENERGY, INPUT, "", 0, buffer)
                .add(ENERGY, OUTPUT, "", 0, output)
                .build();
        CompiledRecipe r = recipe("chance")
                .duration(300)
                .parallel(1)
                .add(new RecipeRequirement<>(
                        ENERGY, INPUT, new EnergyRequirementStack(1, true), true, .5f, "", true, false))
                .add(new RecipeRequirement<>(
                        ENERGY, OUTPUT, new EnergyRequirementStack(1, false), false, .5f, "", true, false))
                .build(TYPES::ordinalOf);
        RecipeExecution batch = solver.solve(r, query(inv)).execution();
        assertTrue(batch.start());
        ExecutionSlotPool.TickCost cost = batch.bind(inv);
        for (int i = 0; i < 256; i++) {
            assertEquals(BlockingReason.NONE, cost.debit());
        }
        assertTrue(buffer.getEnergyLong() > 144 && buffer.getEnergyLong() < 400);
        output.setEnergyLong(1);
        assertFalse(batch.finish(inv, ResultChance.GUARANTEED));
        NBTTagCompound data = new NBTTagCompound();
        data.setLong("Duration", 300);
        batch.save(data);
        RecipeExecution restored = new RecipeExecution(r, 1, data, TYPES);
        output.setEnergyLong(0);
        assertTrue(restored.finish(inv, new ResultChance(0) {
            @Override
            public boolean canWork(float chance) {
                throw new AssertionError("rerolled");
            }
        }));
        assertEquals(1, output.getEnergyLong());
    }

    @Test
    public void tickFluidUsesPartialNbtAndTransactionalFailuresReportTheCorrectSide() {
        NBTTagCompound filter = new NBTTagCompound();
        filter.setInteger("grade", 4);
        NBTTagCompound supplied = filter.copy();
        supplied.setString("source", "test");
        FlatFluidStorage tank = new FlatFluidStorage(1, 1000);
        tank.fill(new FluidStack(FluidRegistry.WATER, 15, supplied), true);
        RecipeInventory inv = inventory().add(FLUID, INPUT, "", 0, tank).build();
        CompiledRecipe r = recipe("tagged")
                .parallel(1)
                .add(new RecipeRequirement<>(
                        FLUID,
                        INPUT,
                        new FluidRequirementStack(FluidRegistry.WATER, filter, 10),
                        true,
                        1,
                        "",
                        false,
                        false))
                .build(TYPES::ordinalOf);
        RecipeExecution batch = solver.solve(r, query(inv)).execution();
        assertTrue(batch.start());
        ExecutionSlotPool.TickCost cost = batch.bind(inv);
        assertEquals(BlockingReason.NONE, cost.debit());
        assertEquals(5, tank.getTankDirect(0).amount);
        assertEquals(BlockingReason.MISSING_INPUT, cost.debit());
        for (int ignore = 0; ignore <= 2; ignore++) {
            LongEnergyStorage src = new LongEnergyStorage(10), dst = new LongEnergyStorage(10);
            src.setEnergyLong(10);
            RecipeInventory stores = inventory()
                    .add(ENERGY, INPUT, "", 0, src)
                    .add(ENERGY, OUTPUT, "", 0, dst)
                    .build();
            CompiledRecipe energy = RecipeBuilder.newBuilder("output", MACHINE.toString(), 10)
                    .addEnergyPerTickInput(10)
                    .addEnergyPerTickOutput(2)
                    .setIgnoreOutputCheck(ignore == 1)
                    .definition()
                    .compile(TYPES);
            RecipeQuery q = new RecipeQuery(stores, 0, 0, modifiers.resolved(), 1, ignore == 2, ConditionContext.EMPTY);
            RecipeExecution running = solver.solve(energy, q).execution();
            assertTrue(running.start());
            ExecutionSlotPool.TickCost tick = running.bind(stores);
            dst.setEnergyLong(10);
            assertEquals(ignore == 0 ? BlockingReason.OUTPUT_FULL : BlockingReason.NONE, tick.debit());
            assertEquals(ignore == 0 ? 10 : 0, src.getEnergyLong());
            src.setEnergyLong(0);
            assertEquals(BlockingReason.ENERGY_INSUFFICIENT, tick.debit());
        }
    }

    @Test
    public void singleGeneratorTickIsAtomicEvenWhenTheListenerFails() {
        LongEnergyStorage out = new LongEnergyStorage(100, 10, 0, 80);
        var inv = inventory().add(ENERGY, OUTPUT, "", 0, out).build();
        var r = recipe("single_generator")
                .parallel(1)
                .add(new RecipeRequirement<>(
                        ENERGY, OUTPUT, new EnergyRequirementStack(10, true), true, 1, "", true, false))
                .build(TYPES::ordinalOf);
        var work = solver.solve(r, query(inv)).execution();
        assertTrue(work.start());
        var cost = work.bind(inv);
        AtomicBoolean once = new AtomicBoolean(true);
        out.setChangeListener(() -> {
            if (once.getAndSet(false)) throw new IllegalStateException("listener failed");
        });
        assertThrows(IllegalStateException.class, cost::debit);
        assertEquals(80, out.getEnergyLong());
        assertEquals(BlockingReason.NONE, cost.debit());
        assertEquals(90, out.getEnergyLong());
        out.setEnergyLong(91);
        assertEquals(BlockingReason.OUTPUT_FULL, cost.debit());
        assertEquals(91, out.getEnergyLong());
    }

    @Test
    public void repeatedNativeEnergyTicksRespectLimitsAndRollbackBeforeRetry() {
        for (boolean producing : new boolean[] {false, true}) {
            LongEnergyStorage first = new LongEnergyStorage(100, 4, 4, 50);
            LongEnergyStorage second = new LongEnergyStorage(100, 6, 6, 50);
            var role = producing ? OUTPUT : INPUT;
            var inv = inventory()
                    .add(ENERGY, role, "", 0, first)
                    .add(ENERGY, role, "", 0, second)
                    .build();
            var r = recipe("native_energy")
                    .parallel(1)
                    .add(new RecipeRequirement<>(
                            ENERGY, role, new EnergyRequirementStack(10, true), true, 1, "", true, false))
                    .build(TYPES::ordinalOf);
            var work = solver.solve(r, query(inv)).execution();
            assertTrue(work.start());
            var bound = work.bind(inv);
            second.setEnergyLong(producing ? 95 : 5);
            assertEquals(producing ? BlockingReason.OUTPUT_FULL : BlockingReason.ENERGY_INSUFFICIENT, bound.debit());
            assertEquals(50, first.getEnergyLong());
            assertEquals(producing ? 95 : 5, second.getEnergyLong());
            second.setEnergyLong(50);
            AtomicBoolean once = new AtomicBoolean(true);
            second.setChangeListener(() -> {
                if (once.getAndSet(false)) throw new IllegalStateException("listener failed");
            });
            assertThrows(IllegalStateException.class, bound::debit);
            assertEquals(50, first.getEnergyLong());
            assertEquals(50, second.getEnergyLong());
            assertEquals(BlockingReason.NONE, bound.debit());
            assertEquals(BlockingReason.NONE, bound.debit());
            assertEquals(producing ? 58 : 42, first.getEnergyLong());
            assertEquals(producing ? 62 : 38, second.getEnergyLong());
        }
    }

    @Test
    public void groupMasksFilterAcrossWordsBeforeInputChecksAndInvalidateCache() {
        var modes =
                new com.shiver.mmceu.machine.mode.ModeState(Arrays.asList("a=0", "a=1", "b=0", "b=1", "b=2"), () -> {});
        java.util.Map<String, Integer> required = new java.util.LinkedHashMap<>();
        required.put("a", 1);
        required.put("b", 2);
        java.util.List<CompiledRecipe> recipes = new java.util.ArrayList<>();
        for (int i = 0; i < 130; i++) {
            recipes.add(recipe("both_" + i)
                    .controls(required, Collections.emptyList())
                    .build(TYPES::ordinalOf));
        }
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, recipes);
        CompiledRecipeBook.Cache cache = new CompiledRecipeBook.Cache();
        RecipeQuery q = query(inventory().build());
        modes.select("a", 1);
        q.selections = modes.snapshot();
        assertNull(book.find(q, cache));
        modes.select("b", 2);
        long[][] shortlist = book.shortlist(q.inventory.snapshot(), 0, q.modifiers, 1, "", q.selections, null);
        assertArrayEquals(new long[] {0, 0, 0}, shortlist[0]);
        q.selections = modes.snapshot();
        assertNotNull(book.find(q, cache));
        assertArrayEquals(
                new long[] {-1, -1, 3},
                book.shortlist(q.inventory.snapshot(), 0, q.modifiers, 1, "", q.selections, null)[0]);
        NBTTagCompound tag = new NBTTagCompound();
        modes.write(tag);
        modes.select("a", 0);
        assertEquals(2, modes.get("b"));
        modes.read(tag);
        assertEquals(1, modes.get("a"));
        assertEquals(2, modes.get("b"));
    }

    @Test
    public void ledgerRebindsRunningEnergyOnSpeedChangesAndHonorsAttemptFactors() throws Exception {
        boolean previous = MMCEUConfig.current.server.enableDurationMultiplier;
        MMCEUConfig.current.server.enableDurationMultiplier = true;
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            LongEnergyStorage energy = f.hatches[0].storage.getEnergy();
            energy.setEnergyLong(300);
            CompiledRecipe r = recipe("live")
                    .duration(20)
                    .parallel(1)
                    .preCheck(ctx -> ctx.multiply(ENERGY, 1, 1, .5))
                    .add(new RecipeRequirement<>(
                            ENERGY, INPUT, new EnergyRequirementStack(5, true), true, 1, "primary", true, false))
                    .build(f.types::ordinalOf);
            TileController tile = attach(
                    f,
                    0,
                    new CompiledRecipeDriver(new CompiledRecipeBook(f.types, MACHINE, Collections.singletonList(r))));
            f.form();
            for (int i = 1; i <= 3; i++) {
                f.scheduler.tick(i);
                f.scheduler.awaitIdle();
            }
            assertEquals(290, energy.getEnergyLong());
            tile.modifiers().set(ModifierLedger.Layer.UPGRADE, 5, new ModifierLedger.Factor(2, 1, 1, .5));
            assertEquals(5, tile.slots().get(0).durationTicks());
            f.scheduler.tick(4);
            assertEquals(270, energy.getEnergyLong());
            tile.modifiers().set(ModifierLedger.Layer.UPGRADE, 5, null);
            assertEquals(10, tile.slots().get(0).durationTicks());
            f.scheduler.tick(5);
            assertEquals(260, energy.getEnergyLong());
            assertEquals(3, tile.slots().get(0).elapsedTicks());
            tile.detach();
        } finally {
            MMCEUConfig.current.server.enableDurationMultiplier = previous;
        }
    }

    @Test
    public void subTickSpeedUsesTheMachineCeilingAndTruncatesEnergyBeforeParallel() {
        var buffer = new LongEnergyStorage(200);
        buffer.setEnergyLong(100);
        RecipeInventory inv = inventory().add(ENERGY, INPUT, "", 0, buffer).build();
        CompiledRecipe r = recipe("subtick")
                .duration(1)
                .parallel(10)
                .add(new RecipeRequirement<>(
                        ENERGY, INPUT, new EnergyRequirementStack(3, true), true, 1, "", true, false))
                .build(TYPES::ordinalOf);
        modifiers.set(ModifierLedger.Layer.UPGRADE, 1, new ModifierLedger.Factor(TYPES.ordinalOf(ENERGY), .5, 1, .25));
        RecipeQuery q = new RecipeQuery(inv, 0, 0, modifiers.resolved(), 2, false, ConditionContext.EMPTY);
        q.machineLimit = 6;
        Match match = solver.solve(r, q);
        assertEquals(1, match.duration);
        assertEquals(6, match.parallel);
        RecipeExecution exec = match.execution();
        assertTrue(exec.start());
        assertEquals(BlockingReason.NONE, exec.bind(inv).debit());
        assertEquals(94, buffer.getEnergyLong());
    }

    @Test
    public void ignoredOutputCanInsertLessThanASingleProduct() {
        FlatItemStorage target = new FlatItemStorage(1);
        target.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, 63));
        RecipeInventory inv = inventory().add(ITEM, OUTPUT, "", 0, target).build();
        var line = new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 4));
        CompiledRecipe r = recipe("partial")
                .duration(1)
                .parallel(2)
                .add(line.withExecutionOptions(false, 0, false, true))
                .build(TYPES::ordinalOf);
        var exec = solver.solve(r, query(inv)).execution();
        assertTrue(exec.start());
        assertTrue(exec.finish(inv));
        assertEquals(64, target.getSlotDirect(0).getCount());
    }

    @Test
    public void sharedTaggedStockUsesOneSnapshotAndKeepsSourceOffsets() {
        FlatItemStorage shared = iron(5);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("grade", 3);
        ItemStack tagged = new ItemStack(Items.DIAMOND, 5);
        tagged.setTagCompound(tag);
        shared.setStackInSlot(1, tagged);
        FlatItemStorage local = iron(2);
        var inv = inventory()
                .add(ITEM, INPUT, "local", 1, local)
                .add(ITEM, INPUT, "local", 2, iron(1))
                .add(ITEM, INPUT, "common", 0, shared)
                .add(ITEM, INPUT, "alias", 0, shared)
                .build();
        int item = TYPES.ordinalOf(ITEM);
        var before = inv.snapshot();
        assertEquals(2, before.length);
        var a = (ItemLedger) before[0][item];
        var b = (ItemLedger) before[1][item];
        assertNotNull(a.sharedInputs());
        assertSame(a.sharedInputs(), b.sharedInputs());
        assertEquals(3, a.entryCount());
        assertEquals(1, a.sourceAt(2));
        assertEquals(1, a.slotAt(2));
        var cost = new ItemRequirementStack(Items.DIAMOND, 0, tag, 1);
        assertEquals(5, a.available(cost));
        shared.shrinkSlot(1, 2);
        inv.refresh();
        var after = inv.snapshot();
        var changed = (ItemLedger) after[0][item];
        assertNotSame(a, changed);
        assertSame(changed.sharedInputs(), ((ItemLedger) after[1][item]).sharedInputs());
        assertEquals(3, changed.available(cost));
        assertEquals(5, a.available(cost));
        var scratch = ITEM.createLedgerView();
        changed.copyResidualsTo(scratch);
        assertTrue(scratch.tryDeduct(cost, 3));
        assertEquals(3, changed.available(cost));

        var r = recipe("labeled_inputs")
                .add(new RecipeRequirement<>(
                        ITEM, INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1), false, 1, "local", true, false))
                .add(new RecipeRequirement<>(ITEM, INPUT, cost, false, 1, "alias", true, false))
                .build(TYPES::ordinalOf);
        var book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(r));
        RecipeQuery q = query(inv);
        q.limits = new InputLimits(2, 1, q.cap, q.machineLimit, inv.revision(), q.modifiers, inv.identity);
        var candidates = book.shortlist(after, 0, q.modifiers, q.cap, "", q.selections, null, q.limits);
        Match result = book.choose(q, candidates);
        assertEquals(1, result.group);
        assertEquals(2, result.parallel);
        assertTrue(result.execution().start());
        assertTrue(local.getSlotDirect(0).isEmpty());
        assertEquals(5, shared.getSlotDirect(0).getCount());
        assertEquals(1, shared.getSlotDirect(1).getCount());
    }

    @Test
    public void combinedEstimateDoesNotReplaceLocalTieBreakOrDoubleCountAliases() {
        var common = iron(4);
        var preferred = iron(4);
        var inv = inventory()
                .add(ITEM, INPUT, "", 1, iron(1))
                .add(ITEM, INPUT, "", 2, preferred)
                .add(ITEM, INPUT, "", 3, common)
                .add(ITEM, INPUT, "", 0, common)
                .build();
        var r = recipe("prefer_local")
                .parallel(4)
                .add(item(Items.IRON_INGOT, 1))
                .build(TYPES::ordinalOf);
        var book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(r));
        var q = query(inv);
        var snapshots = inv.snapshot();
        assertEquals(3, snapshots.length);
        assertEquals(
                4,
                ((ItemLedger) snapshots[2][TYPES.ordinalOf(ITEM)])
                        .available(new ItemRequirementStack(Items.IRON_INGOT, 0, 1)));
        q.limits = new InputLimits(3, 1, q.cap, q.machineLimit, inv.revision(), q.modifiers, inv.identity);
        var candidates = book.shortlist(snapshots, 0, q.modifiers, q.cap, "", q.selections, null, q.limits);
        assertEquals(4, q.limits.get(0, 0, 1));
        Match result = book.choose(q, candidates);
        assertEquals(2, result.group);
        assertEquals(4, result.parallel);
        assertTrue(result.execution().start());
        assertTrue(preferred.getSlotDirect(0).isEmpty());
        assertEquals(4, common.getSlotDirect(0).getCount());
    }

    @Test
    public void rareAnchorFiltersBeforeAdvancedChecksAndExcludesDeferredInputs() {
        var spec = new ItemSpec(null, 1, 1, 0, 1, null, Collections.emptyList(), null, false, false);
        var rare = new ItemRequirementStack(Items.DIAMOND, 0, 1).withSpec(spec);
        var r = recipe("a_rare")
                .add(item(Items.IRON_INGOT, 1))
                .add(new RecipeRequirement<>(ITEM, INPUT, rare))
                .build(TYPES::ordinalOf);
        var common = recipe("b_common").add(item(Items.IRON_INGOT, 1)).build(TYPES::ordinalOf);
        var deferred = new RecipeRequirement<>(
                ITEM,
                INPUT,
                new ItemRequirementStack(Items.GOLD_INGOT, 0, 1),
                false,
                1,
                "",
                true,
                false,
                false,
                10,
                false,
                false);
        var later = recipe("c_deferred")
                .add(deferred)
                .add(item(Items.IRON_INGOT, 1))
                .build(TYPES::ordinalOf);
        var book = new CompiledRecipeBook(TYPES, MACHINE, Arrays.asList(r, common, later));
        var stock = iron(1);
        var inv = inventory().add(ITEM, INPUT, "", 0, stock).build();
        assertEquals(6L, book.shortlist(inv.snapshot(), 0, modifiers.resolved(), 1)[0][0]);
        stock.setStackInSlot(1, new ItemStack(Items.DIAMOND));
        inv.refresh();
        assertEquals(7L, book.shortlist(inv.snapshot(), 0, modifiers.resolved(), 1)[0][0]);
    }

    @Test
    public void oreIndexTracksOnlyMatchingNamesIncludingWildcardAlternatives() {
        String name = "mmceuPreciseIndex";
        var ore = new ItemRequirementStack(name, 1);
        var choices = new ItemRequirementStack(Arrays.asList(ore, new ItemRequirementStack(Items.APPLE, 0, 1)), 1)
                .withSpec(new ItemSpec(null, 1, 1, 0, 1, null, Collections.emptyList(), null, true, false));
        var recipe = recipe("choices")
                .add(new RecipeRequirement<>(ITEM, INPUT, choices))
                .build(TYPES::ordinalOf);
        var book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(recipe));
        assertSame(ore.oreMembership(), new ItemRequirementStack(new String(name), 3).oreMembership());
        assertSame(ore.oreMembership(), ore.withAmount(25).oreMembership());
        var stock = iron(1);
        stock.setStackInSlot(0, new ItemStack(Items.DYE, 1, 4));
        var inv = inventory().add(ITEM, INPUT, "", 0, stock).build();
        var snapshot = inv.snapshot();
        assertEquals(0L, book.shortlist(snapshot, 0, modifiers.resolved(), 1)[0][0]);
        var wildcard = new ItemStack(Items.DYE, 1, OreDictionary.WILDCARD_VALUE);
        OreMembership.registered(new OreDictionary.OreRegisterEvent("mmceuOtherOre", wildcard));
        assertEquals(0L, book.shortlist(snapshot, 0, modifiers.resolved(), 1)[0][0]);
        OreDictionary.registerOre(name, wildcard);
        OreMembership.registered(new OreDictionary.OreRegisterEvent(name, wildcard));
        assertEquals(1L, book.shortlist(snapshot, 0, modifiers.resolved(), 1)[0][0]);
        stock.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT));
        inv.refresh();
        assertEquals(0L, book.shortlist(inv.snapshot(), 0, modifiers.resolved(), 1)[0][0]);
    }

    @Test
    public void localProbeReusesItemAndFluidPrefixesAndKeepsSelectorsAndOutputs() {
        var items = new ItemsProbe();
        items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 3));
        var water = new TankProbe();
        water.fill(new FluidStack(FluidRegistry.WATER, 100), true);
        var output = iron(1);
        var shared = iron(4);
        var inv = inventory()
                .add(ITEM, INPUT, "local", 1, items)
                .add(ITEM, INPUT, "alias", 1, items)
                .add(FLUID, INPUT, "", 1, water)
                .add(ITEM, INPUT, "", 0, shared)
                .add(FLUID, INPUT, "", 0, tank(200))
                .add(ITEM, OUTPUT, "result", 0, output)
                .build();
        int itemReads = items.reads, fluidReads = water.reads;
        var local = inv.localScope(0);
        int item = TYPES.ordinalOf(ITEM), fluid = TYPES.ordinalOf(FLUID);
        assertEquals(3, ((ItemLedger) local.balances[item]).amountAt(0));
        assertEquals(1, ((ItemLedger) local.balances[item]).entryCount());
        assertEquals(100, local.balances[fluid].available(FluidRegistry.WATER));
        assertEquals(300, inv.scopes[0].balances[fluid].available(FluidRegistry.WATER));
        assertSame(items, local.handlers(item, true, "alias").get(0));
        assertSame(output, local.handlers(item, false, "result").get(0));
        assertEquals(itemReads, items.reads);
        assertEquals(fluidReads, water.reads);
        items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 2));
        water.drain(10, true);
        shared.extractItem(0, 1, false);
        inv.refresh();
        itemReads = items.reads;
        fluidReads = water.reads;
        assertSame(local, inv.localScope(0));
        assertEquals(2, ((ItemLedger) local.balances[item]).amountAt(0));
        assertEquals(90, local.balances[fluid].available(FluidRegistry.WATER));
        assertEquals(itemReads, items.reads);
        assertEquals(fluidReads, water.reads);
    }

    @Test
    public void missingLocalPowerSkipsImpossibleGroupsAndFreePowerKeepsTheLocalTieBreak() {
        int[] checks = {0};
        var condition = new RecipeCondition() {
            public boolean test(ConditionContext context) {
                checks[0]++;
                return true;
            }

            public String failureKey() {
                return "test";
            }
        };
        var power = new LongEnergyStorage(1000);
        power.setEnergyLong(1000);
        var preferred = iron(4);
        var common = iron(4);
        var inv = inventory()
                .add(ITEM, INPUT, "", 1, iron(1))
                .add(ITEM, INPUT, "", 2, preferred)
                .add(ITEM, INPUT, "", 0, common)
                .add(ENERGY, INPUT, "", 0, power)
                .build();
        var recipe = recipe("common_power")
                .parallel(4)
                .add(item(Items.IRON_INGOT, 1))
                .add(new RecipeRequirement<>(
                        ENERGY, INPUT, new EnergyRequirementStack(1, true), true, 1, "", true, false))
                .when(condition)
                .build(TYPES::ordinalOf);
        var book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(recipe));
        var q = query(inv);
        q.limits = new InputLimits(2, 1, q.cap, q.machineLimit, inv.revision(), q.modifiers, inv.identity);
        var candidates = book.shortlist(inv.snapshot(), 0, q.modifiers, q.cap, "", q.selections, null, q.limits);
        var paid = book.choose(q, candidates);
        assertEquals(1, paid.group);
        assertEquals(4, paid.parallel);
        assertEquals(1, checks[0]);

        var highCost = recipe("discounted_power")
                .parallel(4)
                .add(item(Items.IRON_INGOT, 1))
                .add(new RecipeRequirement<>(
                        ENERGY, INPUT, new EnergyRequirementStack(1, true), true, 1, "", true, false))
                .add(new RecipeRequirement<>(
                        ENERGY, INPUT, new EnergyRequirementStack(100, true), true, 1, "", true, false))
                .when(condition)
                .build(TYPES::ordinalOf);
        for (double multiplier : new double[] {0.75, 0.25}) {
            modifiers.set(
                    ModifierLedger.Layer.UPGRADE,
                    1,
                    new ModifierLedger.Factor(TYPES.ordinalOf(ENERGY), multiplier, 1, 1));
            checks[0] = 0;
            var discounted = solver.solve(highCost, query(inv));
            assertEquals(1, discounted.group);
            assertEquals(4, discounted.parallel);
            assertEquals(1, checks[0]);
        }
        for (double multiplier : new double[] {0, 0.75}) {
            modifiers.set(
                    ModifierLedger.Layer.UPGRADE,
                    1,
                    new ModifierLedger.Factor(TYPES.ordinalOf(ENERGY), multiplier, 1, 1));
            var free = solver.solve(recipe, query(inv));
            assertEquals(2, free.group);
            assertEquals(4, free.parallel);
        }
        modifiers.set(ModifierLedger.Layer.UPGRADE, 1, new ModifierLedger.Factor(TYPES.ordinalOf(ENERGY), 0.75, 1, 1));
        var delayed = new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(100, false))
                .withExecutionOptions(false, 2, false, false);
        for (boolean perTick : new boolean[] {false, true}) {
            var fractional = recipe("fractional_energy")
                    .parallel(4)
                    .add(item(Items.IRON_INGOT, 1))
                    .add(delayed)
                    .add(new RecipeRequirement<>(
                            ENERGY, INPUT, new EnergyRequirementStack(1, perTick), perTick, 1, "", true, false))
                    .when(condition)
                    .build(TYPES::ordinalOf);
            checks[0] = 0;
            var selected = solver.solve(fractional, query(inv));
            // A single 0.75 FE payment rounds up. Per-tick costs truncate, and a future trigger is not due.
            assertEquals(perTick ? 2 : 1, selected.group);
            assertEquals(perTick ? 2 : 1, checks[0]);
        }
        for (double add : new double[] {-90, -100}) {
            modifiers.set(
                    ModifierLedger.Layer.UPGRADE,
                    1,
                    new ModifierLedger.Factor(TYPES.ordinalOf(ENERGY), 0.75, 1, 1, 0, add, 0, 0, 0, 1, 1));
            checks[0] = 0;
            var discounted = solver.solve(highCost, query(inv));
            assertEquals(add == -100 ? 2 : 1, discounted.group);
            assertEquals(add == -100 ? 2 : 1, checks[0]);
        }
        var onlyLocal = inventory()
                .add(ITEM, INPUT, "", 1, preferred)
                .add(ENERGY, INPUT, "", 0, power)
                .build();
        var simple = recipe("only_local")
                .parallel(10)
                .add(item(Items.IRON_INGOT, 1))
                .when(condition)
                .build(TYPES::ordinalOf);
        checks[0] = 0;
        assertEquals(4, solver.solve(simple, query(onlyLocal)).parallel);
        assertEquals(1, checks[0]);
    }

    @Test
    public void expiredEmptyShortlistRunsAnotherWorkerBeforeConsumingNewOre() throws Exception {
        try (var f = new ControllerFixture(1, 1, 6)) {
            String name = "mmceuRescheduleOre";
            var recipe = recipe("late_ore")
                    .duration(5)
                    .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(name, 1)))
                    .build(f.types::ordinalOf);
            var book = new CompiledRecipeBook(f.types, MACHINE, Collections.singletonList(recipe));
            var items = f.hatches[0].storage.getItems();
            var iron = new ItemStack(Items.IRON_INGOT);
            items.setStackInSlot(0, iron.copy());
            var tile = attach(f, 0, new CompiledRecipeDriver(book));
            f.form();
            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            assertEquals(1, f.scheduler.stats().asyncSubmitted);
            OreDictionary.registerOre(name, iron);
            OreMembership.registered(new OreDictionary.OreRegisterEvent(name, iron));
            f.scheduler.tick(2);
            assertFalse(tile.slots().get(0).active());
            assertEquals(1, items.countItemMeta(Items.IRON_INGOT, 0));
            assertEquals(2, f.scheduler.stats().asyncSubmitted);
            f.scheduler.awaitIdle();
            f.scheduler.tick(3);
            assertTrue(tile.slots().get(0).active());
            assertEquals(0, items.countItemMeta(Items.IRON_INGOT, 0));
            assertEquals(1, f.scheduler.stats().committedCount);
            tile.detach();
        }
    }

    @Test
    public void unindexableOrZeroableLineDoesNotDisableOtherRequiredBucketIndices() throws Exception {
        CompiledRecipe mixed = recipe("mixed_zeroable")
                .add(new RecipeRequirement<>(
                        ITEM, INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 0), false, 1, "", true, true))
                .add(water(100))
                .build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(mixed));
        var alwaysField = CompiledRecipeBook.class.getDeclaredField("alwaysEvaluateMask");
        alwaysField.setAccessible(true);
        assertEquals(0L, ((long[]) alwaysField.get(book))[0] & 1L);

        RecipeInventory empty = inventory().build();
        long[][] emptyShortlist = book.shortlist(empty.snapshot(), 0, modifiers.resolved(), 1);
        assertEquals(0L, emptyShortlist[0][0]);

        RecipeInventory onlyWater =
                inventory().add(FLUID, INPUT, "", 0, tank(100)).build();
        long[][] waterShortlist = book.shortlist(onlyWater.snapshot(), 0, modifiers.resolved(), 1);
        assertEquals(1L, waterShortlist[0][0]);
        assertNotNull(book.find(query(onlyWater), null));
    }

    @Test
    public void fluidLedgerDeduplicatesLocalKeysAndOverlappingOresMergeCleanly() {
        FlatFluidStorage multiTank = new FlatFluidStorage(32, 1000);
        for (int i = 0; i < 32; i++) {
            multiTank.fill(new FluidStack(FluidRegistry.WATER, 1000), true);
        }
        FluidLedger ledger = FLUID.createLedgerView();
        FLUID.accumulateIntoLedger(multiTank, ledger);
        assertEquals(32, ledger.entryCount());
        assertEquals(1, ledger.localKeyCount());
        assertSame(FluidRegistry.WATER, ledger.localKeyAt(0));

        String oreA = "mmceuOverlapA", oreB = "mmceuOverlapB", oreC = "mmceuOverlapC";
        ItemStack ironStack = new ItemStack(Items.IRON_INGOT);
        OreDictionary.registerOre(oreA, ironStack);
        OreDictionary.registerOre(oreB, ironStack);
        OreDictionary.registerOre(oreC, ironStack);
        CompiledRecipe rA = recipe("ore_a")
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(oreA, 1)))
                .build(TYPES::ordinalOf);
        CompiledRecipe rB = recipe("ore_b")
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(oreB, 1)))
                .build(TYPES::ordinalOf);
        CompiledRecipe rC = recipe("ore_c")
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(oreC, 1)))
                .build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Arrays.asList(rA, rB, rC));
        RecipeInventory inv = inventory().add(ITEM, INPUT, "", 0, iron(1)).build();
        long[][] hits = book.shortlist(inv.snapshot(), 0, modifiers.resolved(), 1);
        assertEquals(0b111L, hits[0][0]);
    }

    @Test
    public void untrackedExternalSharedHandlerAccumulatesOnceAcrossIsolatedGroups() {
        int[] externalReads = {0};
        net.minecraftforge.fluids.FluidTank external = new net.minecraftforge.fluids.FluidTank(1000) {
            @Override
            public net.minecraftforge.fluids.capability.IFluidTankProperties[] getTankProperties() {
                externalReads[0]++;
                return super.getTankProperties();
            }
        };
        external.fill(new FluidStack(FluidRegistry.WATER, 200), true);
        FlatFluidStorage trackedShared = tank(300);
        RecipeInventory.Builder b =
                inventory().add(FLUID, INPUT, "", 0, trackedShared).add(FLUID, INPUT, "", 0, external);
        for (int g = 1; g <= 4; g++) {
            b.add(FLUID, INPUT, "", g, tank(50 * g));
            b.add(ITEM, INPUT, "", g, iron(1));
        }
        RecipeInventory inv = b.build();
        assertEquals(1, externalReads[0]);
        int fluidOrdinal = TYPES.ordinalOf(FLUID);
        for (int g = 0; g < 4; g++) {
            FluidLedger scopeLedger = (FluidLedger) inv.scopes[g].balances[fluidOrdinal];
            assertNotNull(scopeLedger.sharedInputs());
            assertEquals(500 + 50 * (g + 1), scopeLedger.available(FluidRegistry.WATER));
        }
        external.fill(new FluidStack(FluidRegistry.WATER, 100), true);
        inv.refresh();
        assertEquals(2, externalReads[0]);
        for (int g = 0; g < 4; g++) {
            FluidLedger scopeLedger = (FluidLedger) inv.scopes[g].balances[fluidOrdinal];
            assertEquals(600 + 50 * (g + 1), scopeLedger.available(FluidRegistry.WATER));
        }

        ResourceTypeRegistry gasTypes = new ResourceTypeRegistry();
        BuiltinResources.registerAll(gasTypes);
        var gasType = com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin.GAS;
        gasTypes.register(gasType);
        mekanism.api.gas.Gas gas = mekanism.api.gas.GasRegistry.getGas("mmceu_shared_gas_test");
        if (gas == null) {
            gas = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu_shared_gas_test", 0x336699));
        }
        var sharedGas = new com.shiver.mmceu.compat.mekanism.FlatGasStorage(1, 1000);
        sharedGas.fill(gas, 400, true);
        var localGas = new com.shiver.mmceu.compat.mekanism.FlatGasStorage(1, 1000);
        localGas.fill(gas, 150, true);
        RecipeInventory gasInv = new RecipeInventory.Builder(gasTypes)
                .add(gasType, INPUT, "", 0, sharedGas)
                .add(gasType, INPUT, "", 1, localGas)
                .add(ITEM, INPUT, "", 2, iron(1))
                .build();
        int gasOrd = gasTypes.ordinalOf(gasType);
        var g1 = (com.shiver.mmceu.compat.mekanism.GasLedger) gasInv.scopes[0].balances[gasOrd];
        var g2 = (com.shiver.mmceu.compat.mekanism.GasLedger) gasInv.scopes[1].balances[gasOrd];
        assertSame(g2, g1.sharedInputs());
        assertEquals(550, g1.available(gas));
        assertEquals(400, g2.available(gas));
    }

    @Test
    public void nonEnergyDiscountStillRestoresRequiredMaskAndSkipsLocalScopePass() {
        int[] checks = {0};
        RecipeCondition probe = new RecipeCondition() {
            @Override
            public boolean test(ConditionContext context) {
                checks[0]++;
                return true;
            }

            @Override
            public String failureKey() {
                return "probe";
            }
        };
        FlatFluidStorage sharedWater = tank(1000);
        RecipeInventory inv = inventory()
                .add(FLUID, INPUT, "", 0, sharedWater)
                .add(ITEM, INPUT, "", 1, iron(4))
                .add(ITEM, INPUT, "", 2, iron(2))
                .build();
        modifiers.set(ModifierLedger.Layer.UPGRADE, 99, new ModifierLedger.Factor(TYPES.ordinalOf(FLUID), 0.4, 1, 1));
        try {
            CompiledRecipe stillCostsFluid = recipe("fluid_discounted")
                    .parallel(4)
                    .add(item(Items.IRON_INGOT, 1))
                    .add(water(100))
                    .when(probe)
                    .build(TYPES::ordinalOf);
            checks[0] = 0;
            Match match = solver.solve(stillCostsFluid, query(inv));
            assertEquals(1, match.group);
            assertEquals(4, match.parallel);
            // Group 1 reaches parallelLimit on pass 1 without running pass 0 localScope.
            assertEquals(1, checks[0]);

            CompiledRecipe roundedToFree = recipe("fluid_free")
                    .parallel(4)
                    .add(item(Items.IRON_INGOT, 1))
                    .add(water(1))
                    .when(probe)
                    .build(TYPES::ordinalOf);
            checks[0] = 0;
            Match freeMatch = solver.solve(roundedToFree, query(inv));
            assertEquals(1, freeMatch.group);
            assertEquals(4, freeMatch.parallel);
            assertEquals(1, checks[0]);
        } finally {
            modifiers.set(ModifierLedger.Layer.UPGRADE, 99, null);
        }
    }

    @Test
    public void sharedSourceMarkingAndMagicAspectSharedSuffixesComposeCorrectly() {
        FlatFluidStorage sharedA = tank(300), sharedB = tank(200);
        // Group 1 aliases sharedB ahead of sharedA so its localPrefix falls back (-1); groups 2..3 reuse sharedScope.
        RecipeInventory inv = inventory()
                .add(FLUID, INPUT, "", 0, sharedA)
                .add(FLUID, INPUT, "", 0, sharedB)
                .add(FLUID, INPUT, "", 1, sharedB)
                .add(ITEM, INPUT, "", 1, iron(1))
                .add(ITEM, INPUT, "", 2, iron(2))
                .add(ITEM, INPUT, "", 3, iron(3))
                .build();
        int fluidOrd = TYPES.ordinalOf(FLUID);
        assertFalse(((BaseLedger<?, ?>) inv.scopes[0].balances[fluidOrd]).isSharedSource());
        assertTrue(((BaseLedger<?, ?>) inv.scopes[1].balances[fluidOrd]).isSharedSource());
        assertSame(inv.scopes[1].balances[fluidOrd], inv.scopes[2].balances[fluidOrd]);
        CompiledRecipe needBoth = recipe("shared_after_alias")
                .add(item(Items.IRON_INGOT, 3))
                .add(water(500))
                .build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Collections.singletonList(needBoth));
        assertEquals(3, book.find(query(inv), null).group);

        // Magic (STORED) and Aspect compose shared suffixes with zero-alloc localKeyCount; SHARED_WORLD stays unshared.
        ResourceTypeRegistry ext = new ResourceTypeRegistry();
        BuiltinResources.registerAll(ext);
        var mana = com.shiver.mmceu.compat.magic.MagicResourceType.of("mana");
        var will = com.shiver.mmceu.compat.magic.MagicResourceType.of("will");
        var aspect = com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType.INSTANCE;
        ext.register(mana);
        ext.register(will);
        ext.register(aspect);
        var sharedMana = (com.shiver.mmceu.compat.magic.StoredMagicBuffer) mana.createBuffer(1000);
        sharedMana.fill("", 400, false);
        var localMana = (com.shiver.mmceu.compat.magic.StoredMagicBuffer) mana.createBuffer(1000);
        localMana.fill("", 250, false);
        var sharedAspect = new thaumcraft.api.aspects.AspectList();
        sharedAspect.add(thaumcraft.api.aspects.Aspect.FIRE, 30);
        var localAspect = new thaumcraft.api.aspects.AspectList();
        localAspect.add(thaumcraft.api.aspects.Aspect.WATER, 10);
        RecipeInventory extInv = new RecipeInventory.Builder(ext)
                .add(mana, INPUT, "", 0, sharedMana)
                .add(mana, INPUT, "", 1, localMana)
                .add(aspect, INPUT, "", 0, sharedAspect)
                .add(aspect, INPUT, "", 1, localAspect)
                .build();
        BaseLedger<?, ?> manaLedger = (BaseLedger<?, ?>) extInv.scopes[0].balances[ext.ordinalOf(mana)];
        assertNotNull(manaLedger.sharedInputs());
        assertTrue(manaLedger.sharedInputs().isSharedSource());
        assertEquals(1, manaLedger.localKeyCount());
        assertEquals(650L, ((com.shiver.mmceu.api.resource.ResourceLedgerView) manaLedger).available(""));

        BaseLedger<?, ?> aspectLedger = (BaseLedger<?, ?>) extInv.scopes[0].balances[ext.ordinalOf(aspect)];
        assertNotNull(aspectLedger.sharedInputs());
        assertEquals(1, aspectLedger.localKeyCount());
        assertEquals(
                30L,
                ((com.shiver.mmceu.api.resource.ResourceLedgerView) aspectLedger)
                        .available(thaumcraft.api.aspects.Aspect.FIRE));
        assertEquals(
                10L,
                ((com.shiver.mmceu.api.resource.ResourceLedgerView) aspectLedger)
                        .available(thaumcraft.api.aspects.Aspect.WATER));

        BaseLedger<?, ?> willLedger = (BaseLedger<?, ?>) will.createLedgerView();
        assertFalse(willLedger.supportsSharedInputs());
    }

    @Test
    public void negativeFloorLiveAuraMatchesAtZeroAndNegativeBalanceInInvertedIndex() {
        ResourceTypeRegistry ext = new ResourceTypeRegistry();
        BuiltinResources.registerAll(ext);
        var aura = com.shiver.mmceu.compat.magic.MagicResourceType.of("aura");
        int ord = ext.register(aura);
        long[] current = {0};
        var buffer = (com.shiver.mmceu.compat.magic.LiveMagicBuffer) aura.createBuffer(1000);
        buffer.attach(new com.shiver.mmceu.compat.magic.LiveMagicBuffer.LiveBackend() {
            @Override
            public String variant() {
                return "overworld";
            }

            @Override
            public long balance() {
                return current[0];
            }

            @Override
            public void change(long delta) {
                current[0] += delta;
            }
        });
        buffer.sample();
        RecipeInventory inv =
                new RecipeInventory.Builder(ext).add(aura, INPUT, "", 0, buffer).build();
        CompiledRecipe recipe = recipe("negative_aura")
                .add(new RecipeRequirement<>(aura, INPUT, aura.cost("overworld", 100, -10000, Integer.MAX_VALUE)))
                .build(ext::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(ext, MACHINE, Collections.singletonList(recipe));
        ModifierLedger mods = new ModifierLedger(ext.size(), () -> {});
        RecipeQuery q = new RecipeQuery(inv, 0, 0, mods.resolved(), 4, false, ConditionContext.EMPTY);

        assertTrue(inv.scopes[0].balances[ord].available("overworld") > 0);
        assertNotNull(book.find(q, null));
        current[0] = -500;
        buffer.sample();
        inv.refresh();
        assertTrue(inv.scopes[0].balances[ord].available("overworld") > 0);
        Match match = book.find(q, null);
        assertNotNull(match);
        assertTrue(match.execution().start());
        assertEquals(-900, current[0]);
    }

    @Test
    public void fluidRestoreAmountsAndRarestOreAnchorWorkCorrectly() throws Exception {
        FlatFluidStorage sharedTank = tank(300), localTank = tank(200);
        FluidLedger sharedLedger = FLUID.createLedgerView();
        FLUID.accumulateIntoLedger(sharedTank, sharedLedger);
        FluidLedger localLedger = FLUID.createLedgerView();
        FLUID.accumulateIntoLedger(localTank, localLedger);
        localLedger.shareInputs(sharedLedger);
        FluidLedger scratch = FLUID.createLedgerView();
        localLedger.copyResidualsTo(scratch);
        assertEquals(0, scratch.localKeyCount());
        assertTrue(scratch.tryDeduct(new FluidRequirementStack(FluidRegistry.WATER, 400), 1));
        assertEquals(100, scratch.available(FluidRegistry.WATER));
        scratch.restoreAmounts(localLedger);
        assertEquals(500, scratch.available(FluidRegistry.WATER));

        // Multi-fluid overlapping binary search using FluidLedger.restoreAmounts.
        RecipeInventory inv = inventory()
                .add(FLUID, INPUT, "", 0, sharedTank)
                .add(FLUID, INPUT, "", 1, localTank)
                .build();
        CompiledRecipe overlappingFluid = recipe("overlap_fluid")
                .parallel(10)
                .add(water(100))
                .add(new RecipeRequirement<>(
                        FLUID, INPUT, new FluidRequirementStack(FluidRegistry.WATER, 100), false, 1, "", false, false))
                .build(TYPES::ordinalOf);
        assertEquals(2, solver.solve(overlappingFluid, query(inv)).parallel);

        // Multi-ore recipe with no exact item anchors to rarest ore instead of unioning all ores.
        String common = "mmceuAnchorCommon", rare = "mmceuAnchorRare";
        OreDictionary.registerOre(common, new ItemStack(Items.IRON_INGOT));
        OreDictionary.registerOre(rare, new ItemStack(Items.EMERALD));
        CompiledRecipe c1 = recipe("c1")
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(common, 1)))
                .build(TYPES::ordinalOf);
        CompiledRecipe c2 = recipe("c2")
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(common, 1)))
                .build(TYPES::ordinalOf);
        CompiledRecipe both = recipe("both_ores")
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(common, 1)))
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(rare, 1)))
                .build(TYPES::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, MACHINE, Arrays.asList(c1, c2, both));
        // Inspect the compiled item index directly: iron should NOT point to 'both_ores' (rank 0 alphabetically).
        var indicesField = CompiledRecipeBook.class.getDeclaredField("indices");
        indicesField.setAccessible(true);
        Object itemIndex = ((Object[]) indicesField.get(book))[TYPES.ordinalOf(ITEM)];
        var itemTableMethod = itemIndex.getClass().getDeclaredMethod("itemTable");
        itemTableMethod.setAccessible(true);
        Object table = itemTableMethod.invoke(itemIndex);
        var byItemField = table.getClass().getDeclaredField("byItem");
        byItemField.setAccessible(true);
        @SuppressWarnings("unchecked")
        var byItem = (it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<long[]>) byItemField.get(table);
        int ironKey = FlatItemStorage.key(Items.IRON_INGOT, 0);
        int emeraldKey = FlatItemStorage.key(Items.EMERALD, 0);
        assertEquals(0L, byItem.get(ironKey)[0] & 1L);
        assertEquals(1L, byItem.get(emeraldKey)[0] & 1L);

        FlatItemStorage bag = new FlatItemStorage(2);
        bag.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 2));
        bag.setStackInSlot(1, new ItemStack(Items.EMERALD, 2));
        Match found = book.find(query(inventory().add(ITEM, INPUT, "", 0, bag).build()), null);
        assertSame(both, found.recipe);
        assertEquals(2, found.parallel);
    }

    @Test
    public void selectorsPreserveLocalOrderIdentityAndDirectionWithinEachScope() {
        FlatItemStorage shared = iron(1), local = iron(2), other = iron(3);
        var inv = inventory()
                .add(ITEM, HYBRID, "feed", 0, shared)
                .add(ITEM, INPUT, "feed", 1, local)
                .add(ITEM, INPUT, "feed", 1, local)
                .add(ITEM, INPUT, "alias", 1, local)
                .add(ITEM, INPUT, "feed", 2, other)
                .build();
        int ordinal = TYPES.ordinalOf(ITEM);
        var scope = inv.group(1);
        var selected = scope.handlers(ordinal, true, "feed");
        assertEquals(Arrays.asList(local, shared), selected);
        assertEquals(selected, scope.handlers(ordinal, true, ""));
        assertEquals(Collections.singletonList(shared), scope.handlers(ordinal, false, "feed"));
        assertEquals(Collections.singletonList(local), scope.handlers(ordinal, true, "alias"));
        assertEquals(Arrays.asList(other, shared), inv.group(2).handlers(ordinal, true, "feed"));
        assertTrue(scope.handlers(ordinal, true, "unknown").isEmpty());
        assertTrue(scope.handlers(TYPES.ordinalOf(FLUID), true, "feed").isEmpty());
        assertThrows(UnsupportedOperationException.class, selected::clear);
        assertSame(selected, scope.handlers(ordinal, true, new String("feed")));
    }

    @Test
    public void derivedRecipeKeepsControlsInitialDataAndExecutionFlagsWithoutSharingBuilderState() {
        var line = new RecipeRequirement<>(
                        ITEM, OUTPUT, new ItemRequirementStack(Items.DIAMOND, 0, 2), false, .5f, "main", false, false)
                .withExecutionOptions(true, 5, true, true);
        var source = recipe("base")
                .duration(10)
                .priority(2)
                .parallelism(false, 4, 5, 6)
                .maxThreads(3)
                .modes(7)
                .events(false, true)
                .controls(Collections.singletonMap("dial", 1), Collections.emptyList())
                .threadName("worker")
                .visibleInJei(false)
                .tooltips(Collections.singletonList("base"))
                .initialData(data -> data.setInteger("level", 4))
                .add(line)
                .build(TYPES::ordinalOf);
        var changed = source.toBuilder().priority(8).add(item(Items.APPLE, 1)).build(TYPES::ordinalOf);
        assertEquals(0, source.inputCount());
        assertEquals(1, changed.inputCount());
        assertEquals(2, source.priority);
        assertEquals(8, changed.priority);
        assertEquals(7, changed.requiredModeMask);
        assertEquals(source.modeSelections, changed.modeSelections);
        assertEquals(1, changed.maxParallel);
        assertEquals(6, changed.recipeMaxParallelism);
        assertEquals(3, changed.maxThreads);
        assertTrue(changed.factoryTick);
        assertFalse(changed.visibleInJei);
        assertEquals(source.tooltips, changed.tooltips);
        assertEquals(4, changed.initialData().getInteger("level"));
        var mapped =
                changed.output(0).get(0).remap(FLUID, new FluidRequirementStack(FluidRegistry.WATER, 4), .75f, false);
        assertEquals(.75f, mapped.chance, 0);
        assertEquals("main", mapped.selectorTag);
        assertTrue(mapped.fixedAmount && mapped.triggerRepeatable && mapped.ignoreOutputCheck);
        assertEquals(5, mapped.triggerTime);
    }
}
