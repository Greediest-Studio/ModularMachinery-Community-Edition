package com.shiver.mmceu.recipe.loader;

import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.HybridMultiStorage;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;
import com.shiver.mmceu.recipe.adapter.*;
import com.shiver.mmceu.structure.MachineDefinition;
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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class ParallelJsonLoaderAndCompilerTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private final ResourceTypeRegistry types = new ResourceTypeRegistry();
    private final AdapterRegistry adapters = new AdapterRegistry();
    private final AtomicInteger reads = new AtomicInteger();
    private static final ResourceLocation ID = NamespaceAliases.parse("press");
    private static final String PRESS = "{'registryname':'modularmachinery:press','localizedname':'Press',"
            + "'color':'#12ab34','modes':['normal','fast'],'has-factory':true,'max-threads':2,"
            + "'parts':[{'x':1,'elements':'minecraft:stone@*','tag':'feed'},"
            + "{'x':{'min':2,'max':3},'elements':['minecraft:stone@0','minecraft:dirt']}],"
            + "'modifiers':[{'x':4,'elements':'minecraft:stone','modifier':{'target':'duration','multiplier':0.5}}]}";
    private static final String SECOND = "{'registryname':'mill','requires-blueprint':true,"
            + "'parts':[{'x':[1,3],'elements':'minecraft:stone[variant=stone]','nbt':{'v':1}}],"
            + "'dynamic-patterns':[{'name':'banks','start':[5,0,0],'step':[1,0,0],'minSize':1,'maxSize':3,"
            + "'parts':[{'elements':'minecraft:stone'}]}]}";
    private static final String RECIPE = "{'registryName':'modularmagic:convert','machine':'press','recipeTime':6,"
            + "'priority':5,'maxParallel':1,'modes':['normal'],'jeiCategory':'rolling','requirements':["
            + "{'type':'modularmachinery:item','io-type':'input','item':'minecraft:iron_ingot','amount':1,'selector-tag':'feed'},"
            + "{'type':'modularmagic:fluid','io-type':'input','fluid':'water','amount':10},"
            + "{'type':'energy','io-type':'input','amount':5,'per-tick':true},"
            + "{'type':'item','io-type':'output','item':'minecraft:gold_ingot','amount':1,'chance':1}],"
            + "'conditions':[{'type':'dimension','value':0},{'type':'height','min':0,'max':20},"
            + "{'type':'weather','value':'clear'},{'type':'time','start':23000,'end':1000}]}";

    @BeforeClass public static void setup() { Bootstrap.register(); }
    public ParallelJsonLoaderAndCompilerTest() {
        BuiltinResources.registerAll(types);
        adapters.register(new TabularMachineSource<>("test:source", () -> {
            reads.incrementAndGet();
            return Arrays.asList(1, 2);
        }, (n, row) -> row.input(new ItemStack(Items.DIAMOND, n)).output(new ItemStack(Items.EMERALD))));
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

    @Test public void realControllerFormsAndFinishesTheJsonRecipe() throws Exception {
        write("machinery/z/mill.json", SECOND);
        write("machinery/a/press.json", PRESS);
        write("recipes/nested/convert.json", RECIPE);
        write("recipes/filter.json", "{'registryName':'biome','machine':'mill','recipeTime':4,'requirements':[],"
                + "'conditions':[{'type':'biome','value':'minecraft:plains'},{'type':'custom_data','key':'flag','value':'on'}]}");
        write("recipes/source.json", "{'machine':'modularmagic:mill','adapter':'test:source'}");
        DefinitionIRBundle parsed = load();
        assertTrue(parsed.report.diagnostics.toString(), parsed.report.valid());
        assertEquals(ID, parsed.machines.get(0).meta.id);
        assertThrows(UnsupportedOperationException.class, parsed.recipes::clear);
        DefinitionIRBundle bundle = new DefinitionIRBundle.Builder().add(parsed)
                .add(new AdapterBindingIR("crafttweaker", AdapterBinding.builder("press", "test:source")
                        .global(AdapterRuleSpec.builder().priority(-2).build()).build())).build();
        RegistrySnapshot snapshot = compile(bundle);
        assertTrue(snapshot.report.diagnostics.toString(), snapshot.report.valid());
        assertEquals(1, reads.get());
        assertEquals(2, snapshot.machines.size());
        assertEquals(3, snapshot.books.get(ID).size());
        assertThrows(IllegalStateException.class, () -> snapshot.books.get(ID).resources().register(BuiltinResources.ITEM));
        assertThrows(UnsupportedOperationException.class, snapshot.books::clear);
        MachineDefinition press = snapshot.machines.get(ID);
        assertEquals(0x12ab34, press.meta.color);
        assertEquals(2, press.meta.maxExecutionSlots);
        assertEquals("Press", press.meta.displayName);
        assertEquals(4, press.blueprint.core.size());
        MachineDefinition mill = snapshot.machines.get(NamespaceAliases.parse("mill"));
        assertTrue(mill.meta.requiresBlueprint);
        assertEquals(2, mill.blueprint.core.size());
        assertEquals(1, mill.blueprint.core.matcher(0).placementNbt().getInteger("v"));
        for (EnumFacing direction : EnumFacing.Plane.HORIZONTAL) {
            assertEquals(direction, press.compiled.get(direction).facing);
            assertEquals(5, mill.compiled.get(direction).maxBlockCount);
        }
        CompiledRecipe filter = snapshot.books.get(mill.meta.id).get(NamespaceAliases.parse("biome"));
        assertNotNull(filter.failure(ConditionContext.EMPTY));
        assertNull(filter.failure(new ConditionContext() {
            @Override public ResourceLocation biome() { return new ResourceLocation("minecraft:plains"); }
            @Override public String customData(String key) { return "flag".equals(key) ? "on" : null; }
        }));
        CompiledRecipe recipe = snapshot.books.get(ID).get(NamespaceAliases.parse("convert"));
        assertEquals("rolling", recipe.jeiCategory);
        assertEquals(1, recipe.requiredModeMask);
        assertEquals("feed", recipe.input(0).get(0).selectorTag);
        assertTrue(recipe.hasPerTickRequirement);
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            RegistryHolder holder = new RegistryHolder();
            holder.swap(snapshot);
            HybridMultiStorage h = f.hatches[0].storage;
            h.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
            h.getEnergy().setEnergyLong(15);
            h.getFluids().fill(new FluidStack(FluidRegistry.WATER, 10), true);
            TileController tile = new TileController(press, EnumFacing.NORTH, types, new CompiledRecipeDriver(snapshot.books.get(ID)));
            tile.attach(f.scheduler, f.index, f, holder);
            assertEquals(snapshot.snapshotVersion, tile.registrySnapshotVersion());
            f.form();
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            for (int tick = 1; tick <= 5; tick++) {
                f.scheduler.tick(tick);
                f.scheduler.awaitIdle();
                if (tick == 2) assertEquals(3, tile.slots().get(0).durationTicks());
            }
            assertEquals(1, f.scheduler.stats().committedCount);
            assertEquals(0, h.getEnergy().getEnergyLong());
            assertNull(h.getFluids().getTankDirect(0));
            assertEquals(1, h.getItems().countItemMeta(Items.GOLD_INGOT, 0));
            tile.detach();
        }
        System.out.println("5A JSON machines=2 direct=2 adapted=4 sourceReads=" + reads.get()
                + " orientations=8 formed=true gold=1 compileNs=" + snapshot.compilationNanos);
    }

    @Test public void badFilesAreIsolatedAndInvalidGenerationCannotBePublished() throws Exception {
        write("machinery/a.json", PRESS);
        write("recipes/a.json", RECIPE);
        RegistryHolder holder = new RegistryHolder();
        RegistrySnapshot good = compile(load());
        holder.swap(good);
        write("machinery/b.json", PRESS.replace("modularmachinery:", "modularmagic:"));
        write("machinery/c.json", PRESS.replace("minecraft:stone@*", "minecraft:not_a_block"));
        write("recipes/b.json", RECIPE);
        write("recipes/c.json", RECIPE.replace("convert", "no_machine").replace("'press'", "'bad'"));
        write("recipes/d.json", RECIPE.replace("convert", "bad_numbers").replace("Time':6", "Time':0").replace("Parallel':1", "Parallel':0"));
        write("recipes/e.json", "{'machine':'press','registryName':'incomplete'}");
        write("recipes/f.json", "{'machine':'press','adapter':'bad:source'}");
        write("recipes/g.json", RECIPE.replace("modularmagic:fluid", "invalid:type"));
        write("recipes/h.json", "{'machine':'press','requirements':[");
        write("recipes/i.json", RECIPE.replace("chance':1", "chance':2"));
        RegistrySnapshot failed = compile(load());
        assertFalse(failed.report.valid());
        assertEquals(1, failed.machines.size());
        assertEquals(1, failed.books.get(ID).size());
        assertThrows(IllegalArgumentException.class, () -> holder.swap(failed));
        assertSame(good, holder.current());
        diagnostic(failed, "machinery/b.json", "$.registryname");
        diagnostic(failed, "machinery/c.json", "$.parts[0].elements");
        diagnostic(failed, "recipes/b.json", "$.registryName");
        diagnostic(failed, "recipes/c.json", "$.machine");
        diagnostic(failed, "recipes/d.json", "$.recipeTime");
        diagnostic(failed, "recipes/d.json", "$.maxParallel");
        diagnostic(failed, "recipes/e.json", "$.recipeTime");
        diagnostic(failed, "recipes/f.json", "$.adapter");
        diagnostic(failed, "recipes/g.json", "$.requirements[1].type");
        diagnostic(failed, "recipes/h.json", "$.requirements[0]");
        diagnostic(failed, "recipes/i.json", "$.requirements[3].chance");
        assertEquals(11, failed.report.errors);
        System.out.println("5A diagnostics=" + failed.report.errors + " goodRows=1 rejectedSwap=true");
    }

    private static void diagnostic(RegistrySnapshot snapshot, String file, String path) {
        assertTrue(snapshot.report.diagnostics.toString(), snapshot.report.diagnostics.stream().anyMatch(d ->
                d.sourceLocation.replace('\\','/').endsWith(file) && path.equals(d.jsonPath) && !d.message.isEmpty()));
    }

    @Test public void fallbackDoesNotOverlayThePrimarySubtree() throws IOException {
        write("fallback/machinery/old.json", PRESS);
        write("fallback/recipes/duplicate.json", RECIPE);
        write("primary/recipes/new.json", RECIPE);
        Path root = folder.getRoot().toPath();
        DefinitionIRBundle ir = new ParallelJsonDefinitionLoader(types, 1).load(root.resolve("primary"), root.resolve("fallback"));
        assertEquals(1, ir.recipes.size());
        assertTrue(ir.recipes.get(0).sourceLocation.endsWith("new.json"));
        assertTrue(compile(ir).report.valid());
    }
}
