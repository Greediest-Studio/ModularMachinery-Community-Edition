package com.shiver.mmceu.compat.crafttweaker;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.compat.crafttweaker.builder.BlockArrayBuilder;
import com.shiver.mmceu.compat.crafttweaker.builder.MultiBlockModifierBuilder;
import com.shiver.mmceu.compat.crafttweaker.builder.MultiBlockModifierReplacement;
import com.shiver.mmceu.compat.crafttweaker.callback.Sync;
import com.shiver.mmceu.compat.crafttweaker.controller.*;
import com.shiver.mmceu.compat.crafttweaker.event.*;
import com.shiver.mmceu.compat.crafttweaker.upgrade.*;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifierBuilder;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import crafttweaker.api.data.DataString;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.junit.*;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

public class CraftTweakerRuntimeFacadeTest {
    private static final String LEGACY = "modularmachinery:test_machine";
    private static final ResourceLocation MACHINE = new ResourceLocation("mmceu:test_machine");
    private static final ResourceLocation RECIPE = new ResourceLocation("mmceu:iron");
    private final CraftTweakerIRBridge bridge = CraftTweakerIRBridge.GLOBAL;
    private ControllerFixture fixture;
    private TileController tile;
    private MachineController controller;

    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    @After
    public void close() {
        if (tile != null) {
            tile.detach();
        }
        if (fixture != null) {
            fixture.close();
        }
        bridge.clearForReload();
    }

    @Test
    public void allRegisteredFacadeNamesArePreserved() throws Exception {
        Set<String> moved = new TreeSet<>(), remaining = new TreeSet<>();
        try (Stream<Path> paths = Files.walk(Paths.get("build/classes/java/main"))) {
            for (Iterator<Path> it =
                            paths.filter(p -> p.toString().endsWith(".class")).iterator();
                    it.hasNext(); ) {
                ClassNode node = new ClassNode();
                new ClassReader(Files.readAllBytes(it.next()))
                        .accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES | ClassReader.SKIP_CODE);
                if (node.visibleAnnotations == null
                        || node.visibleAnnotations.stream()
                                .noneMatch(a -> "Lcrafttweaker/annotations/ZenRegister;".equals(a.desc))) {
                    continue;
                }
                Set<String> batch = node.name.startsWith("com/shiver/mmceu/compat/crafttweaker/") ? moved : remaining;
                assertTrue(node.name, batch.add(node.name.substring(node.name.lastIndexOf('/') + 1)));
            }
        }
        assertEquals(69, moved.size());
        assertTrue(remaining.toString(), remaining.isEmpty());
        assertEquals(
                new TreeSet<>(Arrays.asList(
                        "Action",
                        "ActiveMachineRecipe",
                        "AdvancedBlockCheckerCT",
                        "AdvancedItemCheckerCT",
                        "AdvancedItemModifierCT",
                        "ControllerGUIRenderEvent",
                        "ControllerMode",
                        "ControllerModelAnimationEvent",
                        "ControllerModelGetEvent",
                        "DynamicMachineUpgradeBuilder",
                        "DynamicOutputAdder",
                        "FactoryRecipeEvent",
                        "FactoryRecipeFailureEvent",
                        "FactoryRecipeFinishEvent",
                        "FactoryRecipeStartEvent",
                        "FactoryRecipeThread",
                        "FactoryRecipeTickEvent",
                        "GeoMachineModel",
                        "IBlockStatePredicate",
                        "IDynamicPatternInfo",
                        "IFunction",
                        "IMachineController",
                        "MMEvents",
                        "MachineController",
                        "MachineEvent",
                        "MachineRecipeThread",
                        "MachineStructureFormedEvent",
                        "MachineStructureUpdateEvent",
                        "MachineTickEvent",
                        "MachineUpgrade",
                        "MachineUpgradeBuilder",
                        "MachineUpgradeHelper",
                        "RecipeCheckEvent",
                        "RecipeEvent",
                        "RecipeFailureActions",
                        "RecipeFailureEvent",
                        "RecipeFinishEvent",
                        "RecipeModifier",
                        "RecipeModifierBuilder",
                        "RecipeStartEvent",
                        "RecipeThread",
                        "RecipeTickEvent",
                        "RegistryUpgrade",
                        "SimpleDynamicMachineUpgrade",
                        "SimpleMachineUpgrade",
                        "SmartInterfaceData",
                        "SmartInterfaceType",
                        "SmartInterfaceUpdateEvent",
                        "Sync",
                        "UpgradeEventHandlerCT",
                        "UpgradeEventHandlerWrapper",
                        "BlockArray",
                        "TaggedPositionBlockArray",
                        "BlockArrayBuilder",
                        "StatedMachineComponentBuilder",
                        "MultiBlockModifierBuilder",
                        "MultiBlockModifierReplacement",
                        "MachineJEICategory",
                        "MachineRegistry",
                        "MachineBuilder",
                        "MachineModifier",
                        "IngredientArrayBuilder",
                        "IngredientArrayPrimer",
                        "RecipeBuilder",
                        "RecipePrimer",
                        "MagicPrimer",
                        "WorldBlockSearch",
                        "RecipeAdapterBuilder",
                        "RecipeAdapterRule")),
                moved);
    }

    private void attach(int slots, int iron) {
        attach(slots, iron, false);
    }

    private void attach(int slots, int iron, boolean energy) {
        attach(slots, iron, energy, com.shiver.mmceu.api.recipe.RecipeCallbacks.EMPTY);
    }

    private void attach(int slots, int iron, boolean energy, com.shiver.mmceu.api.recipe.RecipeCallbacks callbacks) {
        attach(slots, iron, energy, callbacks, null);
    }

    private void attach(
            int slots,
            int iron,
            boolean energy,
            com.shiver.mmceu.api.recipe.RecipeCallbacks callbacks,
            java.util.function.Consumer<net.minecraft.nbt.NBTTagCompound> initial) {
        fixture = new ControllerFixture(1, slots, 0);
        MachineDefinition base = fixture.definition;
        MachineMeta meta = new MachineMeta(MACHINE, "machine.test", "Test", 123, base.meta.modes, slots);
        MachineBehaviorSpec behavior = new MachineBehaviorSpec(
                true, 4, 16, base.behavior.failurePolicy, Collections.emptyList(), false, false);
        MachineDefinition definition = new MachineDefinition(meta, base.blueprint, behavior, base.visual);
        CompiledRecipe.Builder builder = new CompiledRecipe.Builder(MACHINE, RECIPE)
                .duration(10)
                .parallel(4)
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 2)));
        if (energy) {
            builder.add(new RecipeRequirement<>(
                    BuiltinResources.ENERGY,
                    HatchRole.INPUT,
                    new com.shiver.mmceu.hatch.resource.EnergyRequirementStack(3, true),
                    true,
                    1,
                    "",
                    true,
                    false));
            fixture.hatches[0].storage.getEnergy().setEnergyLong(20);
        }
        CompiledRecipe recipe =
                builder.initialData(initial).callbacks(callbacks).build(fixture.types::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(fixture.types, MACHINE, Collections.singletonList(recipe));
        tile = new TileController(definition, EnumFacing.NORTH, fixture.types, bridge.driver(book));
        controller = MachineController.of(tile);
        if (iron > 0) {
            fixture.hatches[0].storage.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT, iron));
        }
        tile.attach(fixture.scheduler, fixture.index, fixture);
        fixture.form();
    }

    private void tick(int n) throws InterruptedException {
        for (int i = 0; i < n; i++) {
            fixture.scheduler.tick(fixture.scheduler.currentTick() + 1);
            fixture.scheduler.awaitIdle();
        }
        assertEquals(0, fixture.scheduler.searchErrors());
    }

    @Test
    public void legacyNamespacesWakeOnlyTheRegisteredMachine() throws Exception {
        AtomicInteger calls = new AtomicInteger(), formed = new AtomicInteger();
        MMEvents.onStructureFormed("test_machine", event -> formed.incrementAndGet());
        MMEvents.onMachinePostTick(LEGACY, event -> {
            assertSame(controller, event.getIMachineController());
            calls.incrementAndGet();
        });
        MMEvents.onMachinePreTick("modularmagic:other", e -> fail("wrong machine"));
        assertTrue(bridge.hasMachineTickEvent(MACHINE, Collections.emptyList()));
        assertFalse(new CraftTweakerIRBridge().hasMachineTickEvent(MACHINE, Collections.emptyList()));
        attach(1, 0);
        tick(6);
        assertEquals(1, formed.get());
        assertEquals(6, calls.get());
        assertEquals(0, fixture.scheduler.stats().sleepingCount);
        assertEquals(MACHINE.toString(), controller.getFormedMachineName());
        assertEquals(2, controller.getDynamicPattern("extensions").getSize());
        assertFalse(controller.setControllerMode("first", 1));
        tile.setWorld(new ModeWorld(true));
        assertFalse(controller.setControllerMode("first", 1));
        tile.setWorld(new ModeWorld(false));
        assertTrue(controller.setControllerMode("first", 1));
        assertEquals(1, tile.mode());
        tile.setWorld(null);
        bridge.clearForReload();
        tick(2);
        assertEquals(6, calls.get());
        assertEquals(1, fixture.scheduler.stats().sleepingCount);
    }

    @Test
    public void initialExperienceIsVisibleToChecksAndCanBeOverridden() throws Exception {
        List<Float> values = new ArrayList<>();
        bridge.onMachine(MACHINE.toString(), RecipeCheckEvent.class, event -> {
            var active = event.getActiveRecipe();
            if (event.phase == Phase.START) {
                assertEquals(.75f, active.getDataCompound().getFloat("experience"), 0);
                active.getData().memberSet("experience", new crafttweaker.api.data.DataFloat(2.5f));
            } else {
                assertEquals(2.5f, active.getDataCompound().getFloat("experience"), 0);
            }
        });
        bridge.onMachine(
                MACHINE.toString(),
                RecipeStartEvent.class,
                event -> values.add(event.getActiveRecipe().getDataCompound().getFloat("experience")));
        attach(
                1,
                2,
                false,
                com.shiver.mmceu.api.recipe.RecipeCallbacks.EMPTY,
                data -> data.setFloat("experience", .75f));
        tick(3);
        assertEquals(Collections.singletonList(2.5f), values);
    }

    @Test
    public void checkDataFollowsTheSelectedSlotThroughFinish() throws Exception {
        List<String> phases = new ArrayList<>();
        bridge.onMachine(MACHINE.toString(), RecipeCheckEvent.class, e -> {
            if (e.phase == Phase.START) {
                e.getActiveRecipe().getData().memberSet("token", new DataString("pre"));
            } else {
                phases.add("post/"
                        + e.getActiveRecipe().getData().memberGet("token").asString());
                e.getActiveRecipe().getData().memberSet("post", new DataString("end"));
            }
        });
        bridge.onMachine(MACHINE.toString(), RecipeStartEvent.class, e -> {
            e.getActiveRecipe().getData().memberSet("started", new DataString("yes"));
            phases.add(
                    "start/" + e.getActiveRecipe().getData().memberGet("token").asString());
            assertEquals("end", e.getActiveRecipe().getData().memberGet("post").asString());
        });
        bridge.onMachine(
                MACHINE.toString(),
                RecipeFinishEvent.class,
                e -> phases.add("finish/"
                        + e.getActiveRecipe().getData().memberGet("token").asString()));
        AtomicInteger calls = new AtomicInteger();
        com.shiver.mmceu.api.recipe.RecipeCallbacks.Builder callbacks =
                new com.shiver.mmceu.api.recipe.RecipeCallbacks.Builder();
        callbacks.dynamicOutput(machine -> {
            assertSame(tile, machine);
            assertNotNull(controller.getActiveRecipe());
            assertEquals(
                    "pre",
                    controller.getActiveRecipe().getData().memberGet("token").asString());
            assertEquals(
                    "yes",
                    controller.getActiveRecipe().getData().memberGet("started").asString());
            calls.incrementAndGet();
            return Collections.singletonList(new ItemStack(Items.EMERALD, 3));
        });
        attach(1, 2, false, callbacks.build());
        tick(3);
        assertEquals(
                "pre", controller.getActiveRecipe().getData().memberGet("token").asString());
        assertEquals(1, calls.get());
        tile.slots().get(0).dynamicOutputs().get(0).setCount(1);
        assertEquals(3, controller.getActiveRecipe().getDynamicOutputs().get(0).getCount());
        NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
        tile.detach();
        CraftTweakerDriver next = bridge.driver(((CraftTweakerDriver) tile.driver()).book());
        tile = new TileController(tile.structure().definition, EnumFacing.NORTH, fixture.types, next);
        tile.readFromNBT(saved);
        controller = next.controller();
        assertEquals(
                "pre", controller.getActiveRecipe().getData().memberGet("token").asString());
        assertEquals(3, controller.getActiveRecipe().getDynamicOutputs().get(0).getCount());
        tile.attach(fixture.scheduler, fixture.index, fixture);
        fixture.form();
        tick(12);
        assertEquals(1, calls.get());
        assertEquals(Arrays.asList("post/pre", "start/pre", "finish/pre"), phases);
    }

    @Test
    public void postCheckFailureReachesControllerDiagnosticsWithoutSpending() throws Exception {
        bridge.onMachine(MACHINE.toString(), RecipeCheckEvent.class, e -> {
            if (e.phase == Phase.END) {
                e.setFailed("batch rejected");
            }
        });
        attach(1, 2);
        tick(4);
        assertEquals("batch rejected", tile.metrics().recipeFailure());
        var failure = com.shiver.mmceu.recipe.RecipeDiagnosticProbe.request(tile);
        assertEquals("mmceu.probe.post_check", failure.key);
        assertEquals("batch rejected", failure.detail);
        assertFalse(controller.isWorking());
        assertEquals(2, fixture.hatches[0].storage.getItems().getSlotDirect(0).getCount());
    }

    @Test
    public void probeReusesPreCheckFailureWithoutCallingScriptsAgain() throws Exception {
        AtomicInteger checks = new AtomicInteger();
        bridge.onMachine(MACHINE.toString(), RecipeCheckEvent.class, e -> {
            checks.incrementAndGet();
            e.setFailed("coolant locked");
        });
        attach(1, 2);
        tick(4);
        int before = checks.get();
        var cause = com.shiver.mmceu.recipe.RecipeDiagnosticProbe.request(tile);
        assertEquals("mmceu.probe.pre_check", cause.key);
        assertEquals("coolant locked", cause.detail);
        assertSame(cause, com.shiver.mmceu.recipe.RecipeDiagnosticProbe.request(tile));
        assertEquals(before, checks.get());
    }

    @Test
    public void checkCanRescueMissingInputsWithoutDoubleSpending() throws Exception {
        List<String> calls = new ArrayList<>();
        bridge.onRecipe("iron", RecipeCheckEvent.class, event -> {
            calls.add(event.phase + "/" + event.getActiveRecipe().getGroupId());
            if (event.phase == Phase.START) {
                event.addModifier("half", factor("modularmachinery:item", 0.5f));
            }
        });
        attach(1, 1);
        tick(2);
        // Group 7 can run one parallel. The solver still has to try group 9 for a larger batch.
        assertEquals(Arrays.asList("START/7", "END/7", "START/9"), calls);
        assertTrue(controller.isWorking());
        assertEquals(1, controller.getActiveRecipe().getParallelism());
        assertTrue(fixture.hatches[0].storage.getItems().getSlotDirect(0).isEmpty());
    }

    @Test
    public void cancelThenApplyAttemptLocalFactorsAndParallelLimit() throws Exception {
        AtomicInteger checks = new AtomicInteger();
        MMEvents.onRecipeCheck(LEGACY, event -> {
            checks.incrementAndGet();
            event.setFailed("blocked");
        });
        attach(1, 5);
        tick(3);
        assertTrue(checks.get() > 0);
        assertFalse(controller.isWorking());
        assertEquals(5, fixture.hatches[0].storage.getItems().getSlotDirect(0).getCount());
        bridge.clearForReload();
        MMEvents.onRecipeCheck("modularmagic:test_machine", event -> {
            event.addModifier("time", factor("duration", 0.5f));
            event.getIMachineController().addModifier("iron", factor("modularmachinery:item", 0.5f));
            event.setParallelism(3);
        });
        tick(3);
        ActiveMachineRecipe active = controller.getActiveRecipe();
        assertNotNull(active);
        assertEquals(5, active.getTotalTick());
        assertEquals(3, active.getParallelism());
        assertEquals(3, active.getMaxParallelism());
        assertEquals(2, fixture.hatches[0].storage.getItems().getSlotDirect(0).getCount());
        assertFalse(controller.hasModifier("time"));
        assertEquals(1, tile.modifiers().resolved().duration, 0);
        assertTrue(tile.slots().get(0).timedWait());
    }

    private static RecipeModifier factor(String type, float scale) {
        return RecipeModifierBuilder.create(type, "input", scale, 1, false).build();
    }

    @Test
    public void liveSlotDataModifiersProgressAndSyncQueue() throws Exception {
        attach(1, 4);
        RecipeModifier speed = factor("duration", 2);
        controller.addModifier("a", speed);
        controller.addPermanentModifier("b", speed);
        assertEquals(4, tile.modifiers().resolved().duration, 0);
        controller.removeModifier("a");
        controller.removePermanentModifier("b");
        assertEquals(1, tile.modifiers().resolved().duration, 0);
        RecipeThread thread = controller.getRecipeThreadList()[0];
        thread.addPermanentModifier("speed", speed);
        thread.addModifier("once", speed);
        assertTrue(thread.hasModifier("once"));
        thread.removeModifier("once");
        tick(3);
        ActiveMachineRecipe active = thread.getActiveRecipe();
        assertSame(active, controller.getActiveRecipeList()[0]);
        assertEquals(20, active.getTotalTick());
        assertEquals(2, active.getParallelism());
        assertEquals("iron", active.getRegistryName());
        thread.removePermanentModifier("speed");
        assertFalse(thread.hasPermanentModifier("speed"));
        active.setTick(5);
        active.setTotalTick(9);
        tick(1);
        assertEquals(6, active.getTick());
        assertEquals(6, tile.slots().get(0).elapsedTicks());
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("name", "ok");
        controller.setCustomData(ScriptData.read(tag));
        active.setData(controller.getCustomData());
        controller.getCustomData().memberSet("name", new DataString("changed"));
        assertEquals("ok", active.getData().memberGet("name").asString());
        assertEquals(
                "changed",
                tile.writeToNBT(new NBTTagCompound())
                        .getCompoundTag("ScriptData")
                        .getString("name"));
        Thread[] ran = new Thread[1];
        Thread producer = new Thread(() -> Sync.addSyncTask(() -> ran[0] = Thread.currentThread()));
        producer.start();
        producer.join();
        assertNull(ran[0]);
        assertEquals(1, bridge.drainSyncTasks());
        assertSame(Thread.currentThread(), ran[0]);
        tick(3);
        assertFalse(controller.isWorking());
    }

    @Test
    public void upgradeInstallationAndRemovalReevaluateTheTimingWheel() throws Exception {
        AtomicInteger ticks = new AtomicInteger(), recipes = new AtomicInteger();
        MachineUpgradeBuilder.newBuilder("clock", "Clock", 1, 1)
                .addCompatibleMachines(LEGACY)
                .addModifier(false, "clock", factor("duration", 2))
                .addMachinePreTickHandler((event, upgrade) -> ticks.incrementAndGet())
                .addRecipePostTickHandler((event, upgrade) -> recipes.incrementAndGet())
                .buildAndRegister();
        MachineUpgrade upgrade = RegistryUpgrade.getUpgrade("clock");
        assertFalse(bridge.hasMachineTickEvent(MACHINE, Collections.emptyList()));
        assertTrue(bridge.hasRecipeOrFactoryTickEvent(RECIPE, Collections.singletonList(upgrade)));
        attach(1, 2);
        tick(3);
        assertTrue(tile.slots().get(0).timedWait());
        controller.install(upgrade);
        assertTrue(tile.hasMachineTickEvent());
        assertTrue(controller.hasMachineUpgrade("clock"));
        assertFalse(tile.slots().get(0).timedWait());
        assertEquals(2, tile.modifiers().resolved().duration, 0);
        tick(3);
        assertEquals(3, ticks.get());
        assertEquals(3, recipes.get());
        controller.uninstall(upgrade);
        assertTrue(tile.slots().get(0).timedWait());
        assertFalse(tile.hasMachineTickEvent());
        assertEquals(1, tile.modifiers().resolved().duration, 0);
        tick(7);
        assertFalse(controller.isWorking());
        assertEquals(3, recipes.get());
    }

    @Test
    public void additiveCostsAndChanceUseSeparateChannels() throws Exception {
        attach(1, 5);
        controller.addPermanentModifier(
                "extra",
                RecipeModifierBuilder.create("item", "input", 1, 0, false).build());
        controller.addPermanentModifier(
                "time",
                RecipeModifierBuilder.create("duration", "input", -2, 0, false).build());
        tick(3);
        assertEquals(1, controller.getActiveRecipe().getParallelism());
        assertEquals(8, controller.getActiveRecipe().getTotalTick());
        assertEquals(2, fixture.hatches[0].storage.getItems().getSlotDirect(0).getCount());
        controller.removePermanentModifier("extra");
        controller.addPermanentModifier(
                "chance",
                RecipeModifierBuilder.create("item", "input", 0, 1, true).build());
        tick(10);
        assertNotNull(controller.getActiveRecipe());
        assertEquals(2, fixture.hatches[0].storage.getItems().getSlotDirect(0).getCount());
    }

    @Test
    public void savedNamesAndUpgradeListenersSurviveRebinding() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        MachineUpgradeBuilder.newBuilder("watch", "Watch", 1, 1)
                .addMachinePostTickHandler((event, upgrade) -> calls.incrementAndGet())
                .addModifier(false, "watch", factor("duration", 2))
                .buildAndRegister();
        attach(1, 2);
        controller.install(bridge.upgrade("watch").copy(ItemStack.EMPTY));
        controller.addPermanentModifier("speed", factor("duration", 0.5f));
        tick(3);
        controller.getActiveRecipe().getData().memberSet("key", new DataString("saved"));
        NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
        tile.detach();
        CraftTweakerDriver next = bridge.driver(((CraftTweakerDriver) tile.driver()).book());
        tile = new TileController(tile.structure().definition, EnumFacing.NORTH, fixture.types, next);
        tile.readFromNBT(saved);
        controller = next.controller();
        assertEquals(
                "saved", controller.getActiveRecipe().getData().memberGet("key").asString());
        assertTrue(controller.hasModifier("speed"));
        assertEquals(1, tile.modifiers().resolved().duration, 0);
        controller.removePermanentModifier("speed");
        assertEquals(2, tile.modifiers().resolved().duration, 0);
        tile.attach(fixture.scheduler, fixture.index, fixture);
        fixture.form();
        tick(2);
        assertEquals(5, calls.get());
        controller.uninstall(controller.getMachineUpgrade("watch")[0]);
        assertFalse(tile.hasMachineTickEvent());
        assertEquals(1, tile.modifiers().resolved().duration, 0);
    }

    @Test
    public void dynamicProviderReadsFactoryStartDataFromItsOwnSlot() throws Exception {
        AtomicInteger starts = new AtomicInteger();
        List<String> observed = new ArrayList<>();
        bridge.onRecipe("iron", FactoryRecipeStartEvent.class, event -> controller
                .getActiveRecipe()
                .getData()
                .memberSet("factory", new DataString("slot" + starts.incrementAndGet())));
        var callbacks = new com.shiver.mmceu.api.recipe.RecipeCallbacks.Builder();
        callbacks.dynamicOutput(machine -> {
            observed.add(
                    controller.getActiveRecipe().getData().memberGet("factory").asString());
            return Collections.emptyList();
        });
        attach(2, 16, false, callbacks.build());
        tick(6);
        assertEquals(Arrays.asList("slot1", "slot2"), observed);
    }

    @Test
    public void factoryListenersAreRecipeSpecificAndCanPauseProgress() throws Exception {
        AtomicInteger starts = new AtomicInteger(), ticks = new AtomicInteger(), finishes = new AtomicInteger();
        bridge.onRecipe("modularmagic:iron", FactoryRecipeStartEvent.class, event -> starts.incrementAndGet());
        bridge.onRecipe("iron", FactoryRecipeTickEvent.class, event -> {
            if (event.phase == Phase.START && ticks.getAndIncrement() == 0) {
                event.preventProgressing("pause");
            }
        });
        bridge.onRecipe("iron", FactoryRecipeFinishEvent.class, event -> finishes.incrementAndGet());
        assertFalse(bridge.hasRecipeOrFactoryTickEvent(new ResourceLocation("mmceu:other"), Collections.emptyList()));
        attach(2, 2);
        tick(3);
        assertEquals(1, starts.get());
        assertEquals(0, controller.getActiveRecipe().getTick());
        tick(10);
        assertEquals(11, ticks.get());
        assertEquals(1, finishes.get());
    }

    @Test
    public void copiedUpgradeStacksOnlyOptedInFactorsAndTracksActualNbtEdits() {
        SimpleMachineUpgrade base = new SimpleMachineUpgrade(new UpgradeType("fast", "Fast", 1, 4));
        base.addStaticModifier(true, "speed", factor("duration", .5f));
        base.addStaticModifier(false, "fixed", factor("duration", .5f));
        SimpleMachineUpgrade installed = base.copy(ItemStack.EMPTY);
        installed.incrementStackSize(2);
        Map<String, RecipeModifier> factors = new HashMap<>();
        installed.collectStaticModifiers(factors);
        assertEquals(.125, factors.get("speed").value, .00001);
        assertEquals(.5, factors.get("fixed").value, .00001);
        assertEquals(1, base.getStackSize());
        installed.readNBT(new NBTTagCompound());
        installed.getCustomData();
        assertFalse(installed.hasCustomDataModified());
        installed.getCustomData().memberSet("name", new DataString("changed"));
        assertTrue(installed.hasCustomDataModified());
        installed.readNBT(installed.writeNBT());
        installed.setCustomData(installed.getCustomData());
        assertFalse(installed.hasCustomDataModified());
        installed.setCustomData(ScriptData.empty());
        assertTrue(installed.hasCustomDataModified());
        installed.readNBT(installed.writeNBT());
        installed.setCustomData(ScriptData.empty());
        assertFalse(installed.hasCustomDataModified());
    }

    @Test
    public void factorySeesUpgradeAcrossSlotsAndAppliesBothFactors() {
        attach(4, 0);
        SimpleMachineUpgrade upgrade = new SimpleMachineUpgrade(new UpgradeType("speed", "Speed", 1, 1));
        upgrade.addStaticModifier(false, "fast", factor("duration", .5f));
        controller.install(upgrade);
        assertTrue(controller.hasModifier("fast"));
        assertFalse(controller.hasModifier("absent"));
        controller.addModifier("another", factor("duration", .5f));
        assertEquals(.25, tile.modifiers().resolved().duration, .00001);
        controller.uninstall(upgrade);
        assertFalse(controller.hasModifier("fast"));
        assertEquals(.5, tile.modifiers().resolved().duration, .00001);
    }

    @Test
    public void zenModifierMatchesTheControllersLiveStructureAccess() {
        attach(1, 0);
        MultiBlockModifierReplacement replacement = MultiBlockModifierBuilder.newBuilder("speed")
                .setBlockArray(BlockArrayBuilder.newBuilder()
                        .addBlock(2, 0, 0, "minecraft:stone")
                        .getBlockArray())
                .build();
        assertTrue(replacement.matches(controller));
        assertTrue(replacement.matches(tile));
        fixture.broken = true;
        assertFalse(replacement.matches(controller));
        assertFalse(replacement.matches(new TileController()));
    }

    @Test
    public void staticPreviewNbtStaysSeparateFromPlacementAndMatchingAcrossRotations() {
        NBTTagCompound match = new NBTTagCompound(), preview = new NBTTagCompound();
        match.setInteger("value", 1);
        preview.setInteger("value", 2);
        BlockArrayBuilder blocks = BlockArrayBuilder.newBuilder();
        for (int x = 1; x <= 3; x++) {
            preview.setInteger("value", x == 3 ? 3 : 2);
            blocks.addBlock(x, 0, 0, "minecraft:furnace")
                    .setNBT(ScriptData.read(match))
                    .setPreviewNBT(ScriptData.read(preview));
        }
        com.shiver.mmceu.structure.spec.StructureBlueprint blueprint =
                blocks.getBlockArray().blueprint();
        assertEquals(2, blueprint.core.paletteSize());
        com.shiver.mmceu.api.structure.BlockMatcher matcher = blueprint.core.matcher(0);
        for (int i = 0; i < 4; i++) {
            matcher = matcher.rotated(net.minecraft.util.Rotation.CLOCKWISE_90);
            assertEquals(1, matcher.placementNbt().getInteger("value"));
            matcher.previewNbt().setInteger("value", -1);
            assertEquals(2, matcher.previewNbt().getInteger("value"));
            assertNull(matcher.match(matcher.representativeState(), match));
            assertNotNull(matcher.match(matcher.representativeState(), preview));
        }
    }

    @Test
    public void postOnlyRecipeRechecksVetoAndSharesOnlyEmptyInputsBetweenFactorySlots() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        var callbacks = com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder.newBuilder("iron", LEGACY, 10)
                .addPostCheckHandler(event -> {
                    assertEquals(Phase.END, event.phase);
                    if (calls.incrementAndGet() == 1) event.setFailed("locked");
                })
                .definition()
                .callbacks;
        var merged = new com.shiver.mmceu.api.recipe.RecipeCallbacks.Builder();
        merged.addAll(callbacks);
        attach(8, 0, false, merged.build());
        tick(3);
        long before = fixture.scheduler.stats().asyncSubmitted;
        tile.requestSearch();
        tick(3);
        assertEquals(before, fixture.scheduler.stats().asyncSubmitted);
        assertEquals(0, calls.get());
        var input = fixture.hatches[0].storage.getItems();
        input.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 2));
        tick(2);
        assertEquals(1, calls.get());
        assertEquals(2, input.getStackInSlot(0).getCount());
        assertFalse(controller.isWorking());
        tile.requestSearch();
        tick(2);
        assertEquals(2, calls.get());
        assertTrue(controller.isWorking());
        assertTrue(input.getStackInSlot(0).isEmpty());
    }

    @Test
    public void sameNameSlotCanStillRescueAnEmptyShortlistWithItsOwnModifier() throws Exception {
        attach(8, 1);
        tick(3);
        assertFalse(controller.isWorking());
        controller.thread(7).addPermanentModifier("half", factor("modularmachinery:item", 0.5f));
        tile.requestSearch();
        tick(5);
        assertTrue(tile.slots().get(7).active());
        assertEquals(1, tile.slots().get(7).parallelism());
        assertTrue(fixture.hatches[0].storage.getItems().getSlotDirect(0).isEmpty());
    }

    @Test
    public void localStartChecksCanRejectAndObserveLateMachineHandlers() throws Exception {
        var seen = new ArrayList<String>();
        var callbacks = com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder.newBuilder("iron", LEGACY, 10)
                .addPreCheckHandler(e -> {
                    seen.add("pre");
                    if (seen.size() == 1) e.setFailed("locked");
                })
                .addPostCheckHandler(e -> seen.add("post"))
                .definition()
                .callbacks;
        attach(1, 2, false, callbacks);
        tick(2);
        assertFalse(controller.isWorking());
        assertEquals("pre", seen.get(0));
        seen.clear();
        bridge.onMachine(MACHINE.toString(), RecipeCheckEvent.class, e -> seen.add(e.phase.name()));
        tile.requestSearch();
        tick(2);
        assertTrue(controller.isWorking());
        // The solver tries the other input group after a sub-cap match.
        assertEquals(java.util.Arrays.asList("START", "pre", "END", "post", "START", "pre"), seen);
    }

    @Test
    public void postCheckRequiresSolvedInputsAndCanVetoTheRealMatch() throws Exception {
        List<Phase> events = new ArrayList<>();
        bridge.onRecipe("iron", RecipeCheckEvent.class, event -> {
            events.add(event.phase);
            if (event.phase == Phase.START) {
                event.setParallelism(3);
                event.addModifier("duration", factor("duration", .5f));
            } else {
                ActiveMachineRecipe found = event.getActiveRecipe();
                assertEquals(2, found.getParallelism());
                assertEquals(3, found.getMaxParallelism());
                assertEquals(5, found.getTotalTick());
                assertEquals(7, found.getGroupId());
                event.setFailed("veto");
            }
        });
        attach(1, 0);
        tick(3);
        assertTrue(events.contains(Phase.START));
        assertFalse(events.contains(Phase.END));
        fixture.hatches[0].storage.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 4));
        tick(3);
        assertTrue(events.contains(Phase.END));
        assertFalse(controller.isWorking());
        assertEquals(4, fixture.hatches[0].storage.getItems().countItemMeta(Items.IRON_INGOT, 0));
    }

    @Test
    public void preTickCanBlockBothFactoryAndNormalCostsAndPostTickSeesDebit() throws Exception {
        List<String> events = new ArrayList<>();
        AtomicInteger pass = new AtomicInteger();
        bridge.onRecipe("iron", RecipeTickEvent.class, event -> {
            events.add(
                    "r" + event.phase + fixture.hatches[0].storage.getEnergy().getEnergyLong());
            if (event.phase == Phase.START && pass.getAndIncrement() == 0) {
                event.preventProgressing("wait");
            }
        });
        bridge.onRecipe("iron", FactoryRecipeTickEvent.class, event -> {
            events.add(
                    "f" + event.phase + fixture.hatches[0].storage.getEnergy().getEnergyLong());
            if (event.phase == Phase.START && pass.getAndIncrement() < 2) {
                event.preventProgressing("hold");
            }
        });
        attach(2, 2, true);
        tick(5);
        assertEquals(Arrays.asList("fSTART20", "fSTART20", "fSTART20", "fEND17"), events);
        assertEquals(1, tile.slots().get(0).elapsedTicks());
    }

    @Test
    public void resultChanceCanSuppressStartupAndTimedModifiersCanFinishImmediately() throws Exception {
        List<Phase> phases = new ArrayList<>();
        bridge.onRecipe("iron", ResultChanceCreateEvent.class, event -> {
            phases.add(event.phase);
            event.setResultChance(new com.shiver.mmceu.api.recipe.ResultChance(0) {
                @Override
                public boolean canWork(float chance) {
                    return false;
                }
            });
        });
        attach(1, 2);
        tick(5);
        assertEquals(2, fixture.hatches[0].storage.getItems().countItemMeta(Items.IRON_INGOT, 0));
        assertTrue(tile.slots().get(0).timedWait());
        assertEquals(3, tile.slots().get(0).elapsedTicks());
        controller.addModifier("speed", factor("duration", .5f));
        assertEquals(5, controller.getActiveRecipe().getTotalTick());
        controller.removeModifier("speed");
        tick(3);
        assertEquals(6, tile.slots().get(0).elapsedTicks());
        controller.addModifier("speed", factor("duration", .5f));
        assertFalse(tile.slots().get(0).active());
        assertEquals(Arrays.asList(Phase.START, Phase.END), phases);
    }

    @Test
    public void independentControllerModesAndSmartInterfacesRespectIngredientGroups() throws Exception {
        fixture = new ControllerFixture(1, 1, 0);
        var smart =
                new com.shiver.mmceu.hatch.TileHatchStatic(com.shiver.mmceu.api.hatch.HatchSpec.builder("test_smart")
                        .role(HatchRole.CONTROL)
                        .behavior(new com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior())
                        .build());
        var behavior = smart.behavior(com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior.class);
        behavior.set("heat", 5);
        var matcher = com.shiver.mmceu.api.structure.BlockMatcher.wildcard(net.minecraft.init.Blocks.STONE);
        var hatch = com.shiver.mmceu.api.structure.FunctionalSlotKind.HATCH;
        var blueprint = com.shiver.mmceu.structure.spec.StructureBlueprint.builder()
                .slot(1, 0, 0, matcher, hatch, "", 7, null)
                .slot(2, 0, 0, matcher, hatch, "", 9, null)
                .slot(3, 0, 0, matcher, hatch, "", 9, null)
                .build();
        MachineMeta meta =
                new MachineMeta(MACHINE, "test", "test", 0, Arrays.asList("a=0", "a=1", "b=0", "b=1", "b=2"), 1);
        MachineBehaviorSpec spec = new MachineBehaviorSpec(
                true,
                1,
                1,
                fixture.definition.behavior.failurePolicy,
                Collections.singletonList("heat"),
                false,
                false,
                Collections.singletonMap("heat", "wrong heat"));
        MachineDefinition definition = new MachineDefinition(meta, blueprint, spec, fixture.definition.visual);
        Map<String, Integer> modes = new HashMap<>();
        modes.put("a", 1);
        modes.put("b", 2);
        CompiledRecipe recipe = new CompiledRecipe.Builder(MACHINE, RECIPE)
                .duration(10)
                .controls(
                        modes,
                        Collections.singletonList(
                                new com.shiver.mmceu.api.recipe.SmartInterfaceRequirement("heat", 5, 5)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)))
                .build(fixture.types::ordinalOf);
        tile = new TileController(
                definition,
                EnumFacing.NORTH,
                fixture.types,
                bridge.driver(new CompiledRecipeBook(fixture.types, MACHINE, Collections.singletonList(recipe))));
        controller = MachineController.of(tile);
        fixture.hatches[0].storage.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        com.shiver.mmceu.api.structure.StructureAccess world = new com.shiver.mmceu.api.structure.StructureAccess() {
            public boolean isChunkLoaded(int x, int z) {
                return true;
            }

            public net.minecraft.block.state.IBlockState getBlockState(int x, int y, int z) {
                return fixture.getBlockState(x, y, z);
            }

            public NBTTagCompound getTileNbt(int x, int y, int z) {
                return null;
            }

            public Object getTileEntity(int x, int y, int z) {
                return x == 3 ? smart : x == 2 ? fixture.dynamic[0] : fixture.hatches[0];
            }
        };
        tile.attach(fixture.scheduler, fixture.index, world);
        while (fixture.index.pendingCount() > 0) {
            assertTrue(fixture.validator.tick(world) > 0);
        }
        tile.setWorld(new ModeWorld(false));
        assertTrue(controller.setControllerMode("a", 1));
        assertEquals(0, controller.getControllerMode("b"));
        tile.setWorld(null);
        tick(3);
        assertFalse(controller.isWorking());
        tile.setWorld(new ModeWorld(false));
        assertTrue(controller.setControllerMode("b", 2));
        tile.setWorld(null);
        assertEquals(1, controller.getControllerMode("a"));
        tick(3);
        assertFalse(controller.isWorking());
        assertEquals("wrong heat", tile.metrics().recipeFailure());
        fixture.dynamic[0].storage.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        tick(3);
        assertEquals(9, controller.getActiveRecipe().getGroupId());
        assertEquals(1, fixture.hatches[0].storage.getItems().countItemMeta(Items.IRON_INGOT, 0));
    }

    @Test
    public void physicalUpgradeEditsRefreshFullyOccupiedSlotsWithoutWaitingForSearch() throws Exception {
        MachineUpgradeBuilder.newBuilder("fast", "Fast", 1, 1)
                .addCompatibleMachines(LEGACY)
                .addModifier(false, "speed", factor("duration", .5f))
                .buildAndRegister();
        ItemStack card = new ItemStack(Items.EMERALD);
        bridge.support(card, RegistryUpgrade.getUpgrade("fast"));
        for (boolean active : new boolean[] {false, true}) {
            fixture = new ControllerFixture(1, 1, 0);
            var bus = new com.shiver.mmceu.hatch.TileHatchStatic(
                    com.shiver.mmceu.api.hatch.HatchSpec.builder("speed_test")
                            .role(HatchRole.CONTROL)
                            .behavior(new com.shiver.mmceu.hatch.behavior.UpgradeBehavior(1))
                            .build());
            var cards = bus.behavior(com.shiver.mmceu.hatch.behavior.UpgradeBehavior.class)
                    .handler();
            var matcher = com.shiver.mmceu.api.structure.BlockMatcher.wildcard(net.minecraft.init.Blocks.STONE);
            var hatch = com.shiver.mmceu.api.structure.FunctionalSlotKind.HATCH;
            var blueprint = com.shiver.mmceu.structure.spec.StructureBlueprint.builder()
                    .slot(1, 0, 0, matcher, hatch, "", 7, null)
                    .slot(2, 0, 0, matcher, hatch, "", 0, null)
                    .build();
            MachineMeta meta = new MachineMeta(MACHINE, "test", "test", 0, Collections.emptyList(), 1);
            MachineDefinition definition =
                    new MachineDefinition(meta, blueprint, fixture.definition.behavior, fixture.definition.visual);
            CompiledRecipe.Builder recipe = new CompiledRecipe.Builder(MACHINE, RECIPE)
                    .duration(12)
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)));
            if (active) {
                recipe.add(new RecipeRequirement<>(
                        BuiltinResources.ENERGY,
                        HatchRole.INPUT,
                        new com.shiver.mmceu.hatch.resource.EnergyRequirementStack(5, true),
                        true,
                        1,
                        "",
                        true,
                        false));
            }
            tile = new TileController(
                    definition,
                    EnumFacing.NORTH,
                    fixture.types,
                    bridge.driver(new CompiledRecipeBook(
                            fixture.types,
                            MACHINE,
                            Collections.singletonList(recipe.build(fixture.types::ordinalOf)))));
            var storage = fixture.hatches[0].storage;
            storage.getItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
            storage.getEnergy().setEnergyLong(100);
            com.shiver.mmceu.api.structure.StructureAccess world =
                    new com.shiver.mmceu.api.structure.StructureAccess() {
                        public boolean isChunkLoaded(int x, int z) {
                            return true;
                        }

                        public net.minecraft.block.state.IBlockState getBlockState(int x, int y, int z) {
                            return fixture.getBlockState(x, y, z);
                        }

                        public NBTTagCompound getTileNbt(int x, int y, int z) {
                            return null;
                        }

                        public Object getTileEntity(int x, int y, int z) {
                            return x == 2 ? bus : fixture.hatches[0];
                        }
                    };
            boolean prevDur = com.shiver.mmceu.core.config.MMCEUConfig.current.server.enableDurationMultiplier;
            com.shiver.mmceu.core.config.MMCEUConfig.current.server.enableDurationMultiplier = true;
            try {
                tile.attach(fixture.scheduler, fixture.index, world);
                while (fixture.index.pendingCount() > 0) {
                    assertTrue(fixture.validator.tick(world) > 0);
                }
                tick(3);
                var slot = tile.slots().get(0);
                assertEquals(!active, slot.timedWait());
                cards.setStackInSlot(0, card.copy());
                assertEquals(6, slot.durationTicks());
                assertEquals(1, slot.elapsedTicks());
                tick(1);
                assertEquals(active ? 85 : 100, storage.getEnergy().getEnergyLong());
                cards.setStackInSlot(0, ItemStack.EMPTY);
                assertEquals(12, slot.durationTicks());
                assertEquals(2, slot.elapsedTicks());
                tick(5);
                assertTrue(slot.active());
                assertEquals(active ? 60 : 100, storage.getEnergy().getEnergyLong());
                assertEquals(active ? 7 : 0, tile.metrics().activeCalls());
                tick(5);
                assertFalse(slot.active());
                tile.detach();
            } finally {
                com.shiver.mmceu.core.config.MMCEUConfig.current.server.enableDurationMultiplier = prevDur;
            }
            fixture.close();
            tile = null;
            fixture = null;
        }
    }

    private static UpgradeBehavior upgradeBus(int x) {
        TileHatchStatic bus = new TileHatchStatic(HatchSpec.builder("test_bus")
                .role(HatchRole.CONTROL)
                .behavior(UpgradeBehavior.upgradeBus(4))
                .build());
        bus.setPos(new BlockPos(x, 0, 0));
        return bus.behavior(UpgradeBehavior.class);
    }

    private void sync(UpgradeBehavior... buses) {
        controller.syncBusUpgrades(BusUpgrades.collect(bridge, MACHINE, Arrays.asList(buses)));
    }

    @Test
    public void staticBusCountsAreCappedAcrossSlotsAndBusesAndKeepRuntimeDataUntilRemoval() {
        attach(1, 0);
        SimpleMachineUpgrade speed = new SimpleMachineUpgrade(new UpgradeType("fast", "Fast", 1, 4));
        speed.addStaticModifier(true, "speed", factor("duration", .5f));
        bridge.support(new ItemStack(Items.EMERALD), speed);
        bridge.support(new ItemStack(Items.DIAMOND), new SimpleMachineUpgrade(new UpgradeType("other", "Other", 1, 1)));
        UpgradeBehavior a = upgradeBus(1), b = upgradeBus(2);
        a.handler().setStackInSlot(0, new ItemStack(Items.EMERALD, 16));
        sync(a, b);
        assertEquals(1, controller.installed().size());
        assertEquals(4, controller.installed().get(0).getStackSize());
        SimpleMachineUpgrade first =
                (SimpleMachineUpgrade) controller.installed().get(0);
        first.getCustomData().memberSet("state", new DataString("busy"));
        a.handler().setStackInSlot(0, new ItemStack(Items.EMERALD, 2));
        b.handler().setStackInSlot(1, new ItemStack(Items.EMERALD));
        a.handler().setStackInSlot(3, new ItemStack(Items.DIAMOND));
        sync(a, b);
        assertEquals(3, controller.getMachineUpgrade("fast")[0].getStackSize());
        assertEquals("busy", controller.getMachineUpgrade("fast")[0].writeNBT().getString("state"));
        a.handler().setStackInSlot(3, ItemStack.EMPTY);
        b.handler().setStackInSlot(2, new ItemStack(Items.EMERALD, 15));
        sync(a, b);
        assertEquals(1, controller.installed().size());
        MachineUpgrade merged = controller.installed().get(0);
        assertEquals(4, merged.getStackSize());
        assertEquals("busy", merged.writeNBT().getString("state"));
        Map<String, RecipeModifier> modifiers = new HashMap<>();
        merged.collectStaticModifiers(modifiers);
        assertEquals(.0625, modifiers.get("speed").value, .00001);
        a.handler().setStackInSlot(0, ItemStack.EMPTY);
        sync(a);
        assertTrue(controller.installed().isEmpty());
        sync(b);
        assertTrue(controller.installed().get(0).writeNBT().isEmpty());
        assertEquals(1, speed.getStackSize());
    }

    @Test
    public void dynamicEventsWriteOnlyTheBoundSlotsAndKeepTheUpgradeTag() {
        attach(1, 0);
        SimpleDynamicMachineUpgrade card = new SimpleDynamicMachineUpgrade(new UpgradeType("charge", "Charge", 1, 2));
        bridge.registerUpgrade("charge", card);
        bridge.support(new ItemStack(Items.IRON_PICKAXE), card);
        AtomicInteger calls = new AtomicInteger();
        card.addEventHandler(MachineTickEvent.class, (event, upgrade) -> {
            SimpleDynamicMachineUpgrade dynamic = (SimpleDynamicMachineUpgrade) upgrade;
            String initial = dynamic.writeItemNBT().getString("id");
            assertFalse(initial.isEmpty());
            dynamic.getCustomData().memberSet("seen", new DataString(initial));
            var next = ScriptData.empty();
            next.memberSet("id", new DataString(initial + "!"));
            dynamic.setItemData(next);
            dynamic.decrementItemDurability(3);
            calls.incrementAndGet();
        });
        UpgradeBehavior a = upgradeBus(1), b = upgradeBus(2);
        for (int i = 0; i < 3; i++) {
            ItemStack tool = new ItemStack(Items.IRON_PICKAXE);
            RegistryUpgrade.attach(tool, card);
            tool.getTagCompound().setString("id", "tool" + i);
            (i == 0 ? a : b).handler().setStackInSlot(i == 0 ? 0 : i - 1, tool);
        }
        sync(a, b);
        assertEquals(2, controller.installed().size());
        a.handler().setChangeListener(() -> sync(a, b));
        b.handler().setChangeListener(() -> sync(a, b));
        long rev = a.handler().getRevision();
        bridge.post(
                com.shiver.mmceu.api.event.MachineEventType.MACHINE_TICK,
                new MachineTickEvent(controller, Phase.START));
        assertEquals(2, calls.get());
        assertEquals(rev + 1, a.handler().getRevision());
        for (int i = 0; i < 2; i++) {
            ItemStack tool = (i == 0 ? a : b).handler().getStackInSlot(0);
            assertEquals("tool" + i + "!", tool.getTagCompound().getString("id"));
            assertTrue(tool.getSubCompound("MMCEUUpgrades").getBoolean("charge"));
            assertEquals(3, tool.getItemDamage());
            assertTrue(RegistryUpgrade.supportsUpgrade(tool));
        }
        assertEquals(0, b.handler().getStackInSlot(1).getItemDamage());
        sync(b, a);
        assertEquals("tool1", controller.installed().get(0).writeNBT().getString("seen"));
        assertTrue(controller.installed().get(1).writeNBT().isEmpty());
    }

    @Test
    public void builtinBusesApplyLateWhitelistAndClientDescriptionsUseTheirOwnFallbacks() {
        var registry = new com.shiver.mmceu.hatch.HatchRegistry();
        com.shiver.mmceu.hatch.builtin.BuiltinHatches.registerAll(registry);
        ItemStack dirt = new ItemStack(net.minecraft.init.Blocks.DIRT);
        ItemStack emerald = new ItemStack(Items.EMERALD, 16), diamond = new ItemStack(Items.DIAMOND);
        SimpleMachineUpgrade speed = new SimpleMachineUpgrade(new UpgradeType("fast", "Fast", 1, 4));
        speed.addDescription("tooltip");
        speed.setBusGUIDescriptionHandler(upgrade -> new String[] {"bus " + upgrade.getStackSize()});
        SimpleMachineUpgrade other = new SimpleMachineUpgrade(new UpgradeType("other", "Other", 1, 1));
        other.addDescription("fallback");
        RegistryUpgrade.addFixedUpgrade(emerald, speed);
        RegistryUpgrade.addFixedUpgrade(diamond, other);
        UpgradeBehavior.setDefaultUpgradeValidator(RegistryUpgrade::isUpgradeItem);
        try {
            int checked = 0;
            for (HatchSpec spec : registry.all()) {
                if (!spec.id().getPath().startsWith("upgrade_bus")) {
                    continue;
                }
                var inventory = new TileHatchStatic(spec)
                        .behavior(UpgradeBehavior.class)
                        .handler();
                assertFalse(inventory.isItemValid(0, dirt));
                assertEquals(1, inventory.insertItem(0, dirt, false).getCount());
                assertTrue(inventory.insertItem(0, emerald, false).isEmpty());
                checked++;
            }
            assertEquals(5, checked);
        } finally {
            UpgradeBehavior.setDefaultUpgradeValidator(null);
        }
        List<String> lines = new ArrayList<>();
        UpgradeDescriptions.appendBus(Arrays.asList(emerald, diamond), s -> s, lines);
        assertEquals(Arrays.asList("Fast ×4", "bus 4", "Other ×1", "fallback"), lines);
        lines.clear();
        UpgradeDescriptions.appendTooltip(emerald, lines);
        UpgradeDescriptions.appendTooltip(dirt, lines);
        assertEquals(Collections.singletonList("tooltip"), lines);
    }

    static final class ModeWorld extends net.minecraft.world.World {
        ModeWorld(boolean remote) {
            super(
                    null,
                    new net.minecraft.world.storage.WorldInfo(new NBTTagCompound()),
                    new net.minecraft.world.WorldProviderSurface(),
                    new net.minecraft.profiler.Profiler(),
                    remote);
        }

        @Override
        protected net.minecraft.world.chunk.IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
            return false;
        }

        @Override
        public net.minecraft.block.state.IBlockState getBlockState(net.minecraft.util.math.BlockPos pos) {
            return net.minecraft.init.Blocks.STONE.getDefaultState();
        }

        @Override
        public void markChunkDirty(net.minecraft.util.math.BlockPos pos, net.minecraft.tileentity.TileEntity tile) {}
    }
}
