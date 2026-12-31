package com.shiver.mmceu.recipe.loader;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeCallbacks;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.storage.HybridMultiStorage;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;
import com.shiver.mmceu.recipe.adapter.*;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ParallelJsonLoaderAndCompilerTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final ResourceTypeRegistry types = new ResourceTypeRegistry();
    private final AdapterRegistry adapters = new AdapterRegistry();
    private final AtomicInteger reads = new AtomicInteger();
    private static final ResourceLocation ID = NamespaceAliases.parse("press");
    private static final String PRESS = "{'registryname':'modularmachinery:press','localizedname':'Press',"
            + "'color':'#12ab34','modes':['normal','fast'],'has-factory':true,'max-threads':2,"
            + "'parts':[{'x':1,'elements':'minecraft:stone@*','tag':'feed'},"
            + "{'x':{'min':2,'max':3},'elements':['minecraft:stone@0','minecraft:dirt']}],"
            + "'modifiers':[{'x':4,'elements':'minecraft:stone','modifier':{'target':'duration','multiplier':0.5}}]}";
    private static final String SECOND = "{'registryname':'mill',"
            + "'parts':[{'x':[1,3],'elements':'minecraft:stone[variant=stone]','nbt':{'v':1}}],"
            + "'dynamic-patterns':[{'name':'banks','start':[5,0,0],'step':[1,0,0],'minSize':1,'maxSize':3,"
            + "'parts':[{'elements':'minecraft:stone'}]}]}";

    @BeforeClass
    public static void setup() {
        Bootstrap.register();
    }

    public ParallelJsonLoaderAndCompilerTest() {
        BuiltinResources.registerAll(types);
        adapters.register(new TabularMachineSource<>(
                "test:source",
                () -> {
                    reads.incrementAndGet();
                    return Arrays.asList(1, 2);
                },
                (n, row) -> row.input(new ItemStack(Items.DIAMOND, n)).output(new ItemStack(Items.EMERALD))));
    }

    private static RecipeCondition testCondition(String key, java.util.function.Predicate<ConditionContext> test) {
        return new RecipeCondition() {
            @Override
            public boolean test(ConditionContext context) {
                return test.test(context);
            }

            @Override
            public String failureKey() {
                return "mmceu.condition." + key;
            }
        };
    }

    private static RecipeDefinitionIR convertRecipe(String id, String machine) {
        return new RecipeDefinitionIR(
                "crafttweaker",
                id,
                machine,
                6,
                5,
                1,
                1,
                Arrays.asList(
                        new RecipeRequirement<>(
                                BuiltinResources.ITEM,
                                HatchRole.INPUT,
                                new ItemRequirementStack(Items.IRON_INGOT, 0, 1),
                                false,
                                1.0f,
                                "feed",
                                true,
                                false),
                        new RecipeRequirement<>(
                                BuiltinResources.FLUID,
                                HatchRole.INPUT,
                                new FluidRequirementStack(FluidRegistry.WATER, 10),
                                false,
                                1.0f,
                                "",
                                true,
                                false),
                        new RecipeRequirement<>(
                                BuiltinResources.ENERGY,
                                HatchRole.INPUT,
                                new EnergyRequirementStack(5, true),
                                true,
                                1.0f,
                                "",
                                true,
                                false),
                        new RecipeRequirement<>(
                                BuiltinResources.ITEM,
                                HatchRole.OUTPUT,
                                new ItemRequirementStack(Items.GOLD_INGOT, 0, 1),
                                false,
                                1.0f,
                                "",
                                true,
                                false)),
                Arrays.asList(
                        testCondition("dimension", ctx -> ctx.dimension() == 0),
                        testCondition("altitude", ctx -> ctx.altitude() >= 0 && ctx.altitude() <= 20),
                        testCondition("weather", ctx -> !ctx.raining() && !ctx.thundering()),
                        testCondition("time_of_day", ctx -> {
                            long t = ctx.worldTime() % 24000L;
                            return t >= 23000 || t <= 1000;
                        })),
                Collections.emptyList(),
                false,
                false,
                "rolling",
                RecipeCallbacks.EMPTY);
    }

    private Path write(String relative, String json) throws IOException {
        Path file = folder.getRoot().toPath().resolve(relative);
        Files.createDirectories(file.getParent());
        return Files.write(file, json.replace('\'', '"').getBytes(StandardCharsets.UTF_8));
    }

    private DefinitionIRBundle load() {
        return new ParallelJsonDefinitionLoader(types, 4).load(folder.getRoot().toPath());
    }

    private RegistrySnapshot compile(DefinitionIRBundle bundle) {
        return new RegistrySnapshotCompiler(types, adapters, 3).compile(bundle);
    }

    @Test
    public void adapterSelectionsAreCheckedOnGlobalAndIndividualRules() throws Exception {
        write("machinery/press.json", PRESS.replace("'normal','fast'", "'speed=1','speed=2'"));
        AdapterRuleSpec global = AdapterRuleSpec.builder()
                .controls(Collections.singletonMap("speeed", 1), Collections.emptyList())
                .build();
        AdapterRuleSpec child = AdapterRuleSpec.builder()
                .controls(Collections.singletonMap("speed", 3), Collections.emptyList())
                .build();
        AdapterBinding adapter = AdapterBinding.builder("press", "test:source")
                .global(global)
                .rule(child)
                .build();
        RegistrySnapshot result = compile(new DefinitionIRBundle.Builder()
                .add(load())
                .add(new AdapterBindingIR("ct", adapter))
                .build());
        assertFalse(result.report.valid());
        String errors = result.report.diagnostics.toString();
        assertTrue(errors, errors.contains("Unknown mode speeed=1"));
        assertTrue(errors, errors.contains("Unknown mode speed=3"));
    }

    @Test
    public void groupedModesMayExceedOneMaskButLegacyNamesMayNot() throws Exception {
        java.util.StringJoiner grouped = new java.util.StringJoiner(","), legacy = new java.util.StringJoiner(",");
        for (int i = 0; i < 40; i++) {
            grouped.add("'bank" + (i / 20) + "=" + (i % 20) + "'");
            legacy.add("'option" + i + "'");
        }
        write("machinery/press.json", PRESS.replace("'normal','fast'", grouped.toString()));
        DefinitionIRBundle parsed = load();
        assertTrue(parsed.report.diagnostics.toString(), parsed.report.valid());
        assertEquals(40, parsed.machines.get(0).meta.modes.size());
        assertTrue(compile(parsed).report.valid());
        write("machinery/press.json", PRESS.replace("'normal','fast'", legacy.toString()));
        assertFalse(load().report.valid());
    }

    @Test
    public void realControllerFormsAndFinishesTheScriptRecipeOnJsonMachine() throws Exception {
        write("machinery/z/mill.json", SECOND);
        write("machinery/a/press.json", PRESS);
        write("recipes/ignored.json", "{ broken json that must never be parsed");
        DefinitionIRBundle parsed = load();
        assertTrue(parsed.report.diagnostics.toString(), parsed.report.valid());
        assertEquals(ID, parsed.machines.get(0).meta.id);
        assertTrue(parsed.recipes.isEmpty());
        assertThrows(UnsupportedOperationException.class, parsed.recipes::clear);

        RecipeDefinitionIR biomeRecipe = new RecipeDefinitionIR(
                "crafttweaker",
                "biome",
                "mill",
                4,
                0,
                1,
                ~0,
                Collections.emptyList(),
                Arrays.asList(
                        testCondition("biome", ctx -> new ResourceLocation("minecraft:plains").equals(ctx.biome())),
                        testCondition("custom_data", ctx -> "on".equals(ctx.customData("flag")))),
                Collections.emptyList(),
                false,
                false,
                "");

        DefinitionIRBundle bundle = new DefinitionIRBundle.Builder()
                .add(parsed)
                .add(convertRecipe("modularmagic:convert", "press"))
                .add(biomeRecipe)
                .add(new AdapterBindingIR(
                        "crafttweaker",
                        AdapterBinding.builder("modularmagic:mill", "test:source")
                                .build()))
                .add(new AdapterBindingIR(
                        "crafttweaker",
                        AdapterBinding.builder("press", "test:source")
                                .global(AdapterRuleSpec.builder().priority(-2).build())
                                .build()))
                .build();
        RegistrySnapshot snapshot = compile(bundle);
        assertTrue(snapshot.report.diagnostics.toString(), snapshot.report.valid());
        assertEquals(1, reads.get());
        assertEquals(2, snapshot.machines.size());
        assertEquals(3, snapshot.books.get(ID).size());
        assertThrows(
                IllegalStateException.class,
                () -> snapshot.books.get(ID).resources().register(BuiltinResources.ITEM));
        assertThrows(UnsupportedOperationException.class, snapshot.books::clear);
        MachineDefinition press = snapshot.machines.get(ID);
        assertEquals(0x12ab34, press.meta.color);
        assertEquals(2, press.meta.maxExecutionSlots);
        assertEquals("Press", press.meta.displayName);
        assertEquals(3, press.blueprint.core.size());
        assertEquals(1, press.blueprint.modifiers.size());
        MachineDefinition mill = snapshot.machines.get(NamespaceAliases.parse("mill"));
        assertEquals(2, mill.blueprint.core.size());
        assertEquals(1, mill.blueprint.core.matcher(0).placementNbt().getInteger("v"));
        for (EnumFacing direction : EnumFacing.Plane.HORIZONTAL) {
            assertEquals(direction, press.compiled.get(direction).facing);
            assertEquals(5, mill.compiled.get(direction).maxBlockCount);
        }
        CompiledRecipe filter = snapshot.books.get(mill.meta.id).get(NamespaceAliases.parse("biome"));
        assertNotNull(filter.failure(ConditionContext.EMPTY));
        assertNull(filter.failure(new ConditionContext() {
            @Override
            public ResourceLocation biome() {
                return new ResourceLocation("minecraft:plains");
            }

            @Override
            public String customData(String key) {
                return "flag".equals(key) ? "on" : null;
            }
        }));
        CompiledRecipe recipe = snapshot.books.get(ID).get(NamespaceAliases.parse("convert"));
        assertEquals("rolling", recipe.jeiCategory);
        assertEquals(1, recipe.requiredModeMask);
        assertEquals("feed", recipe.input(0).get(0).selectorTag);
        assertTrue(recipe.hasPerTickRequirement);
        boolean prevDur = com.shiver.mmceu.core.config.MMCEUConfig.current.server.enableDurationMultiplier;
        com.shiver.mmceu.core.config.MMCEUConfig.current.server.enableDurationMultiplier = true;
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            RegistryHolder holder = new RegistryHolder();
            holder.swap(snapshot);
            HybridMultiStorage h = f.hatches[0].storage;
            h.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
            h.getEnergy().setEnergyLong(30);
            h.getFluids().fill(new FluidStack(FluidRegistry.WATER, 10), true);
            TileController tile = new TileController(
                    press, EnumFacing.NORTH, types, new CompiledRecipeDriver(snapshot.books.get(ID)));
            tile.attach(f.scheduler, f.index, f, holder);
            assertEquals(snapshot.snapshotVersion, tile.registrySnapshotVersion());
            f.form();
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            for (int tick = 1; tick <= 5; tick++) {
                f.scheduler.tick(tick);
                f.scheduler.awaitIdle();
                if (tick == 2) {
                    assertEquals(3, tile.slots().get(0).durationTicks());
                }
                if (tick >= 3) {
                    assertEquals(30 - (tick - 2) * 10, h.getEnergy().getEnergyLong());
                }
            }
            assertEquals(1, f.scheduler.stats().committedCount);
            assertEquals(0, h.getEnergy().getEnergyLong());
            assertNull(h.getFluids().getTankDirect(0));
            assertEquals(1, h.getItems().countItemMeta(Items.GOLD_INGOT, 0));
            tile.detach();
        } finally {
            com.shiver.mmceu.core.config.MMCEUConfig.current.server.enableDurationMultiplier = prevDur;
        }
    }

    @Test
    public void badMachineJsonAndInvalidIrAreIsolatedAndCannotBePublished() throws Exception {
        write("machinery/a.json", PRESS);
        RegistryHolder holder = new RegistryHolder();
        DefinitionIRBundle goodIr = new DefinitionIRBundle.Builder()
                .add(load())
                .add(convertRecipe("modularmagic:convert", "press"))
                .build();
        RegistrySnapshot good = compile(goodIr);
        holder.swap(good);

        write("machinery/b.json", PRESS.replace("modularmachinery:", "modularmagic:"));
        write("machinery/c.json", PRESS.replace("minecraft:stone@*", "minecraft:not_a_block"));
        write("machinery/d.json", "{ \"registryname\": \"broken\", \"parts\": [");

        DefinitionIRBundle badBundle = new DefinitionIRBundle.Builder()
                .add(load())
                .add(convertRecipe("modularmagic:convert", "press"))
                .add(convertRecipe("modularmagic:convert", "press"))
                .add(convertRecipe("no_machine", "bad"))
                .add(new AdapterBindingIR(
                        "crafttweaker",
                        AdapterBinding.builder("press", "bad:source").build()))
                .build();
        RegistrySnapshot failed = compile(badBundle);
        assertFalse(failed.report.valid());
        assertEquals(1, failed.machines.size());
        assertEquals(1, failed.books.get(ID).size());
        assertThrows(IllegalArgumentException.class, () -> holder.swap(failed));
        assertSame(good, holder.current());
        diagnostic(failed, "machinery/b.json", "$.registryname");
        diagnostic(failed, "machinery/c.json", "$.parts[0].elements");
        assertTrue(failed.report.errors >= 6);
    }

    private static void diagnostic(RegistrySnapshot snapshot, String file, String path) {
        assertTrue(
                snapshot.report.diagnostics.toString(),
                snapshot.report.diagnostics.stream()
                        .anyMatch(d -> d.sourceLocation.replace('\\', '/').endsWith(file)
                                && path.equals(d.jsonPath)
                                && !d.message.isEmpty()));
    }

    @Test
    public void loaderReadsPrimaryMachineryDirectly() throws IOException {
        write("primary/machinery/new.json", SECOND);
        Path root = folder.getRoot().toPath();
        DefinitionIRBundle primary = new ParallelJsonDefinitionLoader(types, 1).load(root.resolve("primary"));
        assertEquals(1, primary.machines.size());
        assertTrue(primary.machines.get(0).sourceLocation.endsWith("new.json"));

        DefinitionIRBundle missing = new ParallelJsonDefinitionLoader(types, 1).load(root.resolve("missing"));
        assertFalse(missing.report.valid());
    }

    @Test
    public void structureCanAddDurationAndInputAndOverrideOutputChance() throws Exception {
        write(
                "machinery/press.json",
                PRESS.replace(
                        "'modifier':{'target':'duration','multiplier':0.5}",
                        "'modifiers':[{'target':'duration','operation':0,'multiplier':-2},"
                                + "{'target':'item','operation':0,'multiplier':1},"
                                + "{'target':'item','io':'output','operation':1,'affectChance':true,'multiplier':0}]"));
        RegistrySnapshot snapshot = compile(new DefinitionIRBundle.Builder()
                .add(load())
                .add(convertRecipe("convert", "press"))
                .build());
        assertTrue(snapshot.report.diagnostics.toString(), snapshot.report.valid());
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            RegistryHolder holder = new RegistryHolder();
            holder.swap(snapshot);
            HybridMultiStorage h = f.hatches[0].storage;
            h.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 2));
            h.getEnergy().setEnergyLong(100);
            h.getFluids().fill(new FluidStack(FluidRegistry.WATER, 10), true);
            TileController tile = new TileController(
                    snapshot.machines.get(ID),
                    EnumFacing.NORTH,
                    types,
                    new CompiledRecipeDriver(snapshot.books.get(ID)));
            tile.attach(f.scheduler, f.index, f, holder);
            f.form();
            for (int i = 1; i <= 6; i++) {
                f.scheduler.tick(i);
                f.scheduler.awaitIdle();
                if (i == 2) {
                    assertEquals(4, tile.slots().get(0).durationTicks());
                }
            }
            assertEquals(1, f.scheduler.stats().committedCount);
            assertEquals(0, h.getItems().countItemMeta(Items.IRON_INGOT, 0));
            assertEquals(0, h.getItems().countItemMeta(Items.GOLD_INGOT, 0));
            tile.detach();
        }
    }

    @Test
    public void partialReloadSkipsDuplicateFilesAndMissingDependenciesButRejectsDuplicateScriptRecipes()
            throws Exception {
        write("machinery/a.json", PRESS);
        write("machinery/b.json", PRESS);
        write("machinery/c.json", SECOND);
        RegistryHolder holder = new RegistryHolder();
        DefinitionIRBundle.Builder scripts = new DefinitionIRBundle.Builder()
                .add(convertRecipe("valid", "press"))
                .add(convertRecipe("orphan", "missing"));
        ReloadCoordinator reload = new ReloadCoordinator(holder, types, adapters, 2, this::load, scripts::build);
        LoadReport partial = reload.reload();
        assertTrue(partial.diagnostics.toString(), partial.valid());
        assertTrue(partial.diagnostics.toString().contains("Duplicate machine"));
        assertTrue(partial.diagnostics.toString().contains("missing"));
        RegistrySnapshot live = holder.current();
        assertEquals(2, live.machines.size());
        assertNotNull(live.books.get(ID).get(NamespaceAliases.parse("valid")));
        assertEquals(live.machines.keySet(), live.books.keySet());
        scripts.add(convertRecipe("valid", "press"));
        assertFalse(reload.reload().valid());
        assertSame(live, holder.current());
    }

    @Test
    public void controllerScanAndLoaderAgreeOnNestedVariableFiles() throws IOException {
        Path root = folder.newFolder("machinery").toPath();
        Path nested = Files.createDirectories(root.resolve("pack/Variables/sub"));
        Files.writeString(nested.resolve("aliases.json"), "{\"registryName\":\"not_a_machine\"}");
        Files.writeString(root.resolve("skip.var.json"), "{\"registryName\":\"skip\"}");
        Files.writeString(root.resolve("pack/press.json"), PRESS.replace('\'', '"'));
        var bundle = new ParallelJsonDefinitionLoader(types, 1).loadMachinery(root);
        assertTrue(bundle.report.diagnostics.toString(), bundle.report.valid());
        assertEquals(1, bundle.machines.size());
        assertEquals(ID, bundle.machines.get(0).meta.id);
        var controllers = ModContent.scanDedicatedControllers(root);
        assertEquals(2, controllers.size());
        for (var controller : controllers) assertEquals(ID, controller.boundMachineId());
    }

    @Test
    public void changingTheModeMaskPreservesExecutionAndDisplaySettings() {
        var ir = new RecipeDefinitionIR(
                "test",
                "mode_copy",
                "press",
                12,
                -3,
                true,
                4,
                7,
                13,
                2,
                1,
                Collections.singletonList(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.DIAMOND, 0, 1))),
                Collections.emptyList(),
                Collections.emptyList(),
                true,
                false,
                "category",
                RecipeCallbacks.EMPTY,
                false,
                " thread ",
                Arrays.asList("tip", "more"),
                null,
                Collections.singletonMap("dial", 2),
                Collections.emptyList());
        assertSame(ir, ir.withModeMask(1));
        var changed = ir.withModeMask(8);
        var recipe = changed.compile(types);
        assertEquals(1, ir.requiredModeMask);
        assertEquals(8, recipe.requiredModeMask);
        assertEquals(ir.modeSelections, recipe.modeSelections);
        assertEquals(4, recipe.multipleParallelism);
        assertEquals(7, recipe.maxParallelismModifier);
        assertEquals(13, recipe.recipeMaxParallelism);
        assertEquals(2, recipe.maxThreads);
        assertEquals(-3, recipe.priority);
        assertTrue(recipe.recipeTick);
        assertFalse(recipe.factoryTick);
        assertFalse(recipe.visibleInJei);
        assertEquals("thread", recipe.threadName);
        assertEquals("category", recipe.jeiCategory);
        assertEquals(ir.tooltips, recipe.tooltips);
        assertEquals(1, recipe.inputCount());
    }
}
