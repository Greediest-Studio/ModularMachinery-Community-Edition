package com.shiver.mmceu.recipe.adapter;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static com.shiver.mmceu.recipe.adapter.AdapterRuleSpec.builder;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.recipe.*;
import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.compat.crafttweaker.ScriptData;
import com.shiver.mmceu.compat.crafttweaker.builder.IngredientArrayPrimer;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipeAdapterBuilder;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.*;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.*;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;
import org.junit.BeforeClass;
import org.junit.Test;

public class RecipeAdapterEngineTest {
    private static final ResourceLocation MACHINE = new ResourceLocation("mmceu:machine");
    private static final String SOURCE = "test:table";
    private final ResourceTypeRegistry types = new ResourceTypeRegistry();
    private final AdapterRegistry sources = new AdapterRegistry();
    private final RecipeAdapterEngine engine = new RecipeAdapterEngine(types, sources);

    @BeforeClass
    public static void setup() {
        Bootstrap.register();
    }

    public RecipeAdapterEngineTest() {
        BuiltinResources.registerAll(types);
    }

    private static AdapterBinding.Builder binding() {
        return AdapterBinding.builder("machine", SOURCE);
    }

    private static FluidStack water() {
        return new FluidStack(FluidRegistry.WATER, 100);
    }

    private static FluidStack lava() {
        return new FluidStack(FluidRegistry.LAVA, 20);
    }

    private static ItemStack dye(int meta) {
        return new ItemStack(Items.DYE, 2, meta);
    }

    private void table() {
        sources.register(new TabularMachineSource<>(
                SOURCE,
                () -> Collections.singletonList(1),
                (i, row) -> row.id(new ResourceLocation("pack:anneal/7"))
                        .mod("origin")
                        .duration(80)
                        .energyPerTick(30)
                        .input(dye(3))
                        .input(new ItemRequirementStack("oreTest", 1))
                        .input(water())
                        .output(new ItemStack(Items.GOLD_INGOT, 3))
                        .output(lava())));
    }

    @Test
    public void adapterControlsPriorityAndPrefixUsingOnlyAcceptedRows() {
        sources.register(new TabularMachineSource<>(SOURCE, () -> Arrays.asList(1, 2, 3), (i, row) -> {
            if (i == 2) return;
            row.adaptedPrefix("custom_")
                    .priority(42 - row.index())
                    .input(dye(i))
                    .output(new ItemStack(Items.COAL));
        }));
        var rows = engine.adapt(binding().build());
        assertEquals(2, rows.size());
        assertEquals(42, rows.get(0).priority);
        assertEquals(41, rows.get(1).priority);
        assertEquals(new ResourceLocation("test:custom_1"), rows.get(1).id);
    }

    @Test
    public void scriptAdapterInheritsGlobalOptionsAndAppliesOnlyExplicitRuleOverrides() {
        table();
        CraftTweakerIRBridge bridge = CraftTweakerIRBridge.GLOBAL;
        bridge.beginReload();
        try {
            RecipeAdapterBuilder adapter = RecipeAdapterBuilder.create("machine", SOURCE);
            adapter.setLoadJEI(false)
                    .setJEICategory("hidden")
                    .setParallelized(false)
                    .setMultipleParallelism(3)
                    .addMaxParallelism(1)
                    .setMaxParallelism(50)
                    .setThreadName("global")
                    .setMaxThreads(4)
                    .addRecipeTooltip("global tip")
                    .addStartCommand("say start");
            adapter.forInputItemTypes(2)
                    .setParallelized(true)
                    .setMaxParallelism(12)
                    .setThreadName("core")
                    .setMaxThreads(2)
                    .addRecipeTooltip("local tip")
                    .addProcessingCommand("say tick", 3, true)
                    .addFinishCommand("say end")
                    .build();
            adapter.forOutputItemTypes(1).addRecipeTooltip("extra tip").build();
            adapter.build();
            CompiledRecipe r =
                    engine.adapt(bridge.snapshot().adapters.get(0).binding).get(0);
            assertFalse(r.visibleInJei);
            assertEquals("hidden", r.jeiCategory);
            assertEquals("core", r.threadName);
            assertEquals(2, r.maxThreads);
            assertEquals(10, r.calculateEffectiveMaxParallelism(3));
            assertEquals(12, r.calculateEffectiveMaxParallelism(40));
            assertEquals(Arrays.asList("global tip", "local tip", "extra tip"), r.tooltips);
            assertEquals(Collections.singletonList("say start"), r.commands.startCommands);
            assertEquals(Collections.singletonList("say tick"), r.commands.processingCommandsAt(6));
            assertEquals(Collections.singletonList("say end"), r.commands.finishCommands);
        } finally {
            bridge.abortReload();
        }
    }

    @Test
    public void machineRecipeKeepsChildOptionsAndProvidersAcrossReplacementAndScaling() {
        ResourceLocation source = new ResourceLocation(SOURCE);
        NBTTagCompound preview = new NBTTagCompound();
        preview.setString("tooltip", "preview");
        String[] tips = {"catalyst tip"};
        IngredientArrayPrimer array = new IngredientArrayPrimer()
                .add(new ItemRequirementStack(Items.IRON_INGOT, 0, 2))
                .setChance(.6f)
                .setMinMaxAmount(1, 4)
                .setChecker((c, s) -> true)
                .addItemModifier((c, s) -> s)
                .add(new ItemRequirementStack(Items.GOLD_INGOT, 0, 3))
                .setChance(.2f);
        AtomicInteger calls = new AtomicInteger();
        CompiledRecipe original = RecipeBuilder.newBuilder("ore", SOURCE, 10)
                .item(new ItemRequirementStack(Items.IRON_PICKAXE, 0, 1), INPUT)
                .setPreViewNBT(ScriptData.read(preview))
                .consumeDurability(7)
                .setNBTChecker((c, s) -> true)
                .addIngredientArrayInput(array)
                .addCatalystInput(
                        array,
                        tips,
                        new RecipeModifier[] {new RecipeModifier("duration", "input", .5f, 1, false)},
                        false)
                .addRandomItemOutput(array)
                .addDynamicOutput(c -> {
                    calls.incrementAndGet();
                    return null;
                })
                .definition()
                .compile(types);
        tips[0] = "edited";
        array.setChance(0);
        CompiledRecipeBook book = new CompiledRecipeBook(types, source, Collections.singletonList(original));
        AdapterRuleSpec rules = builder()
                .scaleInput(2)
                .scaleOutput(3)
                .modify(ITEM.id(), false, .5f, true, true)
                .replaceInput(
                        new ItemRequirementStack(Items.IRON_INGOT, 0, 1), new ItemRequirementStack(Items.EMERALD, 0, 1))
                .build();
        CompiledRecipe copy = engine.adapt(binding().global(rules).build(), engine.prototypesFromMachine(source, book))
                .get(0);
        assertNull(copy.preCheck);
        assertEquals(3, copy.input(0).size());
        ItemRequirementStack tool = (ItemRequirementStack) copy.input(0).get(0).stack;
        assertEquals(7, tool.spec.consumeDurability);
        assertNotNull(tool.spec.itemChecker);
        assertEquals(preview, tool.spec.previewTag());
        tool.spec.previewTag().setString("tooltip", "mutated");
        assertEquals(preview, tool.spec.previewTag());
        ItemRequirementStack input = (ItemRequirementStack) copy.input(0).get(1).stack;
        ItemRequirementStack child = input.alternatives().get(0);
        assertEquals(Items.EMERALD, child.item());
        assertEquals(4, child.amount());
        assertEquals(2, child.minAmount());
        assertEquals(8, child.maxAmount());
        assertNotNull(child.spec.itemChecker);
        assertEquals(1, child.spec.itemModifiers.size());
        ItemRequirementStack catalyst = (ItemRequirementStack) copy.input(0).get(2).stack;
        assertTrue(catalyst.optional());
        assertTrue(copy.input(0).get(2).fixedAmount);
        assertEquals(Collections.singletonList("catalyst tip"), catalyst.spec.catalystSpec.tooltips);
        assertEquals(1, catalyst.spec.catalystSpec.modifiers.size());
        ItemRequirementStack product = (ItemRequirementStack) copy.output(0).get(0).stack;
        assertTrue(product.spec.randomItemOutput);
        assertEquals(12, product.alternatives().get(0).maxAmount());
        assertEquals(.3f, product.alternatives().get(0).spec.chance, 0);
        assertEquals(.1f, product.alternatives().get(1).spec.chance, 0);
        assertEquals(0, calls.get());
        copy.callbacks.dynamicOutputs.get(0).produce(null);
        assertEquals(1, calls.get());
    }

    @Test
    public void adapterSumsBeforeMultiplyingAcrossGlobalAndFilteredRules() {
        table();
        ResourceLocation duration = new ResourceLocation("mmceu:duration");
        AdapterRuleSpec global = builder().scaleDuration(0.5).scaleEnergy(0.5).build();
        AdapterRuleSpec rule = builder()
                .forInputItemTypes(2)
                .modify(ENERGY.id(), true, 3, false, false)
                .modify(duration, true, 3, false, false)
                .build();
        CompiledRecipe recipe =
                engine.adapt(binding().global(global).rule(rule).build()).get(0);
        assertEquals(42, recipe.durationTicks);
        assertEquals(17, ((EnergyRequirementStack) recipe.input(2).get(0).stack).amount());
    }

    @Test
    public void conjunctionUsesOriginalFeaturesAndComposesGlobalAndLocalEdits() {
        table();
        ItemRequirementStack gold = new ItemRequirementStack(Items.GOLD_INGOT, 0, 1);
        RecipeRequirement<?, ?, ?> addIn =
                new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.COAL, 0, 9));
        RecipeRequirement<?, ?, ?> addOut =
                new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.DIAMOND, 0, 7));
        AdapterRuleSpec global = builder()
                .scaleInput(2)
                .scaleOutput(3)
                .scaleDuration(2)
                .scaleEnergy(2)
                .add(addIn)
                .priority(1)
                .modeMask(2)
                .jeiCategory("base")
                .build();
        AdapterRuleSpec.Builder local = builder()
                .forInput(dye(3))
                .forInput("oreTest")
                .forInput(water())
                .forOutput(gold)
                .forOutput(lava())
                .forInputItemTypes(2, 2)
                .forOutputItemTypes(1, 1)
                .forMod("origin")
                .forRecipeIdRegex("pack:anneal/[0-9]+")
                .forDurationRange(80, 81)
                .forEnergyRange(2399, 2400)
                .scaleInput(3)
                .scaleOutput(2)
                .scaleEnergy(0.25)
                .scaleDuration(0.25)
                .replaceInput(new ItemRequirementStack("oreTest", 1), new ItemRequirementStack("oreOther", 1))
                .replaceOutput(gold, new ItemRequirementStack(Items.IRON_INGOT, 0, 1))
                .add(addOut)
                .priority(12)
                .modeMask(4)
                .jeiCategory("local");
        AdapterBinding b = binding().global(global).rule(local.build()).build();
        local.forMod("lateMutation").remove();
        CompiledRecipe r = engine.adapt(b).get(0);
        assertEquals(MACHINE, r.machineId);
        assertEquals(40, r.durationTicks);
        assertEquals(12, r.priority);
        assertEquals(4, r.requiredModeMask);
        assertEquals("local", r.jeiCategory);
        assertSame(addIn, r.input(0).get(1));
        assertSame(addOut, r.output(0).get(1));
        assertEquals(12, ((ItemRequirementStack) r.input(0).get(0).stack).amount());
        ItemRequirementStack ore = (ItemRequirementStack) r.input(0).get(2).stack;
        assertEquals("oreOther", ore.oreName());
        assertEquals(6, ore.amount());
        assertEquals(600, ((FluidRequirementStack) r.input(1).get(0).stack).amount());
        assertEquals(15, ((EnergyRequirementStack) r.input(2).get(0).stack).amount());
        assertTrue(r.hasPerTickRequirement);
        ItemRequirementStack output = (ItemRequirementStack) r.output(0).get(0).stack;
        assertEquals(18, output.amount());
        assertSame(Items.IRON_INGOT, output.item());
        assertEquals(120, ((FluidRequirementStack) r.output(1).get(0).stack).amount());
        SharedRecipePrototype p = engine.prototypes(b.source).get(0);
        assertEquals("oreTest", ((ItemRequirementStack) p.get(1).stack).oreName());
        assertEquals(2, p.inputItemTypeCount);
        assertEquals(2400, p.baseEnergyTotal);
    }

    @Test
    public void eachFilterRejectsAMissAndRemovalShortCircuitsAnOverflowingRewrite() {
        table();
        for (AdapterRuleSpec.Builder miss : Arrays.asList(
                builder().forInput(dye(2)),
                builder().forInput("other"),
                builder().forInput(lava()),
                builder().forOutput(water()),
                builder().forOutput(dye(3)),
                builder().forInputItemTypes(0, 1),
                builder().forOutputItemTypes(2, 3),
                builder().forMod("pack"),
                builder().forRecipeIdRegex("pack:anneal/[89]"),
                builder().forEnergyRange(0, 2399),
                builder().forDurationRange(81, 100))) {
            assertEquals(
                    1,
                    engine.adapt(binding().rule(miss.remove().build()).build()).size());
        }
        AdapterBinding.Builder b = binding()
                .rule(builder()
                        .forInput(water())
                        .scaleDuration(Double.MAX_VALUE)
                        .build());
        assertThrows(ArithmeticException.class, () -> engine.adapt(b.build()));
        assertTrue(engine.adapt(
                        b.rule(builder().forInput("oreTest").remove().build()).build())
                .isEmpty());
        assertThrows(IllegalArgumentException.class, () -> builder().remove().build());
        assertThrows(IllegalArgumentException.class, () -> builder().forInputItemTypes(2, 0));
        assertThrows(IllegalArgumentException.class, () -> builder().scaleInput(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> builder().forRecipeIdRegex("["));
    }

    @Test
    public void oreSelectorsMatchConcreteMembersAndConcreteSelectorsMatchOres() {
        OreDictionary.registerOre("mmceu4bBlue", dye(4));
        OreDictionary.registerOre("mmceu4bRed", dye(1));
        sources.register(new TabularMachineSource<>(
                SOURCE,
                () -> Collections.singleton(1),
                (i, row) ->
                        row.input(new ItemRequirementStack("mmceu4bBlue", 1)).output(dye(1))));
        AdapterRuleSpec rule = builder()
                .forInput(dye(4))
                .forOutput("mmceu4bRed")
                .forInputItemTypes(1)
                .forOutputItemTypes(1)
                .priority(2)
                .build();
        assertEquals(2, engine.adapt(binding().rule(rule).build()).get(0).priority);
        assertEquals(
                1,
                engine.adapt(binding()
                                .rule(builder().forInput(dye(1)).remove().build())
                                .build())
                        .size());
    }

    @Test
    public void fiveMachinesShareTwoThousandRowsOncePerGeneration() {
        AtomicInteger reads = new AtomicInteger(), extracted = new AtomicInteger();
        List<Integer> raw = IntStream.range(0, 2000).boxed().collect(Collectors.toList());
        sources.register(new TabularMachineSource<>(
                SOURCE,
                () -> {
                    reads.incrementAndGet();
                    return raw;
                },
                (i, row) -> {
                    extracted.incrementAndGet();
                    row.input(dye(i % 16))
                            .output(new ItemStack(Items.IRON_INGOT))
                            .duration(200)
                            .energyTotal(3000);
                }));
        List<AdapterBinding> bindings = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            bindings.add(AdapterBinding.builder("machine_" + i, SOURCE)
                    .global(builder().priority(i).scaleDuration(i).build())
                    .rule(builder().forMod("other").remove().build())
                    .rule(builder()
                            .forOutput(new ItemStack(Items.IRON_INGOT))
                            .forEnergyRange(3000, 3000)
                            .forInputItemTypes(1, 1)
                            .scaleOutput(i + 1)
                            .build())
                    .build());
        }

        long start = System.nanoTime();
        List<SharedRecipePrototype> rows = engine.prototypes(bindings.get(0).source);
        long frozen = System.nanoTime();
        List<List<CompiledRecipe>> views = new ArrayList<>();
        for (AdapterBinding b : bindings) {
            views.add(engine.adapt(b));
        }
        long adapted = System.nanoTime();
        List<CompiledRecipeBook> books = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            books.add(new CompiledRecipeBook(types, bindings.get(i).machine, views.get(i)));
        }
        long built = System.nanoTime();
        assertEquals(1, reads.get());
        assertEquals(2000, extracted.get());
        assertEquals(2000, rows.size());
        int shared = 0;
        for (int i = 0; i < 5; i++) {
            assertEquals(2000, books.get(i).size());
            assertSame(rows, engine.prototypes(bindings.get(i).source));
            for (SharedRecipePrototype p : rows) {
                CompiledRecipe r = books.get(i).get(p.adaptedId);
                assertSame(p.get(0), r.input(0).get(0));
                assertSame(p.get(2), r.input(1).get(0));
                shared += 2;
                assertNotSame(p.get(1), r.output(0).get(0));
                assertEquals(i + 2, ((ItemRequirementStack) r.output(0).get(0).stack).amount());
                assertEquals((i + 1) * 200, r.durationTicks);
            }
        }
        System.out.printf(
                Locale.ROOT,
                "4B reads=%d extracted=%d views=10000 shared=%d extractMs=%.3f rulesAndViewsMs=%.3f booksMs=%.3f%n",
                reads.get(),
                extracted.get(),
                shared,
                (frozen - start) / 1e6,
                (adapted - frozen) / 1e6,
                (built - adapted) / 1e6);
        long[] samples = new long[11];
        for (int round = -6; round < samples.length; round++) {
            views.clear();
            long before = System.nanoTime();
            for (AdapterBinding binding : bindings) {
                views.add(engine.adapt(binding));
            }
            long elapsed = System.nanoTime() - before;
            if (round >= 0) {
                samples[round] = elapsed;
            }
            for (int i = 0; i < 5; i++) {
                assertEquals(2000, views.get(i).size());
                assertEquals(
                        i + 2,
                        ((ItemRequirementStack) views.get(i).get(1999).output(0).get(0).stack).amount());
            }
        }
        Arrays.sort(samples);
        System.out.printf(
                Locale.ROOT,
                "4B warm rules+views 10000 medianMs=%.3f maxMs=%.3f%n",
                samples[5] / 1e6,
                samples[10] / 1e6);
        assertEquals(1, reads.get());
        assertEquals(2000, extracted.get());
        engine.beginReload();
        assertNotSame(rows, engine.prototypes(bindings.get(0).source));
        assertEquals(2, reads.get());
        assertEquals(4000, extracted.get());
    }

    private RecipeQuery query(RecipeInventory inventory) {
        return new RecipeQuery(
                inventory,
                0,
                0,
                new ModifierLedger(types.size(), () -> {}).resolved(),
                1,
                false,
                ConditionContext.EMPTY);
    }

    private static void execute(ParallelRecipeSolver.Match match, RecipeInventory inv) {
        assertNotNull(match);
        RecipeExecution run = match.execution();
        assertTrue(run.start());
        assertTrue(run.finish(inv));
    }

    @Test
    public void TwoCustomSourcesShareAnIndexedBookAndExecute() {
        sources.register(new com.shiver.mmceu.recipe.adapter.TabularMachineSource<>(
                "test:ore_processing",
                () -> java.util.Arrays.asList(net.minecraft.init.Blocks.IRON_ORE, net.minecraft.init.Blocks.GOLD_ORE),
                (ore, row) -> row.input(new net.minecraft.item.ItemStack(ore))
                        .output(new net.minecraft.item.ItemStack(
                                ore == net.minecraft.init.Blocks.IRON_ORE ? Items.IRON_INGOT : Items.GOLD_INGOT))
                        .duration(120)
                        .energyPerTick(20)));
        sources.register(new TabularMachineSource<>(
                SOURCE,
                () -> Collections.singletonList(1),
                (i, row) -> row.input(new ItemStack(Items.DIAMOND), "catalyst")
                        .input(new ItemStack(Items.REDSTONE))
                        .output(new ItemStack(Items.EMERALD))
                        .energyTotal(505)
                        .duration(32)));
        CompiledRecipe existing = new CompiledRecipe.Builder(MACHINE, new ResourceLocation("pack:unrelated"))
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.SLIME_BALL, 0, 1)))
                .build(types::ordinalOf);
        CompiledRecipeBook book = engine.compile(
                        Arrays.asList(
                                binding().build(),
                                AdapterBinding.builder("machine", "test:ore_processing")
                                        .build()),
                        Collections.singleton(existing))
                .get(MACHINE);
        assertSame(existing, book.get(existing.id));
        assertEquals(
                engine.prototypes(new ResourceLocation("test:ore_processing")).size() + 2, book.size());
        FlatItemStorage core = new FlatItemStorage(1), in = new FlatItemStorage(1), output = new FlatItemStorage(2);
        LongEnergyStorage energy = new LongEnergyStorage(5000);
        RecipeInventory inv = new RecipeInventory.Builder(types)
                .add(ITEM, INPUT, "catalyst", 0, core)
                .add(ITEM, INPUT, "", 0, in)
                .add(ITEM, OUTPUT, "", 0, output)
                .add(ENERGY, INPUT, "", 0, energy)
                .build();
        RecipeQuery q = query(inv);
        CompiledRecipeBook.Cache cache = new CompiledRecipeBook.Cache();
        in.setStackInSlot(0, new ItemStack(Blocks.IRON_ORE));
        assertNull(book.find(q, cache));
        assertNull(book.find(q, cache));
        assertEquals(1, cache.l2Hits());
        energy.setEnergyLong(2400);
        ParallelRecipeSolver.Match smelt = book.find(q, cache);
        assertNotNull(smelt);
        assertEquals(120, smelt.duration);
        assertSame(smelt.recipe, book.find(q, cache).recipe);
        assertEquals(1, cache.l1Hits());
        assertTrue(smelt.recipe.hasPerTickRequirement);
        execute(smelt, inv);
        assertTrue(in.getSlotDirect(0).isEmpty());
        assertEquals(1, output.countItemMeta(Items.IRON_INGOT, 0));
        in.setStackInSlot(0, new ItemStack(Items.REDSTONE));
        assertNull(book.find(q, cache));
        core.setStackInSlot(0, new ItemStack(Items.DIAMOND));
        energy.setEnergyLong(504);
        assertNull(book.find(q, cache));
        energy.setEnergyLong(505);
        ParallelRecipeSolver.Match fusion = book.find(q, cache);
        assertNotNull(fusion);
        assertEquals(32, fusion.duration);
        execute(fusion, inv);
        assertEquals(0, energy.getEnergyLong());
        assertTrue(core.getSlotDirect(0).isEmpty());
        assertTrue(in.getSlotDirect(0).isEmpty());
        assertEquals(1, output.countItemMeta(Items.EMERALD, 0));
    }

    @Test
    public void unequalInputCostsCannotUnderchargeTheExpensiveAlternative() {
        ItemRequirementStack gold = new ItemRequirementStack(Items.GOLD_INGOT, 0, 2);
        ItemRequirementStack iron = new ItemRequirementStack(Items.IRON_INGOT, 0, 4);
        ItemRequirementStack ore = new ItemRequirementStack("mmceu4bAlt", 4);
        List<List<ItemRequirementStack>> variants =
                TabularMachineSource.inputVariants(Collections.singletonList(Arrays.asList(gold, iron, ore)));
        assertEquals(2, variants.size());
        assertEquals(2, variants.get(1).get(0).alternatives().size());
        sources.register(new TabularMachineSource<>(SOURCE, () -> variants, (items, row) -> {
            items.forEach(row::input);
            row.output(new ItemStack(Items.DIAMOND));
        }));
        CompiledRecipeBook book = engine.compile(Collections.singleton(binding().build()), Collections.emptyList())
                .get(MACHINE);
        FlatItemStorage input = new FlatItemStorage(1), out = new FlatItemStorage(1);
        RecipeInventory inv = new RecipeInventory.Builder(types)
                .add(ITEM, INPUT, "", 0, input)
                .add(ITEM, OUTPUT, "", 0, out)
                .build();
        RecipeQuery q = query(inv);
        input.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 3));
        assertNull(book.find(q, null));
        input.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 4));
        execute(book.find(q, null), inv);
        assertTrue(input.getSlotDirect(0).isEmpty());
        input.setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, 2));
        execute(book.find(q, null), inv);
        assertTrue(input.getSlotDirect(0).isEmpty());
        assertEquals(2, out.countItemMeta(Items.DIAMOND, 0));
    }

    @Test
    public void alternativesKeepTheirTagsThroughCodecsIndexAndExecution() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("grade", 7);
        ItemRequirementStack first = new ItemRequirementStack(Items.DIAMOND, 0, tag, 1);
        ItemRequirementStack second = new ItemRequirementStack("mmceu4bCopper", 1);
        OreDictionary.registerOre("mmceu4bCopper", new ItemStack(Items.GOLD_INGOT));
        ItemRequirementStack choices = new ItemRequirementStack(Arrays.asList(first, second), 2);
        tag.setInteger("grade", 8);
        assertEquals(2, choices.alternatives().size());
        ByteBuf buf = Unpooled.buffer();
        try {
            for (ItemRequirementStack stack : Arrays.asList(first, second, choices)) {
                ITEM.writeStack(buf, stack);
            }
            assertEquals(7, ITEM.readStack(buf).tag().getInteger("grade"));
            assertEquals("mmceu4bCopper", ITEM.readStack(buf).oreName());
            ItemRequirementStack decoded = ITEM.readStack(buf);
            assertFalse(buf.isReadable());
            assertEquals(2, decoded.alternatives().size());
            sources.register(new TabularMachineSource<>(
                    SOURCE,
                    () -> Collections.singleton(1),
                    (i, row) -> row.input(decoded).output(new ItemStack(Items.EMERALD))));
        } finally {
            buf.release();
        }
        AdapterBinding binding = binding()
                .rule(builder()
                        .forInput("mmceu4bCopper")
                        .forInput(first)
                        .forInputItemTypes(1, 1)
                        .priority(9)
                        .build())
                .build();
        CompiledRecipeBook book = engine.compile(Collections.singleton(binding), Collections.emptyList())
                .get(MACHINE);
        assertEquals(9, book.at(0).priority);
        FlatItemStorage in = new FlatItemStorage(2), out = new FlatItemStorage(1);
        RecipeInventory inv = new RecipeInventory.Builder(types)
                .add(ITEM, INPUT, "", 0, in)
                .add(ITEM, OUTPUT, "", 0, out)
                .build();
        RecipeQuery q = query(inv);
        ItemStack wrong = new ItemStack(Items.DIAMOND, 2);
        wrong.setTagCompound(tag);
        in.setStackInSlot(0, wrong);
        assertNull(book.find(q, null));
        in.setStackInSlot(1, new ItemStack(Items.GOLD_INGOT, 2));
        execute(book.find(q, null), inv);
        assertEquals(2, in.countItemMeta(Items.DIAMOND, 0));
        assertEquals(0, in.countItemMeta(Items.GOLD_INGOT, 0));
        ItemStack exact = new ItemStack(Items.DIAMOND, 2);
        exact.setTagCompound(first.tag());
        in.setStackInSlot(0, exact);
        execute(book.find(q, null), inv);
        assertEquals(2, out.countItemMeta(Items.EMERALD, 0));
    }

    @Test
    public void explicitUnlimitedThreadsOverridesMachineRecipeAndKeepsInterfaceRequirements() {
        CraftTweakerIRBridge bridge = CraftTweakerIRBridge.GLOBAL;
        bridge.beginReload();
        try {
            ResourceLocation source = new ResourceLocation("mmceu", "original");
            CompiledRecipe original = new CompiledRecipe.Builder(source, new ResourceLocation("mmceu", "row"))
                    .maxThreads(2)
                    .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.DYE, 0, 1)))
                    .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                    .build(types::ordinalOf);
            RecipeAdapterBuilder adapter = RecipeAdapterBuilder.create("machine", source.toString());
            adapter.forInputItemTypes(1)
                    .setMaxThreads(-1)
                    .addSmartInterfaceDataInput("heat", 2, 5)
                    .build();
            adapter.build();
            CompiledRecipeBook book = new CompiledRecipeBook(types, source, Collections.singletonList(original));
            CompiledRecipe derived = engine.adapt(
                            bridge.snapshot().adapters.get(0).binding, engine.prototypesFromMachine(source, book))
                    .get(0);
            assertEquals(Integer.MAX_VALUE, derived.maxThreads);
            assertEquals("heat", derived.smartInterfaces.get(0).type);
            assertFalse(derived.hasPreCheckMutator);
        } finally {
            bridge.abortReload();
        }
    }

    @Test
    public void secondaryProbabilitySplitsAfterModifiersAndRatesRoundBySource() {
        sources.register(new TabularMachineSource<>(
                SOURCE,
                () -> Arrays.asList(0.75D, 1D, 1.25D),
                (chance, row) -> row.input(dye(0))
                        .output(new ItemStack(Items.GOLD_INGOT))
                        .secondaryOutput(new ItemStack(Items.IRON_INGOT), chance)
                        .durationFromEnergy(111, 20)));
        var recipes = engine.adapt(binding()
                .global(builder().modify(ITEM.id(), false, 2F, true, true).build())
                .build());
        assertEquals(3, recipes.size());
        for (int i = 0; i < 3; i++) {
            var recipe = recipes.get(i);
            assertEquals(6, recipe.durationTicks);
            assertEquals(1, ((ItemRequirementStack) recipe.output(0).get(0).stack).amount());
            assertEquals(
                    i == 0 ? 1 : 2, ((ItemRequirementStack) recipe.output(0).get(1).stack).amount());
            assertEquals(1F, recipe.output(0).get(1).chance, 0);
            if (i == 1) assertEquals(2, recipe.output(0).size());
            else assertEquals(.5F, recipe.output(0).get(2).chance, 0);
        }
        sources.register(new TabularMachineSource<>(
                "thermalexpansion:centrifuge",
                () -> Collections.singletonList(111),
                (total, row) ->
                        row.input(dye(0)).output(new ItemStack(Items.DIAMOND)).centrifugeEnergy(total, 20)));
        var centrifuge = engine.adapt(AdapterBinding.builder("machine", "thermalexpansion:centrifuge")
                        .build())
                .get(0);
        assertEquals(5, centrifuge.durationTicks);
        assertEquals("thermalexpansion:centrifuge_0", centrifuge.id.toString());
    }

    @Test
    public void copyIdsAdvancePerBatchAndResetForReload() {
        ResourceLocation source = new ResourceLocation(SOURCE);
        var recipe = new CompiledRecipe.Builder(source, new ResourceLocation("test:ore"))
                .duration(1)
                .add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)))
                .build(types::ordinalOf);
        var rows = engine.prototypesFromMachine(
                source, new CompiledRecipeBook(types, source, Collections.singletonList(recipe)));
        for (int n : new int[] {0, 1, 0}) {
            assertEquals(
                    "mmceu:ore.copy.mmceu.machine_" + n,
                    engine.adapt(binding().build(), rows).get(0).id.toString());
            if (n == 1) engine.beginReload();
        }
    }

    @Test
    public void alloyOutputModifiersNeverChangeIngredientsAndInputModifiersNeverChangeProducts() {
        for (boolean fluid : new boolean[] {false, true}) {
            String source = fluid ? "tconstruct:smeltery_alloy" : "nuclearcraft:alloy_furnace";
            sources.register(new TabularMachineSource<>(source, () -> Collections.singletonList(4), (amount, row) -> {
                if (fluid)
                    row.input(new FluidStack(FluidRegistry.WATER, amount))
                            .output(new FluidStack(FluidRegistry.LAVA, amount))
                            .duration(4);
                else
                    row.input(new ItemStack(Items.IRON_INGOT, amount))
                            .output(new ItemStack(Items.GOLD_INGOT, amount))
                            .duration(400);
            }));
            for (boolean input : new boolean[] {false, true}) {
                var type = fluid ? FLUID.id() : ITEM.id();
                var recipe = engine.adapt(AdapterBinding.builder("machine", source)
                                .global(builder()
                                        .modify(type, input, 0.5F, true, false)
                                        .build())
                                .build())
                        .get(0);
                assertEquals(type, recipe.input(0).get(0).type.id());
                assertEquals(type, recipe.output(0).get(0).type.id());
                assertEquals(input ? 2 : 4, ((RecipeStack<?>) recipe.input(0).get(0).stack).amount());
                assertEquals(input ? 4 : 2, ((RecipeStack<?>) recipe.output(0).get(0).stack).amount());
            }
        }
    }
}
