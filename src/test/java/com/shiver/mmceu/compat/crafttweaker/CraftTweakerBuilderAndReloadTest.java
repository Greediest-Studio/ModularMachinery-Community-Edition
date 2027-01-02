package com.shiver.mmceu.compat.crafttweaker;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.client.preview.data.PreviewStructureBuilder;
import com.shiver.mmceu.client.preview.data.PreviewUpgrade;
import com.shiver.mmceu.compat.crafttweaker.builder.*;
import com.shiver.mmceu.compat.crafttweaker.controller.FactoryRecipeThread;
import com.shiver.mmceu.compat.crafttweaker.controller.MachineController;
import com.shiver.mmceu.compat.crafttweaker.value.*;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.loader.*;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.liquid.ILiquidStack;
import crafttweaker.api.oredict.IOreDictEntry;
import java.lang.ref.WeakReference;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.init.Blocks;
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
import org.junit.*;
import org.junit.rules.TemporaryFolder;

public class CraftTweakerBuilderAndReloadTest {
    private static final String LEGACY = "modularmachinery:mega_forge";
    private static final ResourceLocation MACHINE = new ResourceLocation("mmceu:mega_forge");
    private static final ResourceLocation RECIPE = new ResourceLocation("mmceu:smelt");
    private static final String ORE = "mmceu5b2Gold";
    private final CraftTweakerIRBridge bridge = CraftTweakerIRBridge.GLOBAL;
    private final RegistryHolder holder = new RegistryHolder();
    private final int[] starts = new int[11], finishes = new int[11], checks = new int[11];

    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    private ControllerFixture fixture;
    private TileController tile;
    private ZenUtilsReloadBridge reload;
    private Path json;
    private int bookSize, furnaceFinishes;

    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
        OreDictionary.registerOre(ORE, new ItemStack(Items.GOLD_INGOT));
    }

    @After
    public void close() {
        if (tile != null) {
            tile.detach();
        }
        if (fixture != null) {
            fixture.close();
        }
        bridge.abortReload();
        bridge.clearForReload();
    }

    private void setup() throws Exception {
        fixture = new ControllerFixture(1, 1, 0);
        for (String id : "life_essence mana impetus".split(" ")) {
            fixture.types.register(com.shiver.mmceu.compat.magic.MagicResourceType.of(id));
        }
        fixture.types.register(com.shiver.mmceu.compat.magic.naturesaura.AuraResourceType.INSTANCE);
        fixture.types.register(com.shiver.mmceu.compat.magic.astralsorcery.StarlightResourceType.INSTANCE);
        fixture.types.register(com.shiver.mmceu.compat.magic.bloodmagic.MeteorResourceType.INSTANCE);
        fixture.types.register(com.shiver.mmceu.compat.multichunk.CompatResourceTypes.WILL);
        fixture.types.register(com.shiver.mmceu.compat.multichunk.CompatResourceTypes.VIS);
        fixture.types.register(com.shiver.mmceu.compat.multichunk.CompatResourceTypes.FLUX);
        fixture.types.register(com.shiver.mmceu.compat.multichunk.CompatResourceTypes.RADIATION);
        AdapterRegistry adapters = new AdapterRegistry();
        adapters.register(new com.shiver.mmceu.recipe.adapter.TabularMachineSource<>(
                "test:ore_processing",
                () -> java.util.Arrays.asList(net.minecraft.init.Blocks.IRON_ORE, net.minecraft.init.Blocks.GOLD_ORE),
                (ore, row) -> row.input(new net.minecraft.item.ItemStack(ore))
                        .output(new net.minecraft.item.ItemStack(
                                ore == net.minecraft.init.Blocks.IRON_ORE ? Items.IRON_INGOT : Items.GOLD_INGOT))
                        .duration(120)
                        .energyPerTick(20)));
        Path root = temporary.getRoot().toPath();
        json = temporary.newFolder("machinery").toPath().resolve("json.json");
        Files.write(
                json,
                ("{\"registryname\":\"json_machine\",\"parts\":[{\"x\":1,\"y\":0,\"z\":0,"
                                + "\"elements\":[\"minecraft:stone\"]}]}")
                        .getBytes(StandardCharsets.UTF_8));
        ReloadCoordinator coordinator = new ReloadCoordinator(
                holder,
                fixture.types,
                adapters,
                2,
                () -> new ParallelJsonDefinitionLoader(fixture.types, 2).load(root),
                bridge::snapshot);
        reload = new ZenUtilsReloadBridge(bridge, coordinator);
    }

    private static <T> T value(Class<T> type, Object raw) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getInternal":
                    return raw;
                case "getName":
                    return raw.toString();
                case "getAmount":
                    return raw instanceof FluidStack ? ((FluidStack) raw).amount : 1;
                default:
                    throw new AssertionError(method);
            }
        }));
    }

    private static IItemStack item(Item item) {
        return value(IItemStack.class, new ItemStack(item));
    }

    private void scripts(int version) {
        MachineBuilder.registerMachine(LEGACY, "Forge " + version);
        MachineBuilder machine = MachineBuilder.getBuilder("mmceu:mega_forge");
        BlockArrayBuilder array = machine.getBlockArrayBuilder();
        array.addBlock(1, 0, 0, "minecraft:stone")
                .setTag("primary")
                .addBlock(2, 0, 0, "minecraft:stone")
                .addBlock(4, 0, 0, "minecraft:stone")
                .setTag("secondary")
                .addBlock(5, 0, 0, "minecraft:stone")
                .setTag("output");
        MachineModifier.addControllerMode(
                LEGACY, ControllerMode.create("mode", 7).addMode(7, "Forge").addMode(9, "Other"));
        MachineModifier.addSmartInterfaceType(LEGACY, SmartInterfaceType.create("heat", 3));
        machine.addSingleBlockModifier(
                2, 0, 0, "minecraft:stone", "upgrade", new RecipeModifier("duration", "input", 1, 1, false));
        machine.build();
        IngredientArrayPrimer options =
                IngredientArrayBuilder.newBuilder().addIngredients(item(Items.FLINT), item(Items.COAL));
        RecipeBuilder.newBuilder("modularmachinery:smelt", LEGACY, 30, 100)
                .addItemInput(item(Items.IRON_INGOT))
                .addItemInput(value(IOreDictEntry.class, ORE), 1)
                .addIngredientArrayInput(options)
                .addFluidInput(value(ILiquidStack.class, new FluidStack(FluidRegistry.WATER, 250)))
                .addEnergyPerTickInput(2)
                .addModeSelect("mode", 7)
                .addItemOutput(item(Items.DIAMOND))
                .setChance(1)
                .addItemOutput(item(Items.EMERALD))
                .setChance(0.25f)
                .addPreCheckHandler(e -> checks[version]++)
                .addFactoryStartHandler(e -> starts[version]++)
                .addFactoryFinishHandler(e -> finishes[version]++)
                .build();

        RecipeAdapterBuilder adapter = RecipeAdapterBuilder.create(LEGACY, "test:ore_processing");
        adapter.forOutput(item(Items.GOLD_INGOT)).remove().build();
        adapter.forInput(item(Item.getItemFromBlock(Blocks.IRON_ORE)))
                .setJEICategory("iron")
                .addFactoryFinishHandler(event -> furnaceFinishes++)
                .build();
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
        assertFalse(live.machines.get(MACHINE).meta.modeButton("mode").visible);
        CompiledRecipeBook book = live.books.get(MACHINE);
        if (version == 1) {
            bookSize = book.size();
        }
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
        if (book.get(RECIPE) != null) {
            assertTrue(MachineController.of(tile).hasModifier("mmceu:structure/0"));
        }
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
        for (ControllerFixture.Hatch hatch :
                Arrays.asList(fixture.hatches[0], fixture.dynamic[0], fixture.dynamic[1])) {
            for (int i = 0; i < 2; i++) {
                ItemStack stack = hatch.storage.getItems().getStackInSlot(i);
                if (stack.getItem() == item) {
                    total += stack.getCount();
                }
            }
        }
        return total;
    }

    @Test
    public void adapterModeTyposAreReportedAfterDeferredModeEdits() throws Exception {
        setup();
        reload.beforeScripts();
        MachineModifier.addControllerMode(
                "json_machine", ControllerMode.create("speed", 7).addMode(7, "Fast"));
        RecipeAdapterBuilder adapter = RecipeAdapterBuilder.create("json_machine", "test:ore_processing");
        adapter.addModeSelect("speed", 7);
        RecipeAdapterRule rule = adapter.forInput(item(Items.IRON_INGOT));
        rule.addModeSelect("speeed", 7);
        rule.build();
        adapter.build();
        LoadReport report = reload.afterScripts(true);
        assertFalse(report.valid());
        String errors = report.diagnostics.toString();
        assertTrue(errors, errors.contains("Unknown mode speeed=7"));
        assertFalse(errors, errors.contains("Unknown mode speed=7"));
    }

    @Test
    public void scriptsPublishHatchRulesAndRecipeWearAndClearThemOnReload() throws Exception {
        setup();
        for (boolean enabled : new boolean[] {true, false}) {
            reload.beforeScripts();
            MachineBuilder.registerMachine(LEGACY, "Forge");
            MachineBuilder machine = MachineBuilder.getBuilder(LEGACY);
            machine.getBlockArrayBuilder().addBlock(1, 0, 0, "minecraft:stone");
            if (enabled) {
                machine.setMaintenance(true);
                MachineModifier.setMuffler(LEGACY, true);
            }
            machine.build();
            var recipe = RecipeBuilder.newBuilder("mmceu:wear", LEGACY, 10, 0)
                    .addItemInput(item(Items.IRON_INGOT))
                    .addItemOutput(item(Items.GOLD_INGOT));
            if (enabled) recipe.setMaintenanceMultiplier(0.25f);
            recipe.build();
            RecipeBuilder.newBuilder("mmceu:no_wear", LEGACY, 10, 0)
                    .addItemInput(item(Items.GOLD_INGOT))
                    .addItemOutput(item(Items.IRON_INGOT))
                    .setMaintenanceMultiplier(-1f)
                    .build();
            LoadReport report = reload.afterScripts(true);
            assertTrue(report.diagnostics.toString(), report.valid());
            var behavior = holder.current().machines.get(MACHINE).behavior;
            assertEquals(enabled, behavior.maintenance);
            assertEquals(enabled, behavior.muffler);
            assertEquals(
                    0f,
                    holder.current()
                            .books
                            .get(MACHINE)
                            .get(new ResourceLocation("mmceu:no_wear"))
                            .maintenanceMultiplier,
                    0);
            assertEquals(
                    enabled ? .25f : 1f,
                    holder.current().books.get(MACHINE).get(new ResourceLocation("mmceu:wear")).maintenanceMultiplier,
                    0);
        }
    }

    @Test
    public void scriptModifiersFollowTheWorldAndPublishOnlyChanges() throws Exception {
        setup();
        reload.beforeScripts();
        MachineBuilder.registerMachine(LEGACY, "Forge");
        MachineBuilder machine = MachineBuilder.getBuilder(LEGACY);
        machine.getBlockArrayBuilder().addBlock(1, 0, 0, "minecraft:stone").setTag("feed");
        machine.addSingleBlockModifier(
                1,
                0,
                0,
                "minecraft:glass",
                "lens",
                new RecipeModifier("duration", "input", 0.5f, 1, false),
                new RecipeModifier("energy", "input", 0.25f, 1, false));
        machine.addMultiBlockModifier(MultiBlockModifierBuilder.newBuilder("pair")
                .setBlockArray(BlockArrayBuilder.newBuilder()
                        .addBlock(2, 0, 0, "minecraft:dirt")
                        .addBlock(3, 0, 0, "minecraft:dirt")
                        .getBlockArray())
                .addModifier(new RecipeModifier("duration", "input", 0.5f, 1, false))
                .build());
        machine.build();
        int[] updates = {0};
        com.shiver.mmceu.compat.crafttweaker.event.MMEvents.onStructureUpdate(LEGACY, event -> updates[0]++);
        LoadReport report = reload.afterScripts(true);
        assertTrue(report.diagnostics.toString(), report.valid());
        MachineDefinition def = holder.current().machines.get(MACHINE);
        assertEquals(1, def.blueprint.core.size());
        com.shiver.mmceu.core.block.ModContent.registerDedicatedController(
                def.meta.id, def.meta.displayName, def.meta.color);
        PreviewStructureBuilder.BuildResult preview = PreviewStructureBuilder.build(
                new PreviewStructureBuilder.BuildRequest(def, 0, false, 0, 1, EnumFacing.WEST),
                new java.util.concurrent.atomic.AtomicInteger(1));
        List<PreviewUpgrade> upgrades = preview.getUpgrades();
        assertEquals(3, upgrades.size());
        assertEquals(new BlockPos(0, 0, -1), upgrades.get(0).position);
        assertSame(
                Item.getItemFromBlock(Blocks.GLASS), upgrades.get(0).descStack().getItem());
        assertEquals("lens", upgrades.get(0).description().get(0));
        Set<BlockPos> pair = new HashSet<>(Arrays.asList(new BlockPos(0, 0, -2), new BlockPos(0, 0, -3)));
        assertEquals(pair, upgrades.get(1).positions);
        assertEquals(pair, upgrades.get(2).positions);
        assertNull(preview.getGrid().getBlockInformationAtWorldPos(new BlockPos(0, 0, -2)));
        CompiledRecipeBook book = holder.current().books.get(MACHINE);
        tile = new TileController(def, EnumFacing.NORTH, book.resources(), bridge.driver(book));
        net.minecraft.block.Block[] blocks = {Blocks.AIR, Blocks.STONE, Blocks.AIR, Blocks.AIR};
        com.shiver.mmceu.api.structure.StructureAccess world = new com.shiver.mmceu.api.structure.StructureAccess() {
            public boolean isChunkLoaded(int x, int z) {
                return true;
            }

            public net.minecraft.block.state.IBlockState getBlockState(int x, int y, int z) {
                return blocks[x].getDefaultState();
            }

            public NBTTagCompound getTileNbt(int x, int y, int z) {
                return null;
            }

            public Object getTileEntity(int x, int y, int z) {
                return x == 1 ? fixture.hatches[0] : null;
            }
        };
        tile.attach(fixture.scheduler, fixture.index, world, holder);
        fixture.validator.tick(world);
        MachineController controller = MachineController.of(tile);
        assertTrue(tile.canRun());
        assertFalse(controller.hasModifierReplacement("lens"));
        assertArrayEquals(new String[0], controller.getFoundModifierReplacements());
        blocks[2] = Blocks.DIRT;
        fixture.validator.onBlockChanged(world, 2, 0, 0);
        assertFalse(controller.hasModifierReplacement("pair"));
        assertEquals(0, updates[0]);
        blocks[3] = Blocks.DIRT;
        fixture.validator.onBlockChanged(world, 3, 0, 0);
        fixture.validator.onBlockChanged(world, 3, 0, 0);
        assertEquals(1, updates[0]);
        assertTrue(controller.hasModifierReplacement("pair"));
        assertEquals(0.5, tile.modifiers().resolved().duration, 0);
        blocks[1] = Blocks.GLASS;
        fixture.validator.onBlockChanged(world, 1, 0, 0);
        fixture.validator.onBlockChanged(world, 1, 0, 0);
        assertEquals(2, updates[0]);
        assertTrue(controller.hasModifierReplacement("lens"));
        assertArrayEquals(new String[] {"lens", "pair"}, controller.getFoundModifierReplacements());
        assertEquals(0.25, tile.modifiers().resolved().duration, 0);
        assertEquals(
                0.25,
                tile.modifiers().resolved().input(book.resources().ordinalOf(NamespaceAliases.parse("energy"))),
                0);
        assertEquals(1, tile.sharedHatchIds().length);
        blocks[1] = Blocks.STONE;
        blocks[2] = Blocks.AIR;
        fixture.validator.onBlockChanged(world, 1, 0, 0);
        fixture.validator.onBlockChanged(world, 2, 0, 0);
        assertEquals(4, updates[0]);
        assertFalse(controller.hasModifierReplacement("pair"));
        assertFalse(controller.hasModifierReplacement("lens"));
        assertArrayEquals(new String[0], controller.getFoundModifierReplacements());
        assertEquals(1, tile.modifiers().resolved().duration, 0);
        assertTrue(tile.canRun());
    }

    @Test
    public void jsonMachineConsumesDeferredEditsAndRunsOnlyInSelectedMode() throws Exception {
        setup();
        Files.write(
                json,
                ("{'registryname':'json_machine','color':'#abcdef','hide-structure':true,"
                                + "'core-threads':['existing'],'controller-bounding-box':[0,0,0,2,1,1],"
                                + "'parts':[{'x':1,'elements':'minecraft:stone','selector-tag':'in'}]}")
                        .replace('\'', '"')
                        .getBytes(StandardCharsets.UTF_8));
        reload.beforeScripts();
        String id = "json_machine";
        ResourceLocation key = NamespaceAliases.parse(id);
        RecipeBuilder.newBuilder("smelt", id, 3, 100)
                .addItemInput(item(Items.IRON_INGOT))
                .addItemOutput(item(Items.DIAMOND))
                .addModeSelect("heat", 3)
                .build();
        MachineModifier.addControllerMode(
                "modularmachinery:" + id,
                ControllerMode.create("heat", 7)
                        .addMode(3, "Hot")
                        .addMode(7, "Cold")
                        .setControllerButtonVisible(true)
                        .setControllerButtonTooltip("switch.heat", "Heat %s"));
        MachineModifier.addSmartInterfaceType(
                id,
                SmartInterfaceType.create("sensor", 1)
                        .setPriority(7)
                        .setNotEqualMessage("Too low")
                        .setHeaderInfo("sensor.title")
                        .setValueInfo("Heat %.1f")
                        .setFooterInfo("sensor.note"));
        MachineModifier.addSmartInterfaceType(
                id, SmartInterfaceType.create("pressure", 3).setPriority(-1));
        MachineModifier.addSmartInterfaceType(
                id, SmartInterfaceType.create("heat", 4).setPriority(7));
        MachineModifier.addSmartInterfaceType(
                id, SmartInterfaceType.create("speed", 8).setPriority(9));
        MachineModifier.addJEICategory(id, "normal");
        MachineModifier.addJEICategory(id, "hot", "Hot", item(Items.DIAMOND), 5);
        MachineModifier.setMaxParallelism("mmceu:" + id, 8);
        MachineModifier.setInternalParallelism(id, 2);
        MachineModifier.setMaxThreads(id, 3);
        MachineModifier.addCoreThread(id, FactoryRecipeThread.createCoreThread("aux"));
        MachineModifier.setMachineGeoModel(id, "modularmachinery:furnace");
        MachineModifier.setMachinePrefix(id, "test.");
        MachineModifier.setMaxThreads("absent", 2);
        assertEquals(2, bridge.snapshot().machinePatches.size());
        LoadReport report = reload.afterScripts(true);
        assertTrue(report.diagnostics.toString(), report.valid());
        assertEquals(1, report.warnings);
        MachineDefinition machine = holder.current().machines.get(key);
        assertEquals(Arrays.asList("heat=7", "heat=3"), machine.meta.modes);
        assertEquals("Hot", machine.meta.modeLabels.get("heat=3"));
        assertTrue(machine.meta.modeButton("heat").visible);
        assertEquals("switch.heat", machine.meta.modeButton("heat").tooltip);
        assertEquals("Heat %s", machine.meta.modeButton("heat").currentModeTooltip);
        var sensor = machine.behavior.smartInfo.get("sensor");
        assertEquals("sensor.title", sensor.headerInfo);
        assertEquals("Heat %.1f", sensor.valueInfo);
        assertEquals("sensor.note", sensor.footerInfo);
        assertEquals(1F, sensor.defaultValue, 0F);
        assertEquals("normal", machine.meta.jeiCategories.get(0).key);
        assertEquals("hot", machine.meta.jeiCategories.get(1).key);
        assertSame(Items.DIAMOND, machine.meta.jeiCategories.get(1).icon.getItem());
        assertEquals("test.json_machine", machine.meta.translationKey);
        assertEquals(Arrays.asList("existing", "aux"), machine.meta.coreThreads);
        assertEquals(3, machine.meta.maxExecutionSlots);
        assertEquals(8, machine.behavior.maxParallelism);
        assertEquals(2, machine.behavior.internalParallelism);
        assertEquals(7, sensor.priority);
        assertEquals(Arrays.asList("speed", "sensor", "heat", "pressure"), machine.behavior.smartInterfacePresets);
        assertEquals("Too low", machine.behavior.smartFailures.get("sensor"));
        assertEquals(NamespaceAliases.parse("furnace"), machine.visual.modelId);
        assertTrue(machine.visual.hideStructure);
        assertEquals(2, machine.visual.controllerBounds.maxX, 0);
        assertEquals(0xabcdef, machine.visual.displayColor);

        CompiledRecipeBook book = holder.current().books.get(key);
        assertEquals(2, book.get(RECIPE).requiredModeMask);
        assertEquals(Collections.singletonMap("heat", 3), book.get(RECIPE).modeSelections);
        tile = new TileController(machine, EnumFacing.NORTH, book.resources(), bridge.driver(book));
        fixture.hatches[0].storage.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        tile.attach(fixture.scheduler, fixture.index, fixture, holder);
        fixture.form();
        assertEquals("FORMED", tile.structure().structureState().name());
        tick(12);
        assertEquals(1, count(Items.IRON_INGOT));
        assertEquals(0, count(Items.DIAMOND));
        tile.setWorld(new CraftTweakerRuntimeFacadeTest.ModeWorld(false));
        assertTrue(MachineController.of(tile).setControllerMode("heat", 3));
        tile.setWorld(null);
        tick(16);
        assertEquals(0, count(Items.IRON_INGOT));
        assertEquals(1, count(Items.DIAMOND));
    }

    @Test
    public void finalModeTableRejectsUnknownSelectionsAndPreservesFrozenPatches() throws Exception {
        setup();
        reload.beforeScripts();
        MachineModifier.addControllerMode(
                "json_machine", ControllerMode.create("a", 1).addMode(1, "One"));
        MachineModifier.addControllerMode(
                "json_machine", ControllerMode.create("b", 2).addMode(2, "Two"));
        MachineModifier.setMaxParallelism("json_machine", 42);
        RecipeBuilder.newBuilder("smelt", "json_machine", 3, 1)
                .addModeSelect("a", 1)
                .addModeSelect("b", 2)
                .addItemOutput(item(Items.EMERALD))
                .build();
        RecipeBuilder.newBuilder("bad", "json_machine", 3, 1)
                .addModeSelect("a", 2)
                .addItemOutput(item(Items.EMERALD))
                .build();
        DefinitionIRBundle scripts = bridge.snapshot();
        MachineModifier.setMaxParallelism("json_machine", 4);
        DefinitionIRBundle data = new ParallelJsonDefinitionLoader(fixture.types, 1)
                .load(temporary.getRoot().toPath());
        RegistrySnapshot snapshot = new RegistrySnapshotCompiler(fixture.types, new AdapterRegistry(), 1)
                .compile(new DefinitionIRBundle.Builder().add(scripts).add(data).build());
        ResourceLocation id = NamespaceAliases.parse("json_machine");
        assertEquals(42, snapshot.machines.get(id).behavior.maxParallelism);
        assertEquals(1, snapshot.report.errors);
        assertTrue(snapshot.report.diagnostics.toString().contains("a=2"));
        assertNull(snapshot.books.get(id).get(NamespaceAliases.parse("bad")));
        assertEquals(~0, snapshot.books.get(id).get(RECIPE).requiredModeMask);
    }

    @Test
    public void batchDecoratorsCoverTheWholeCartesianProductAndResetOnTheNextAdd() {
        NBTTagCompound match = new NBTTagCompound(), preview = new NBTTagCompound();
        match.setInteger("tier", 3);
        preview.setInteger("tier", 9);
        BlockArrayBuilder builder = BlockArrayBuilder.newBuilder()
                .addBlock(new int[] {0, 1, 2}, new int[] {0, 1}, new int[] {0}, "minecraft:stone[variant=granite]")
                .setTag("port")
                .setNBT(ScriptData.read(match))
                .setPreviewNBT(ScriptData.read(preview))
                .setBlockChecker((world, pos, state, data) -> true)
                .slot(FunctionalSlotKind.MODIFIER)
                .addBlock(0, 0, 0, "minecraft:air")
                .setTag("skipped")
                .addBlock(3, 0, 0, "minecraft:stone@*")
                .setTag("next")
                .addBlock(4, 0, 0, "minecraft:stone@-1")
                .addBlock(5, 0, 0, "minecraft:stone[*]");
        CompiledStructure c = CompiledStructure.compile(builder.getBlockArray().blueprint(), EnumFacing.NORTH);
        assertEquals(8, c.totalBlockCount);
        assertNull(c.matcherAt(0, 0, 0));
        for (int x = 0; x <= 2; x++) {
            for (int y = 0; y <= 1; y++) {
                if ((x | y) == 0) {
                    continue;
                }
                assertEquals("port", c.functionalSlots.at(x, y, 0).selectorTag);
                assertEquals(FunctionalSlotKind.MODIFIER, c.functionalSlots.at(x, y, 0).kind);
                assertEquals(match, c.matcherAt(x, y, 0).placementNbt());
                assertEquals(preview, c.matcherAt(x, y, 0).previewNbt());
                assertTrue(c.matcherAt(x, y, 0).hasPredicate());
                assertEquals(
                        Blocks.STONE.getStateFromMeta(1), c.matcherAt(x, y, 0).representativeState());
                assertNotNull(c.matcherAt(x, y, 0).match(Blocks.STONE.getDefaultState(), match));
            }
        }
        assertEquals("next", c.functionalSlots.at(3, 0, 0).selectorTag);
        for (int x = 3; x <= 5; x++) {
            assertFalse(c.matcherAt(x, 0, 0).requiresTileNbt());
            assertNull(c.matcherAt(x, 0, 0).match(Blocks.STONE.getStateFromMeta(1), null));
            assertNull(c.matcherAt(x, 0, 0).match(Blocks.STONE.getDefaultState(), null));
        }
    }

    @Test
    public void scriptsAndCustomSourceRunOnOneController() throws Exception {
        setup();
        publish(1);
        CompiledRecipeBook book = holder.current().books.get(MACHINE);
        boolean iron = false;
        for (int i = 0; i < book.size(); i++) {
            CompiledRecipe recipe = book.at(i);
            if (recipe.id.equals(RECIPE)) {
                continue;
            }
            ItemRequirementStack output =
                    (ItemRequirementStack) recipe.output(0).get(0).stack;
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
        assertTrue(fixture.dynamic[1]
                .storage
                .getItems()
                .insertItem(0, new ItemStack(Blocks.IRON_ORE), false)
                .isEmpty());
        assertEquals(1, count(Item.getItemFromBlock(Blocks.IRON_ORE)));
        tick(135);
        assertEquals(2, count(Items.IRON_INGOT));
        assertEquals(2540, fixture.hatches[0].storage.getEnergy().getEnergyLong());
        assertEquals(1, furnaceFinishes);
        System.out.println("CT and test:ore_processing completed, energy=2540, iron=2");
    }

    private void catalyticScript() {
        MachineBuilder.registerMachine(LEGACY, "Catalyst");
        MachineBuilder.getBuilder(LEGACY)
                .getBlockArrayBuilder()
                .addBlock(1, 0, 0, "minecraft:stone")
                .setTag("primary")
                .addBlock(4, 0, 0, "minecraft:stone")
                .setTag("secondary")
                .addBlock(5, 0, 0, "minecraft:stone")
                .setTag("output");
        MachineModifier.addControllerMode(
                LEGACY, ControllerMode.create("mode", 7).addMode(7, "Forge"));
        RecipeBuilder.newBuilder("catalytic", LEGACY, 10)
                .addItemInput(item(Items.IRON_INGOT))
                .addCatalystInput(
                        item(Items.GOLD_INGOT),
                        new String[0],
                        new RecipeModifier[] {new RecipeModifier("item", "output", 2, 1, false)},
                        false)
                .addRandomItemOutput(IngredientArrayBuilder.newBuilder()
                        .addChancedIngredient(item(Items.EMERALD), 0)
                        .addIngredient(item(Items.DIAMOND)))
                .build();
    }

    @Test
    public void optionalCatalystAndRolledOutputSurviveReload() throws Exception {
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

    @Test
    public void gasRequirementsUseTheRegisteredType() throws Exception {
        setup();
        com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin plugin =
                new com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin();
        plugin.registerResources(fixture.types);
        mekanism.api.gas.Gas gas =
                mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu5b2", 0x223344));
        reload.beforeScripts();
        scripts(1);
        RecipeBuilder.newBuilder("gas_cost", LEGACY, 2)
                .addGasInput(gas.getName(), 30)
                .addGasOutput(gas.getName(), 20)
                .build();
        LoadReport report = reload.afterScripts(true);
        assertTrue(report.diagnostics.toString(), report.valid());
        CompiledRecipe gasRecipe = holder.current().books.get(MACHINE).get(new ResourceLocation("mmceu:gas_cost"));
        assertSame(fixture.types.getById(new ResourceLocation("mmceu:gas")), gasRecipe.input(0).type);
    }

    @Test
    public void allMagicExpansionsCompileWithoutOptionalMods() throws Exception {
        setup();
        reload.beforeScripts();
        scripts(1);
        RecipePrimer p = RecipeBuilder.newBuilder("magic", LEGACY, 12);
        MagicPrimer.addAuraInput(p, 500);
        MagicPrimer.addAuraOutput(p, 200);
        MagicPrimer.addAuraInput(p, 300, true);
        MagicPrimer.addAuraOutput(p, 400, true);
        MagicPrimer.addStarlightInput(p, 1500);
        MagicPrimer.addStarlightInput(p, 2000, "armara");
        MagicPrimer.addLifeEssenceInput(p, 9, true);
        MagicPrimer.addLifeEssenceOutput(p, 10, false);
        MagicPrimer.addWillInput(p, "raw", 13);
        MagicPrimer.addWillOutput(p, "raw", 14);
        MagicPrimer.addWillInput(p, 1, 15, 0, 40, "vengeful");
        MagicPrimer.addWillOutput(p, 1, 16, 0, 40, "vengeful");
        MagicPrimer.addMeteorOutput(p, "minecraft:diamond");
        MagicPrimer.addManaInput(p, 17, true);
        MagicPrimer.addManaOutput(p, 18, false);
        MagicPrimer.addImpetusInput(p, 19);
        MagicPrimer.addImpetusOutput(p, 20);
        p.build();
        List<RecipeRequirement<?, ?, ?>> lines = bridge.snapshot().recipes.get(1).requirements;
        assertEquals(17, lines.size());
        for (RecipeRequirement<?, ?, ?> line : lines) {
            assertSame(fixture.types.getById(line.type.id()), line.type);
        }
        assertTrue(lines.get(0).perTick);
        assertTrue(lines.get(4).perTick);
        assertTrue(lines.get(6).perTick);
        assertTrue(lines.get(13).perTick);
        LoadReport report = reload.afterScripts(true);
        assertTrue(report.diagnostics.toString(), report.valid());
        CompiledRecipe magic = holder.current().books.get(MACHINE).get(new ResourceLocation("mmceu:magic"));
        int inputs = 0, outputs = 0;
        for (int i = 0; i < magic.inputCount(); i++) {
            inputs += magic.input(i).size();
        }
        for (int i = 0; i < magic.outputCount(); i++) {
            outputs += magic.output(i).size();
        }
        assertEquals(9, inputs);
        assertEquals(8, outputs);
    }

    @Test
    public void plainReloadReusesFrozenCallbacksWithoutZenUtils() throws Exception {
        setup();
        scripts(1);
        RecipePrimer abandoned = RecipeBuilder.newBuilder("smelt", LEGACY, 20);
        abandoned.addFactoryStartHandler(e -> fail("Unbuilt primer leaked an event"));
        assertTrue(reload.reload(null).valid());
        attach();
        tick(5);
        assertTrue(reload.reload(null).valid());
        fixture.form();
        tick(35);
        assertEquals(1, starts[1]);
        assertEquals(1, finishes[1]);
    }

    @Test
    public void scriptErrorsPreserveLiveStateAndABadFileDoesNotBlockIndependentMachines() throws Exception {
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
        Files.write(json, new byte[] {'{'});
        reload.beforeScripts();
        scripts(4);
        LoadReport partial = reload.afterScripts(true);
        assertTrue(partial.diagnostics.toString(), partial.valid());
        assertTrue(partial.warnings > 0);
        assertTrue(partial.diagnostics.toString().contains("json.json"));
        assertNotSame(previous, holder.current());
        assertFalse(holder.current().machines.containsKey(new ResourceLocation("mmceu", "json_machine")));
        tick(40);
        assertEquals(1, Arrays.stream(finishes).sum());
        assertEquals(1, Arrays.stream(starts).sum());
    }

    @Test
    public void tenReloadsMigratePaidWorkAndReleaseAllNineSnapshots() throws Exception {
        setup();
        List<WeakReference<RegistrySnapshot>> previous = new ArrayList<>();
        for (int version = 1; version <= 10; version++) {
            if (version > 1) {
                previous.add(new WeakReference<>(holder.current()));
            }
            publish(version);
            if (version == 1) {
                attach();
            }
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
