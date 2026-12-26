package com.shiver.mmceu;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeCallbacks;
import com.shiver.mmceu.api.recipe.RecipeCommandContainer;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.client.jei.FlowJeiPlugin;
import com.shiver.mmceu.client.jei.FlowRecipeCategory;
import com.shiver.mmceu.client.jei.FlowRecipeModel;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipePrimer;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.ControllerCommandSender;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.ParallelJsonDefinitionLoader;
import com.shiver.mmceu.recipe.loader.RecipeDefinitionIR;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;

public class PhaseCFeaturesTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private static TileController attachWithHatches(
            ControllerFixture f,
            MachineDefinition def,
            CompiledRecipeBook book,
            com.shiver.mmceu.hatch.TileHatch inBus,
            com.shiver.mmceu.hatch.TileHatch outBus) {
        CompiledRecipeDriver driver = new CompiledRecipeDriver(book);
        TileController ctrl = new TileController(def, EnumFacing.NORTH, f.types, driver);
        StructureAccess world = new StructureAccess() {
            public boolean isChunkLoaded(int x, int z) {
                return true;
            }

            public IBlockState getBlockState(int x, int y, int z) {
                return Blocks.STONE.getDefaultState();
            }

            public NBTTagCompound getTileNbt(int x, int y, int z) {
                return null;
            }

            public Object getTileEntity(int x, int y, int z) {
                if (x == 1 && y == 0 && z == 0) {
                    return inBus;
                }
                if (x == -1 && y == 0 && z == 0) {
                    return outBus;
                }
                return null;
            }
        };
        ctrl.attach(f.scheduler, f.index, world);
        while (f.index.pendingCount() > 0) {
            f.validator.tick(world);
        }
        return ctrl;
    }

    @Test
    public void triggeredRequirementsFireAtExactAndRepeatableTicks() throws Exception {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        var inBus = new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_input_normal"));
        com.shiver.mmceu.hatch.TileHatchTickable outBus =
                new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_output_normal"));
        FlatItemStorage inStore = inBus.findStorageHandler(FlatItemStorage.class);
        FlatItemStorage outStore = outBus.findStorageHandler(FlatItemStorage.class);

        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            StructureBlueprint bp = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .slot(-1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            MachineDefinition def =
                    new MachineDefinition(f.definition.meta, bp, f.definition.behavior, f.definition.visual);

            CompiledRecipe recipe = new CompiledRecipe.Builder(
                            def.meta.id, new ResourceLocation("mmceu", "trigger_test"))
                    .duration(6)
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM,
                            HatchRole.OUTPUT,
                            new ItemRequirementStack(Items.GOLD_INGOT, 0, 1),
                            false,
                            1f,
                            "",
                            false,
                            false,
                            false,
                            2,
                            true,
                            false))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM,
                            HatchRole.OUTPUT,
                            new ItemRequirementStack(Items.DIAMOND, 0, 1),
                            false,
                            1f,
                            "",
                            false,
                            false,
                            false,
                            3,
                            false,
                            false))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.EMERALD, 0, 1)))
                    .build(f.types::ordinalOf);
            assertTrue(recipe.hasTriggerRequirement);

            CompiledRecipeBook book = new CompiledRecipeBook(f.types, def.meta.id, Collections.singletonList(recipe));
            TileController ctrl = attachWithHatches(f, def, book, inBus, outBus);

            inStore.insertItem(0, new ItemStack(Items.IRON_INGOT, 1), false);
            ctrl.requestSearch();

            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            assertEquals(
                    ExecutionSlotPool.SlotState.ACTIVE_TICK, ctrl.slots().get(0).state());

            for (long t = 3; t <= 6; t++) {
                f.scheduler.tick(t);
            }
            assertEquals(1, countItem(outStore, Items.GOLD_INGOT));
            assertEquals(1, countItem(outStore, Items.DIAMOND));
            ctrl.slots().get(0).progress(1, 6);
            for (long t = 7; t <= 11; t++) {
                f.scheduler.tick(t);
            }
            assertEquals(ExecutionSlotPool.SlotState.IDLE, ctrl.slots().get(0).state());
            assertEquals(2, countItem(outStore, Items.GOLD_INGOT));
            assertEquals(1, countItem(outStore, Items.DIAMOND));
            assertEquals(1, countItem(outStore, Items.EMERALD));
            ctrl.detach();
        }
    }

    @Test
    public void threadNameConstraintRoutesRecipeOnlyToMatchingCoreThread() throws Exception {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        var inBus = new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_input_normal"));
        com.shiver.mmceu.hatch.TileHatchTickable outBus =
                new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_output_normal"));
        FlatItemStorage inStore = inBus.findStorageHandler(FlatItemStorage.class);

        try (ControllerFixture f = new ControllerFixture(1, 2, 6)) {
            StructureBlueprint bp = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .slot(-1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            MachineMeta meta = new MachineMeta(
                    f.definition.meta.id,
                    f.definition.meta.translationKey,
                    f.definition.meta.displayName,
                    f.definition.meta.color,
                    f.definition.meta.modes,
                    2,
                    false,
                    Collections.emptyList(),
                    Arrays.asList("smelting_core", "alloy_core"));
            MachineDefinition def = new MachineDefinition(meta, bp, f.definition.behavior, f.definition.visual);

            CompiledRecipe smeltingOnly = new CompiledRecipe.Builder(
                            def.meta.id, new ResourceLocation("mmceu", "smelting_only"))
                    .duration(10)
                    .threadName("smelting_core")
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.DIAMOND, 0, 1)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.EMERALD, 0, 1)))
                    .build(f.types::ordinalOf);
            CompiledRecipe alloyOnly = new CompiledRecipe.Builder(
                            def.meta.id, new ResourceLocation("mmceu", "alloy_only"))
                    .duration(10)
                    .threadName("alloy_core")
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                    .build(f.types::ordinalOf);

            CompiledRecipeBook book =
                    new CompiledRecipeBook(f.types, def.meta.id, Arrays.asList(smeltingOnly, alloyOnly));
            TileController ctrl = attachWithHatches(f, def, book, inBus, outBus);

            assertEquals("smelting_core", ctrl.slots().get(0).threadName());
            assertEquals("alloy_core", ctrl.slots().get(1).threadName());

            inStore.insertItem(0, new ItemStack(Items.IRON_INGOT, 2), false);
            ctrl.requestSearch();

            for (long t = 1; t <= 4; t++) {
                f.scheduler.tick(t);
                f.scheduler.awaitIdle();
            }
            assertFalse(
                    "smelting_core must NOT accept alloy_core recipe",
                    ctrl.slots().get(0).active());
            assertTrue(
                    "alloy_core MUST accept alloy_core recipe",
                    ctrl.slots().get(1).active());
            assertEquals(alloyOnly.id, ctrl.slots().get(1).recipeId());
            ctrl.detach();
        }
    }

    @Test
    public void ignoreOutputCheckAllowsFullOutputSlotWhileNormalOutputBlocks() throws Exception {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        var inBus = new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_input_tiny"));
        com.shiver.mmceu.hatch.TileHatchTickable outBus =
                new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_output_tiny"));
        FlatItemStorage inStore = inBus.findStorageHandler(FlatItemStorage.class);
        FlatItemStorage outStore = outBus.findStorageHandler(FlatItemStorage.class);

        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            StructureBlueprint bp = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .slot(-1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            MachineDefinition def =
                    new MachineDefinition(f.definition.meta, bp, f.definition.behavior, f.definition.visual);

            outStore.insertItem(0, new ItemStack(Blocks.COBBLESTONE, 64), false);

            CompiledRecipe strictRecipe = new CompiledRecipe.Builder(
                            def.meta.id, new ResourceLocation("mmceu", "strict_out"))
                    .duration(2)
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                    .build(f.types::ordinalOf);
            CompiledRecipe ignoredRecipe = new CompiledRecipe.Builder(
                            def.meta.id, new ResourceLocation("mmceu", "ignored_out"))
                    .duration(2)
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.COAL, 0, 1)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM,
                            HatchRole.OUTPUT,
                            new ItemRequirementStack(Items.GOLD_INGOT, 0, 1),
                            false,
                            1f,
                            "",
                            true,
                            false,
                            false,
                            0,
                            false,
                            true))
                    .build(f.types::ordinalOf);

            CompiledRecipeBook book =
                    new CompiledRecipeBook(f.types, def.meta.id, Arrays.asList(strictRecipe, ignoredRecipe));
            TileController ctrl = attachWithHatches(f, def, book, inBus, outBus);

            inStore.insertItem(0, new ItemStack(Items.IRON_INGOT, 1), false);
            ctrl.requestSearch();
            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            assertFalse(
                    "Strict output recipe must not start when output bus is full",
                    ctrl.slots().get(0).active());

            inStore.extractItem(0, 64, false);
            inStore.insertItem(0, new ItemStack(Items.COAL, 1), false);
            ctrl.requestSearch();
            for (long t = 3; t <= 8; t++) {
                f.scheduler.tick(t);
                f.scheduler.awaitIdle();
            }
            assertEquals("Coal should have been consumed by ignored-output recipe", 0, countItem(inStore, Items.COAL));
            assertEquals(ExecutionSlotPool.SlotState.IDLE, ctrl.slots().get(0).state());
            ctrl.detach();
        }
    }

    @Test
    public void jeiVisibilityTooltipsAndInlineCommandsWorkFromBothPrimerAndJson() throws Exception {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);

        RecipePrimer primer = RecipeBuilder.newBuilder("hidden_primer", "mmceu:demo_machine", 10)
                .item(new ItemRequirementStack(Items.IRON_INGOT, 0, 1), HatchRole.INPUT)
                .item(new ItemRequirementStack(Items.GOLD_INGOT, 0, 1), HatchRole.OUTPUT)
                .setIgnoreOutputCheck(true)
                .setLoadJEI(false)
                .setThreadName("core_a")
                .addRecipeTooltip("tip.line.1", "tip.line.2")
                .addStartCommand("say start {machine}")
                .addProcessingCommand("say tick {x}", 5, true)
                .addFinishCommand("say finish {owner}");
        CompiledRecipe fromPrimer = primer.definition().compile(types);

        assertFalse(fromPrimer.visibleInJei);
        assertFalse(FlowJeiPlugin.shouldDisplayInJei(fromPrimer));
        Set<String> cats = new HashSet<>(
                Arrays.asList(FlowRecipeCategory.uidFor(fromPrimer.machineId, ""), FlowRecipeCategory.FALLBACK_UID));
        assertNull(
                "Hidden recipe must return null category UID, never fallback",
                FlowJeiPlugin.resolveCategoryUid(fromPrimer, cats));
        assertEquals("core_a", fromPrimer.threadName);
        assertEquals(Arrays.asList("tip.line.1", "tip.line.2"), fromPrimer.tooltips);
        assertTrue(fromPrimer.output(0).get(0).ignoreOutputCheck);
        FlowRecipeModel model = new FlowRecipeModel(fromPrimer);
        assertEquals(Arrays.asList("[tip.line.1]", "[tip.line.2]"), model.formatCustomTooltips(s -> "[" + s + "]"));

        Path tmp = Files.createTempDirectory("mmceu-c-json");
        Path machines = Files.createDirectories(tmp.resolve("machinery"));
        Files.write(
                machines.resolve("cmd_machine.json"),
                """
                {
                  "registryname": "cmd_machine",
                  "localizedname": "Cmd Machine",
                  "core-threads": ["alpha"],
                  "parts": [{"x": 1, "y": 0, "z": 0, "elements": "minecraft:stone"}]
                }
                """
                        .getBytes(StandardCharsets.UTF_8));

        DefinitionIRBundle bundle = new ParallelJsonDefinitionLoader(types, 2).loadMachinery(machines);
        assertTrue("JSON parse errors: " + bundle.report.diagnostics, bundle.report.valid());
        assertEquals(Collections.singletonList("alpha"), bundle.machines.get(0).meta.coreThreads);

        RecipeCommandContainer cmdContainer = new RecipeCommandContainer(
                Collections.singletonList("/say started {machine}"),
                Collections.singletonList(
                        new RecipeCommandContainer.ProcessingCommand("say step {x},{y},{z}", 2, true)),
                Collections.singletonList("say done {owner}"));
        RecipeDefinitionIR cmdRecipeIr = new RecipeDefinitionIR(
                "crafttweaker",
                "cmd_recipe",
                "cmd_machine",
                4,
                0,
                1,
                ~0,
                Arrays.asList(
                        new RecipeRequirement<>(
                                BuiltinResources.ITEM,
                                HatchRole.INPUT,
                                new ItemRequirementStack(Items.IRON_INGOT, 0, 1),
                                false,
                                1f,
                                "",
                                true,
                                false),
                        new RecipeRequirement<>(
                                BuiltinResources.ITEM,
                                HatchRole.OUTPUT,
                                new ItemRequirementStack(Items.GOLD_INGOT, 0, 1),
                                false,
                                1f,
                                "",
                                true,
                                false,
                                false,
                                0,
                                false,
                                true)),
                Collections.emptyList(),
                Collections.emptyList(),
                false,
                false,
                "",
                RecipeCallbacks.EMPTY,
                false,
                "alpha",
                Collections.singletonList("Custom Line"),
                cmdContainer);
        CompiledRecipe compiled = cmdRecipeIr.compile(types);
        assertFalse(compiled.visibleInJei);
        assertEquals("alpha", compiled.threadName);
        assertEquals(Collections.singletonList("Custom Line"), compiled.tooltips);
        assertEquals(1, compiled.commands.startCommands.size());
        assertEquals(1, compiled.commands.processingCommands.size());
        assertEquals(1, compiled.commands.finishCommands.size());

        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        var inBus = new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_input_normal"));
        com.shiver.mmceu.hatch.TileHatchTickable outBus =
                new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_output_normal"));
        inBus.findStorageHandler(FlatItemStorage.class).insertItem(0, new ItemStack(Items.IRON_INGOT, 1), false);

        List<String> executed = new ArrayList<>();
        ControllerCommandSender.setExecutorForTests((sender, cmd) -> executed.add(cmd));
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            StructureBlueprint bp = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .slot(-1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            MachineMeta meta = new MachineMeta(
                    compiled.machineId,
                    "machine.mmceu.cmd_machine",
                    "Cmd Machine",
                    0xFFFFFF,
                    Collections.emptyList(),
                    2,
                    false,
                    Collections.emptyList(),
                    Collections.singletonList("alpha"));
            MachineDefinition def = new MachineDefinition(meta, bp, f.definition.behavior, f.definition.visual);
            CompiledRecipeBook book =
                    new CompiledRecipeBook(f.types, compiled.machineId, Collections.singletonList(compiled));
            TileController ctrl = attachWithHatches(f, def, book, inBus, outBus);
            ctrl.setOwner(java.util.UUID.randomUUID(), "Steve");
            ctrl.requestSearch();

            for (long t = 1; t <= 8; t++) {
                f.scheduler.tick(t);
                f.scheduler.awaitIdle();
            }
            assertEquals(
                    Arrays.asList(
                            "say started mmceu:cmd_machine", "say step 0,0,0", "say step 0,0,0", "say done Steve"),
                    executed);
            ctrl.detach();
        } finally {
            ControllerCommandSender.setExecutorForTests(null);
        }
    }

    private static int countItem(FlatItemStorage store, net.minecraft.item.Item item) {
        int total = 0;
        for (int i = 0; i < store.getSlots(); i++) {
            ItemStack s = store.getStackInSlot(i);
            if (!s.isEmpty() && s.getItem() == item) {
                total += s.getCount();
            }
        }
        return total;
    }

    @Test
    public void dynamicBookThreadNameSweepDoesNotStarveOrPingPongSpin() throws Exception {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        var inBus = new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_input_normal"));
        com.shiver.mmceu.hatch.TileHatchTickable outBus =
                new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_output_normal"));
        FlatItemStorage inStore = inBus.findStorageHandler(FlatItemStorage.class);

        try (ControllerFixture f = new ControllerFixture(1, 2, 6)) {
            StructureBlueprint bp = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .slot(-1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            MachineMeta meta = new MachineMeta(
                    f.definition.meta.id,
                    f.definition.meta.translationKey,
                    f.definition.meta.displayName,
                    f.definition.meta.color,
                    f.definition.meta.modes,
                    2,
                    false,
                    Collections.emptyList(),
                    Arrays.asList("smelter", "crusher"));
            MachineDefinition def = new MachineDefinition(meta, bp, f.definition.behavior, f.definition.visual);

            com.shiver.mmceu.api.recipe.RecipeCondition dimZero = new com.shiver.mmceu.api.recipe.RecipeCondition() {
                @Override
                public boolean test(com.shiver.mmceu.api.recipe.ConditionContext ctx) {
                    return ctx.dimension() == 0;
                }

                @Override
                public String failureKey() {
                    return "mmceu.condition.dimension";
                }
            };
            CompiledRecipe smelterRecipe = new CompiledRecipe.Builder(
                            def.meta.id, new ResourceLocation("mmceu", "dyn_smelt"))
                    .duration(8)
                    .threadName("smelter")
                    .when(dimZero)
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.DIAMOND, 0, 1)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.EMERALD, 0, 1)))
                    .build(f.types::ordinalOf);
            CompiledRecipe crusherRecipe = new CompiledRecipe.Builder(
                            def.meta.id, new ResourceLocation("mmceu", "dyn_crush"))
                    .duration(8)
                    .threadName("crusher")
                    .when(dimZero)
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                    .build(f.types::ordinalOf);

            CompiledRecipeBook book =
                    new CompiledRecipeBook(f.types, def.meta.id, Arrays.asList(smelterRecipe, crusherRecipe));
            TileController ctrl = attachWithHatches(f, def, book, inBus, outBus);

            ctrl.requestSearch();
            for (long t = 1; t <= 4; t++) {
                f.scheduler.tick(t);
                f.scheduler.awaitIdle();
            }
            long submittedAfterSweep = f.scheduler.stats().asyncSubmitted;
            for (long t = 5; t <= 8; t++) {
                f.scheduler.tick(t);
                f.scheduler.awaitIdle();
            }
            assertEquals(
                    "Controller should sleep after sweeping all distinct thread names with no match",
                    submittedAfterSweep,
                    f.scheduler.stats().asyncSubmitted);

            inStore.insertItem(0, new ItemStack(Items.IRON_INGOT, 1), false);
            ctrl.requestSearch();
            for (long t = 9; t <= 14; t++) {
                f.scheduler.tick(t);
                f.scheduler.awaitIdle();
            }
            assertFalse("smelter slot 0 must stay idle", ctrl.slots().get(0).active());
            assertTrue(
                    "crusher slot 1 must not be starved on dynamic book",
                    ctrl.slots().get(1).active());
            assertEquals(crusherRecipe.id, ctrl.slots().get(1).recipeId());
            ctrl.detach();
        }
    }

    @Test
    public void triggeredInputStallsReportsMissingInputSurvivesNbtAndResumes() throws Exception {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        var inBus = new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_input_normal"));
        com.shiver.mmceu.hatch.TileHatchTickable outBus =
                new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_output_normal"));
        FlatItemStorage inStore = inBus.findStorageHandler(FlatItemStorage.class);
        FlatItemStorage outStore = outBus.findStorageHandler(FlatItemStorage.class);

        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            StructureBlueprint bp = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .slot(-1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            MachineDefinition def =
                    new MachineDefinition(f.definition.meta, bp, f.definition.behavior, f.definition.visual);

            CompiledRecipe recipe = new CompiledRecipe.Builder(
                            def.meta.id, new ResourceLocation("mmceu", "trigger_stall"))
                    .duration(5)
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM,
                            HatchRole.INPUT,
                            new ItemRequirementStack(Items.DIAMOND, 0, 1),
                            false,
                            1f,
                            "",
                            false,
                            false,
                            false,
                            3,
                            false,
                            false))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                    .build(f.types::ordinalOf);
            CompiledRecipeBook book = new CompiledRecipeBook(f.types, def.meta.id, Collections.singletonList(recipe));
            TileController ctrl = attachWithHatches(f, def, book, inBus, outBus);

            inStore.insertItem(0, new ItemStack(Items.IRON_INGOT, 1), false);
            ctrl.requestSearch();
            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            f.scheduler.tick(3);
            f.scheduler.tick(4);
            f.scheduler.tick(5);
            assertEquals(2L, ctrl.slots().get(0).elapsedTicks());
            assertEquals(
                    com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason.MISSING_INPUT,
                    ctrl.metrics().reason());

            NBTTagCompound saved = ctrl.writeToNBT(new NBTTagCompound());
            ctrl.detach();

            TileController restored =
                    new TileController(def, EnumFacing.NORTH, f.types, new CompiledRecipeDriver(book));
            restored.readFromNBT(saved);
            StructureAccess world = new StructureAccess() {
                public boolean isChunkLoaded(int x, int z) {
                    return true;
                }

                public IBlockState getBlockState(int x, int y, int z) {
                    return Blocks.STONE.getDefaultState();
                }

                public NBTTagCompound getTileNbt(int x, int y, int z) {
                    return null;
                }

                public Object getTileEntity(int x, int y, int z) {
                    if (x == 1 && y == 0 && z == 0) {
                        return inBus;
                    }
                    if (x == -1 && y == 0 && z == 0) {
                        return outBus;
                    }
                    return null;
                }
            };
            restored.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) {
                f.validator.tick(world);
            }
            assertEquals(
                    ExecutionSlotPool.SlotState.ACTIVE_TICK,
                    restored.slots().get(0).state());
            assertEquals(2L, restored.slots().get(0).elapsedTicks());

            inStore.insertItem(0, new ItemStack(Items.DIAMOND, 1), false);
            for (long t = 6; t <= 10; t++) {
                f.scheduler.tick(t);
            }
            assertEquals(
                    ExecutionSlotPool.SlotState.IDLE, restored.slots().get(0).state());
            assertEquals(0, countItem(inStore, Items.DIAMOND));
            assertEquals(1, countItem(outStore, Items.GOLD_INGOT));
            restored.detach();
        }
    }

    @Test
    public void structuredItemTriggerEntersActiveTick() throws Exception {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        var inBus = new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_input_normal"));
        com.shiver.mmceu.hatch.TileHatchTickable outBus =
                new com.shiver.mmceu.hatch.TileHatchTickable(hatches.getById("mmceu:item_output_normal"));
        FlatItemStorage inStore = inBus.findStorageHandler(FlatItemStorage.class);
        FlatItemStorage outStore = outBus.findStorageHandler(FlatItemStorage.class);

        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            StructureBlueprint bp = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .slot(-1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            MachineDefinition def =
                    new MachineDefinition(f.definition.meta, bp, f.definition.behavior, f.definition.visual);

            RecipePrimer primer = RecipeBuilder.newBuilder("script_trigger", def.meta.id.toString(), 4)
                    .item(new ItemRequirementStack(Items.IRON_INGOT, 0, 1), HatchRole.INPUT)
                    .item(new ItemRequirementStack(Items.GOLD_INGOT, 0, 1), HatchRole.OUTPUT)
                    .setMinMaxAmount(1, 1)
                    .setTriggerTime(2);
            CompiledRecipe compiled = primer.definition().compile(f.types);
            assertTrue(compiled.hasTriggerRequirement);
            assertNull(compiled.preCheck);

            CompiledRecipeBook book = new CompiledRecipeBook(f.types, def.meta.id, Collections.singletonList(compiled));
            TileController ctrl = attachWithHatches(f, def, book, inBus, outBus);

            inStore.insertItem(0, new ItemStack(Items.IRON_INGOT, 1), false);
            ctrl.requestSearch();
            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            assertEquals(
                    "Compiled trigger must promote slot to ACTIVE_TICK",
                    ExecutionSlotPool.SlotState.ACTIVE_TICK,
                    ctrl.slots().get(0).state());
            for (long t = 3; t <= 7; t++) {
                f.scheduler.tick(t);
            }
            assertEquals(ExecutionSlotPool.SlotState.IDLE, ctrl.slots().get(0).state());
            assertEquals("Compiled triggered output must emit at tick 2", 1, countItem(outStore, Items.GOLD_INGOT));
            ctrl.detach();
        }
    }
}
