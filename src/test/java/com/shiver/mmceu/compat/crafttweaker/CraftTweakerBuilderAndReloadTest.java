package com.shiver.mmceu.compat.crafttweaker;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.compat.adapter.VanillaFurnaceAdapter;
import com.shiver.mmceu.compat.crafttweaker.builder.*;
import com.shiver.mmceu.compat.crafttweaker.controller.MachineController;
import com.shiver.mmceu.compat.crafttweaker.value.*;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.loader.*;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.liquid.ILiquidStack;
import crafttweaker.api.oredict.IOreDictEntry;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.lang.ref.WeakReference;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class CraftTweakerBuilderAndReloadTest {
    private static final String LEGACY = "modularmachinery:mega_forge";
    private static final ResourceLocation MACHINE = new ResourceLocation("mmceu:mega_forge");
    private static final ResourceLocation RECIPE = new ResourceLocation("mmceu:smelt");
    private static final String ORE = "mmceu5b2Gold";
    private final CraftTweakerIRBridge bridge = CraftTweakerIRBridge.GLOBAL;
    private final RegistryHolder holder = new RegistryHolder();
    private final int[] starts = new int[11], finishes = new int[11], checks = new int[11];
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();
    private ControllerFixture fixture;
    private TileController tile;
    private ZenUtilsReloadBridge reload;
    private Path json;
    private int bookSize, furnaceFinishes;

    @BeforeClass public static void bootstrap() {
        Bootstrap.register();
        OreDictionary.registerOre(ORE, new ItemStack(Items.GOLD_INGOT));
    }

    @After public void close() {
        if (tile != null) tile.detach();
        if (fixture != null) fixture.close();
        bridge.abortReload();
        bridge.clearForReload();
    }

    @Test public void everyZenRegistrationLivesUnderTheFacade() throws Exception {
        int classes = 0, expansions = 0;
        Set<String> registered = new TreeSet<>();
        try (Stream<Path> paths = Files.walk(Paths.get("build/classes/java/main"))) {
            for (Iterator<Path> it = paths.filter(p -> p.toString().endsWith(".class")).iterator(); it.hasNext();) {
                ClassNode node = new ClassNode();
                new ClassReader(Files.readAllBytes(it.next())).accept(node,
                        ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
                if (node.visibleAnnotations == null || node.visibleAnnotations.stream()
                        .noneMatch(a -> "Lcrafttweaker/annotations/ZenRegister;".equals(a.desc))) continue;
                assertTrue(node.name, node.name.startsWith("com/shiver/mmceu/compat/crafttweaker/"));
                assertTrue(node.name, registered.add(node.name));
                if (node.visibleAnnotations.stream().anyMatch(a -> a.desc.endsWith("/ZenClass;"))) classes++;
                if (node.visibleAnnotations.stream().anyMatch(a -> a.desc.endsWith("/ZenExpansion;"))) expansions++;
            }
        }
        assertEquals(68, registered.size());
        assertEquals(67, classes);
        assertEquals(1, expansions);
    }

    private void setup() throws Exception {
        fixture = new ControllerFixture(1, 1, 0);
        // Exercise script compilation with API-free descriptors and no mod classes.
        for (String id : "aura constellation grid_power rainbow life_essence starlight will mana impetus".split(" "))
            fixture.types.register(com.shiver.mmceu.compat.magic.MagicResourceType.of(id));
        AdapterRegistry adapters = new AdapterRegistry();
        adapters.register(new VanillaFurnaceAdapter());
        Path root = temporary.getRoot().toPath();
        json = temporary.newFolder("machinery").toPath().resolve("json.json");
        Files.write(json, ("{\"registryname\":\"json_machine\",\"parts\":[{\"x\":1,\"y\":0,\"z\":0,"
                + "\"elements\":[\"minecraft:stone\"]}]}").getBytes(StandardCharsets.UTF_8));
        ReloadCoordinator coordinator = new ReloadCoordinator(holder, fixture.types, adapters, 2,
                () -> new ParallelJsonDefinitionLoader(fixture.types, 2).load(root), bridge::snapshot);
        reload = new ZenUtilsReloadBridge(bridge, coordinator);
    }

    // Only the CT value wrappers are simulated. All builders, registries, storage and scheduling are real.
    private static <T> T value(Class<T> type, Object raw) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getInternal": return raw;
                case "getName": return raw.toString();
                case "getAmount": return raw instanceof FluidStack ? ((FluidStack) raw).amount : 1;
                default: throw new AssertionError(method);
            }
        }));
    }
    private static IItemStack item(Item item) { return value(IItemStack.class, new ItemStack(item)); }

    private void scripts(int version) {
        MachineBuilder.registerMachine(LEGACY, "Forge " + version);
        MachineBuilder machine = MachineBuilder.getBuilder("mmceu:mega_forge");
        BlockArrayBuilder array = machine.getBlockArrayBuilder();
        array.addBlock(1, 0, 0, "minecraft:stone").setTag("primary")
                .addBlock(2, 0, 0, "minecraft:stone")
                .addBlock(4, 0, 0, "minecraft:stone").setTag("secondary")
                .addBlock(5, 0, 0, "minecraft:stone").setTag("output");
        MachineModifier.addControllerMode(LEGACY, ControllerMode.create("mode", 7)
                .addMode(7, "Forge").addMode(9, "Other"));
        MachineModifier.addSmartInterfaceType(LEGACY, SmartInterfaceType.create("heat", 3));
        machine.addSingleBlockModifier(2, 0, 0, "minecraft:stone", "upgrade",
                new RecipeModifier("duration", "input", 1, 1, false));
        machine.build();
        IngredientArrayPrimer options = IngredientArrayBuilder.newBuilder()
                .addIngredients(item(Items.FLINT), item(Items.COAL));
        RecipeBuilder.newBuilder("modularmachinery:smelt", LEGACY, 30, 100)
                .addItemInput(item(Items.IRON_INGOT))
                .addItemInput(value(IOreDictEntry.class, ORE), 1)
                .addIngredientArrayInput(options)
                .addFluidInput(value(ILiquidStack.class, new FluidStack(FluidRegistry.WATER, 250)))
                .addEnergyPerTickInput(2).addModeSelect("mode", 7)
                .addItemOutput(item(Items.DIAMOND)).setChance(1)
                .addItemOutput(item(Items.EMERALD)).setChance(0.25f)
                .addPreCheckHandler(e -> checks[version]++)
                .addStartHandler(e -> starts[version]++)
                .addFinishHandler(e -> finishes[version]++).build();

        RecipeAdapterBuilder adapter = RecipeAdapterBuilder.create(LEGACY, "minecraft:furnace");
        adapter.forOutput(item(Items.GOLD_INGOT)).remove().build();
        adapter.forInput(item(Item.getItemFromBlock(Blocks.IRON_ORE))).setJEICategory("iron")
                .addFinishHandler(event -> furnaceFinishes++).build();
        adapter.addModifier(new RecipeModifier("item", "output", 2, 1, false)).build();
    }

    private void publish(int version) {
        reload.beforeScripts();
        scripts(version);
        LoadReport report = reload.afterScripts(true);
        assertTrue(report.diagnostics.toString(), report.valid());
        RegistrySnapshot live = holder.current();
        assertEquals(2, live.machines.size());
        assertTrue(live.machines.containsKey(new ResourceLocation("mmceu:json_machine")));
        assertEquals(Collections.singletonList("heat"), live.machines.get(MACHINE).behavior.smartInterfacePresets);
        CompiledRecipeBook book = live.books.get(MACHINE);
        if (version == 1) bookSize = book.size();
        assertEquals(bookSize, book.size());
        assertNotNull(book.get(RECIPE));
        assertEquals(1, book.get(RECIPE).requiredModeMask);
        assertEquals(1, bridge.snapshot().recipes.size());
        assertEquals(1, bridge.snapshot().adapters.size());
        assertEquals(1, bridge.snapshot().machines.size());
        if (tile != null) {
            fixture.form();
            assertEquals(live.snapshotVersion, tile.registrySnapshotVersion());
            assertSame(book, ((CraftTweakerDriver) tile.driver()).book());
        }
    }

    private void attach() {
        RegistrySnapshot live = holder.current();
        CompiledRecipeBook book = live.books.get(MACHINE);
        tile = new TileController(live.machines.get(MACHINE), EnumFacing.NORTH, book.resources(), bridge.driver(book));
        fixture.hatches[0].storage.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        fixture.hatches[0].storage.getItems().setStackInSlot(1, new ItemStack(Items.GOLD_INGOT));
        fixture.dynamic[0].storage.getItems().setStackInSlot(0, new ItemStack(Items.FLINT));
        fixture.hatches[0].storage.getFluids().fill(new FluidStack(FluidRegistry.WATER, 250), true);
        fixture.hatches[0].storage.getEnergy().setEnergyLong(5000);
        tile.attach(fixture.scheduler, fixture.index, fixture, holder);
        fixture.form();
        assertEquals(7, MachineController.of(tile).getControllerMode("mode"));
        if (book.get(RECIPE) != null) assertTrue(MachineController.of(tile).hasModifier("mmceu:structure/0"));
        assertEquals("FORMED", tile.structure().structureState().name());
    }

    private void tick(int count) throws Exception {
        for (int i = 0; i < count; i++) {
            fixture.scheduler.tick(fixture.scheduler.currentTick() + 1);
            fixture.scheduler.awaitIdle();
        }
        assertEquals(0, fixture.scheduler.searchErrors());
    }

    private int count(Item item) {
        int total = 0;
        for (ControllerFixture.Hatch hatch : Arrays.asList(fixture.hatches[0], fixture.dynamic[0], fixture.dynamic[1])) {
            for (int i = 0; i < 2; i++) {
                ItemStack stack = hatch.storage.getItems().getStackInSlot(i);
                if (stack.getItem() == item) total += stack.getCount();
            }
        }
        return total;
    }

    @Test public void scriptsAndFurnaceRunOnOneController() throws Exception {
        setup();
        publish(1);
        CompiledRecipeBook book = holder.current().books.get(MACHINE);
        boolean iron = false;
        for (int i = 0; i < book.size(); i++) {
            CompiledRecipe recipe = book.at(i);
            if (recipe.id.equals(RECIPE)) continue;
            ItemRequirementStack output = (ItemRequirementStack) recipe.output(0).get(0).stack;
            assertNotSame(Items.GOLD_INGOT, output.item());
            if ("iron".equals(recipe.jeiCategory)) {
                assertSame(Items.IRON_INGOT, output.item());
                assertEquals(2, output.amount());
                iron = true;
            }
        }
        assertTrue(iron);
        attach();
        tick(5);
        assertEquals(1, checks[1]);
        assertEquals(1, starts[1]);
        tick(35);
        assertEquals(1, finishes[1]);
        assertEquals(1, count(Items.DIAMOND));
        assertEquals(0, count(Items.FLINT));
        assertEquals(0, count(Items.GOLD_INGOT));
        assertEquals(4940, fixture.hatches[0].storage.getEnergy().getEnergyLong());
        assertTrue(fixture.dynamic[1].storage.getItems().insertItem(0, new ItemStack(Blocks.IRON_ORE), false).isEmpty());
        assertEquals(1, count(Item.getItemFromBlock(Blocks.IRON_ORE)));
        tick(135);
        assertEquals(2, count(Items.IRON_INGOT));
        assertEquals(2540, fixture.hatches[0].storage.getEnergy().getEnergyLong());
        assertEquals(1, furnaceFinishes);
        System.out.println("CT and minecraft:furnace completed, energy=2540, iron=2");
    }

    private void catalyticScript() {
        MachineBuilder.registerMachine(LEGACY, "Catalyst");
        MachineBuilder.getBuilder(LEGACY).getBlockArrayBuilder()
                .addBlock(1, 0, 0, "minecraft:stone").setTag("primary")
                .addBlock(4, 0, 0, "minecraft:stone").setTag("secondary")
                .addBlock(5, 0, 0, "minecraft:stone").setTag("output");
        MachineModifier.addControllerMode(LEGACY, ControllerMode.create("mode", 7).addMode(7, "Forge"));
        RecipeBuilder.newBuilder("catalytic", LEGACY, 10)
                .addItemInput(item(Items.IRON_INGOT))
                .addCatalystInput(item(Items.GOLD_INGOT), new String[0],
                        new RecipeModifier[]{new RecipeModifier("item", "output", 2, 1, false)}, false)
                .addRandomItemOutput(IngredientArrayBuilder.newBuilder()
                        .addChancedIngredient(item(Items.EMERALD), 0).addIngredient(item(Items.DIAMOND)))
                .build();
    }

    @Test public void optionalCatalystAndRolledOutputSurviveReload() throws Exception {
        setup();
        reload.beforeScripts();
        catalyticScript();
        assertTrue(reload.afterScripts(true).valid());
        attach();
        tick(5);
        assertEquals(0, count(Items.GOLD_INGOT));
        reload.beforeScripts();
        catalyticScript();
        assertTrue(reload.afterScripts(true).valid());
        fixture.form();
        tick(12);
        assertEquals(2, count(Items.DIAMOND));
        fixture.dynamic[1].storage.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        tick(16);
        assertEquals(3, count(Items.DIAMOND));
        assertEquals(0, count(Items.EMERALD));
    }

    @Test public void gasRequirementsUseTheRegisteredType() throws Exception {
        setup();
        com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin plugin =
                new com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin();
        plugin.registerResources(fixture.types);
        mekanism.api.gas.Gas gas = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu5b2", 0x223344));
        reload.beforeScripts();
        scripts(1);
        RecipeBuilder.newBuilder("gas_cost", LEGACY, 2).addGasInput(gas.getName(), 30)
                .addGasOutput(gas.getName(), 20).build();
        LoadReport report = reload.afterScripts(true);
        assertTrue(report.diagnostics.toString(), report.valid());
        CompiledRecipe gasRecipe = holder.current().books.get(MACHINE).get(new ResourceLocation("mmceu:gas_cost"));
        assertSame(fixture.types.getById(new ResourceLocation("mmceu:gas")), gasRecipe.input(0).type);
    }

    @Test public void allMagicExpansionsCompileWithoutOptionalMods() throws Exception {
        setup();
        reload.beforeScripts();
        scripts(1);
        RecipePrimer p = RecipeBuilder.newBuilder("magic", LEGACY, 12);
        MagicPrimer.addAuraInput(p, "a", 1);
        MagicPrimer.addAuraOutput(p, "a", 2);
        MagicPrimer.addAuraInput(p, "b", 3, 20, 1);
        MagicPrimer.addAuraOutput(p, "b", 4, 20, 1);
        MagicPrimer.addConstellationInput(p, "armara");
        MagicPrimer.addGridPowerInput(p, 6);
        MagicPrimer.addGridPowerOutput(p, 7);
        MagicPrimer.addRainbowInput(p);
        MagicPrimer.addLifeEssenceInput(p, 9, true);
        MagicPrimer.addLifeEssenceOutput(p, 10, false);
        MagicPrimer.addStarlightInput(p, 11.5f);
        MagicPrimer.addStarlightOutput(p, 12.5f);
        MagicPrimer.addWillInput(p, "raw", 13);
        MagicPrimer.addWillOutput(p, "raw", 14);
        MagicPrimer.addWillInput(p, "raw", 15, 0, 40);
        MagicPrimer.addWillOutput(p, "raw", 16, 0, 40);
        MagicPrimer.addManaInput(p, 17, true);
        MagicPrimer.addManaOutput(p, 18, false);
        MagicPrimer.addImpetusInput(p, 19);
        MagicPrimer.addImpetusOutput(p, 20);
        p.build();
        List<RecipeRequirement<?, ?, ?>> lines = bridge.snapshot().recipes.get(1).requirements;
        assertEquals(20, lines.size());
        Set<String> keys = new HashSet<>();
        for (RecipeRequirement<?, ?, ?> line : lines) {
            assertSame(fixture.types.getById(line.type.id()), line.type);
            keys.add(((com.shiver.mmceu.compat.magic.MagicResourceType.Cost) line.stack).key());
        }
        assertEquals(20, keys.size());
        assertEquals("11.5", ((com.shiver.mmceu.compat.magic.MagicResourceType.Cost) lines.get(10).stack).displayAmount());
        assertTrue(lines.get(16).perTick);
        LoadReport report = reload.afterScripts(true);
        assertTrue(report.diagnostics.toString(), report.valid());
        CompiledRecipe magic = holder.current().books.get(MACHINE).get(new ResourceLocation("mmceu:magic"));
        int inputs = 0, outputs = 0;
        for (int i = 0; i < magic.inputCount(); i++) inputs += magic.input(i).size();
        for (int i = 0; i < magic.outputCount(); i++) outputs += magic.output(i).size();
        assertEquals(11, inputs);
        assertEquals(9, outputs);
    }

    @Test public void plainReloadReusesFrozenCallbacksWithoutZenUtils() throws Exception {
        setup();
        scripts(1);
        RecipePrimer abandoned = RecipeBuilder.newBuilder("smelt", LEGACY, 20);
        abandoned.addStartHandler(e -> fail("Unbuilt primer leaked an event"));
        assertTrue(reload.reload(null).valid());
        attach();
        tick(5);
        assertTrue(reload.reload(null).valid());
        fixture.form();
        tick(35);
        assertEquals(1, starts[1]);
        assertEquals(1, finishes[1]);
    }

    @Test public void rejectedScriptsAndMalformedJsonKeepLiveHandlersAndBook() throws Exception {
        setup();
        publish(1);
        attach();
        RegistrySnapshot previous = holder.current();
        reload.beforeScripts();
        scripts(2);
        assertFalse(reload.afterScripts(false).valid());
        assertSame(previous, holder.current());
        reload.beforeScripts();
        scripts(3);
        RecipeBuilder.newBuilder("smelt", LEGACY, 1).build();
        LoadReport report = reload.afterScripts(true);
        assertFalse(report.valid());
        assertTrue(report.diagnostics.toString().contains("Duplicate recipe"));
        assertSame(previous, holder.current());
        Files.write(json, new byte[]{'{'});
        reload.beforeScripts();
        scripts(4);
        assertFalse(reload.afterScripts(true).valid());
        assertSame(previous, holder.current());
        tick(40);
        assertEquals(1, finishes[1]);
        assertEquals(1, Arrays.stream(finishes).sum());
        assertEquals(1, Arrays.stream(starts).sum());
    }

    @Test public void tenReloadsMigratePaidWorkAndReleaseAllNineSnapshots() throws Exception {
        setup();
        List<WeakReference<RegistrySnapshot>> previous = new ArrayList<>();
        for (int version = 1; version <= 10; version++) {
            if (version > 1) previous.add(new WeakReference<>(holder.current()));
            publish(version);
            if (version == 1) attach();
            tick(version == 1 ? 5 : 1);
            assertEquals(1, starts[1]);
            assertEquals(1, Arrays.stream(starts).sum());
            assertEquals(0, count(Items.IRON_INGOT));
        }
        tick(30);
        assertEquals(1, finishes[10]);
        assertEquals(1, Arrays.stream(finishes).sum());
        assertEquals(1, count(Items.DIAMOND));
        assertEquals(4940, fixture.hatches[0].storage.getEnergy().getEnergyLong());
        for (int attempt = 0; attempt < 40 && previous.stream().anyMatch(r -> r.get() != null); attempt++) {
            System.gc();
            Thread.sleep(20);
        }
        long collected = previous.stream().filter(r -> r.get() == null).count();
        System.out.println("10 reloads, GC=" + collected + "/9, one debit, one start, one finish in generation 10");
        assertEquals(9, collected);
    }
}
