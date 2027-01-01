package com.shiver.mmceu.machine.component;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.*;
import com.shiver.mmceu.api.recipe.*;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.compat.fluxnetworks.FluxHatchTile;
import com.shiver.mmceu.compat.fluxnetworks.FluxNetworksCompatPlugin;
import com.shiver.mmceu.compat.mekanism.*;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.*;
import com.shiver.mmceu.hatch.behavior.LiquidEnergizerBehavior;
import com.shiver.mmceu.hatch.behavior.ProcessingBehavior;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.*;
import com.shiver.mmceu.hatch.storage.*;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.*;
import java.nio.file.Files;
import java.util.ArrayList;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.*;

public class ComplementHatchesTest {
    private static final ResourceTypeRegistry types = new ResourceTypeRegistry();
    private static final HatchRegistry registry = new HatchRegistry();
    private static Gas gas;
    private final HatchBusIndex bus = new HatchBusIndex(types, () -> {}, () -> {});
    private final ModifierLedger modifiers = new ModifierLedger(types.size(), () -> {});
    private int position;

    @BeforeClass
    public static void setup() {
        Bootstrap.register();
        BuiltinResources.registerAll(types);
        BuiltinHatches.registerAll(registry);
        var plugin = new MekanismCompatPlugin();
        plugin.registerResources(types);
        plugin.registerHatches(registry);
        gas = GasRegistry.register(new Gas("mmceu_cycle_test", 0xabcdef));
    }

    private TileHatch hatch(String name) {
        return hatch(name, 0);
    }

    private TileHatch hatch(String name, int group) {
        HatchSpec spec = registry.getById(name);
        TileHatch tile = spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
        tile.setPos(new BlockPos(++position, 8, 0));
        bus.bind(
                tile.getPos().toLong(),
                new FunctionalSlot(position, 0, 0, FunctionalSlotKind.HATCH, 0, "", group, null),
                tile,
                null);
        return tile;
    }

    private RecipeInventory inventory() {
        bus.freeze();
        bus.applyOverclocks(modifiers);
        return RecipeInventory.from(types, bus);
    }

    private CompiledRecipe.Builder recipe() {
        return new CompiledRecipe.Builder(
                        new ResourceLocation("mmceu:machine"), new ResourceLocation("mmceu:cycle_test"))
                .duration(64);
    }

    private ParallelRecipeSolver.Match solve(RecipeInventory inventory, CompiledRecipe.Builder recipe) {
        return new ParallelRecipeSolver()
                .solve(
                        recipe.build(types::ordinalOf),
                        new RecipeQuery(inventory, 0, 0, modifiers.resolved(), 1, false, ConditionContext.EMPTY));
    }

    @Test
    public void cyclesFirstAndOnlyTheAmountDebitedFromThatSlot() {
        var ordinary = hatch("item_input_small").findStorageHandler(FlatItemStorage.class);
        var output = hatch("item_output_small").findStorageHandler(FlatItemStorage.class);
        var cycle = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatItemStorage.class);
        ordinary.setStackInSlot(0, new ItemStack(Items.APPLE, 12));
        cycle.setStackInSlot(6, new ItemStack(Items.APPLE, 2));
        var inv = inventory();
        var match = solve(
                inv,
                recipe().add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.APPLE, 0, 3)))
                        .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.APPLE, 0, 5)))
                        .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.DIAMOND, 0, 1))));
        assertNotNull(match);
        assertEquals(2, cycle.getStackInSlot(6).getCount());
        RecipeExecution execution = match.execution();
        assertTrue(execution.start());
        assertEquals(11, ordinary.getStackInSlot(0).getCount());
        assertTrue(cycle.getStackInSlot(6).isEmpty());
        for (int i = 0; i < output.getSlots(); i++) output.setStackInSlot(i, new ItemStack(Items.STICK, 64));
        assertFalse(execution.finish(inv));
        assertTrue(cycle.getStackInSlot(6).isEmpty());
        output.setStackInSlot(0, ItemStack.EMPTY);
        output.setStackInSlot(1, ItemStack.EMPTY);
        assertTrue(execution.finish(inv));
        assertEquals(2, cycle.getStackInSlot(6).getCount());
        assertEquals(0, cycle.countItemMeta(Items.DIAMOND, 0));
        assertEquals(3, output.countItemMeta(Items.APPLE, 0));
        assertEquals(1, output.countItemMeta(Items.DIAMOND, 0));
    }

    @Test
    public void requiresActualMatchingInputsEvenWhenAssemblyHasSpace() {
        var ordinary = hatch("item_input_small").findStorageHandler(FlatItemStorage.class);
        var cycle = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatItemStorage.class);
        ordinary.setStackInSlot(0, new ItemStack(Items.APPLE));
        cycle.setStackInSlot(0, new ItemStack(Items.DIAMOND));
        var inv = inventory();
        assertNull(solve(
                inv,
                recipe().add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.APPLE, 0, 1)))
                        .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.APPLE, 0, 1)))));
        NBTTagCompound different = new NBTTagCompound();
        different.setInteger("grade", 3);
        assertNull(solve(
                inv,
                recipe().add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.DIAMOND, 0, 1)))
                        .add(new RecipeRequirement<>(
                                ITEM, OUTPUT, new ItemRequirementStack(Items.DIAMOND, 0, different, 1)))));
    }

    @Test
    public void fullAssemblyCanCycleMixedFluidAndGasWithoutAnOutputHatch() {
        var regular = hatch("fluid_input_vacuum").findStorageHandler(FlatFluidStorage.class);
        regular.fill(new FluidStack(FluidRegistry.WATER, 100), true);
        var assembly = hatch("self_cycle_assembly_hatch");
        var fluids = assembly.findStorageHandler(FlatFluidStorage.class);
        var gases = assembly.findStorageHandler(FlatGasStorage.class);
        assertEquals(512000, fluids.fill(new FluidStack(FluidRegistry.WATER, 512000), true));
        assertEquals(512000, gases.fill(gas, 512000, true));
        assertNull(gases.getTank(0));
        assertNotNull(gases.getTank(1));
        var inv = inventory();
        var recipe = recipe();
        for (HatchRole role : new HatchRole[] {INPUT, OUTPUT}) {
            recipe.add(new RecipeRequirement<>(FLUID, role, new FluidRequirementStack(FluidRegistry.WATER, 100)));
            recipe.add(new RecipeRequirement<>(MekanismCompatPlugin.GAS, role, new GasRequirementStack(gas, 512000)));
        }
        var exec = solve(inv, recipe).execution();
        assertTrue(exec.start());
        assertEquals(511900, fluids.getTankDirect(0).amount);
        assertEquals(100, regular.getTankDirect(0).amount);
        assertNull(gases.getTank(1));
        assertTrue(exec.finish(inv));
        assertEquals(512000, fluids.getTankDirect(0).amount);
        assertEquals(512000, gases.getTank(1).amount);
    }

    @Test
    public void perTickFluidCanReturnToItsOwnFullTank() {
        var assembly = hatch("self_cycle_assembly_hatch");
        var fluids = assembly.findStorageHandler(FlatFluidStorage.class);
        assertEquals(512000, fluids.fill(new FluidStack(FluidRegistry.WATER, 512000), true));
        var inv = inventory();
        var recipe = recipe();
        for (HatchRole role : new HatchRole[] {INPUT, OUTPUT}) {
            recipe.add(new RecipeRequirement<>(
                    FLUID, role, new FluidRequirementStack(FluidRegistry.WATER, 200), true, 1, "", true, false));
        }
        var exec = solve(inv, recipe).execution();
        assertTrue(exec.start());
        assertEquals(DiagnosticMetrics.BlockingReason.NONE, RecipeExecutionFixture.tick(exec, inv));
        assertEquals(512000, fluids.getTankDirect(0).amount);
        assertTrue(exec.finish(inv));
    }

    @Test
    public void sharedAssemblyOutranksGroupLocalInput() {
        var local = hatch("item_input_small", 9).findStorageHandler(FlatItemStorage.class);
        var cycle = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatItemStorage.class);
        local.setStackInSlot(0, new ItemStack(Items.APPLE, 6));
        cycle.setStackInSlot(2, new ItemStack(Items.APPLE, 2));
        var inv = inventory();
        var exec = solve(
                        inv,
                        recipe().add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.APPLE, 0, 2))))
                .execution();
        assertEquals(9, exec.group);
        assertTrue(exec.start());
        assertEquals(6, local.getStackInSlot(0).getCount());
        assertTrue(cycle.getStackInSlot(2).isEmpty());
    }

    @Test
    public void concurrentCreditsSurviveReloadAndStayWithTheDebitedHatch() {
        var left = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatItemStorage.class);
        var right = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatItemStorage.class);
        left.setStackInSlot(3, new ItemStack(Items.APPLE, 2));
        right.setStackInSlot(5, new ItemStack(Items.APPLE, 2));
        var inv = inventory();
        var spec = recipe().add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.APPLE, 0, 2)))
                .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.APPLE, 0, 2)));
        RecipeExecution first = solve(inv, spec).execution();
        assertTrue(first.start());
        inv.refresh();
        RecipeExecution second = solve(inv, spec).execution();
        assertTrue(second.start());
        assertTrue(left.getStackInSlot(3).isEmpty());
        assertTrue(right.getStackInSlot(5).isEmpty());
        RecipeExecution restored = RecipeExecutionFixture.reload(first, types);
        assertTrue(second.finish(inv));
        assertTrue(left.getStackInSlot(3).isEmpty());
        assertEquals(2, right.getStackInSlot(5).getCount());
        assertTrue(restored.finish(inv));
        assertEquals(2, left.getStackInSlot(3).getCount());
        assertFalse(restored.finish(inv));
    }

    @Test
    public void probingDoesNotRerollIngredientArrayChanceOrRefundUnspentInputs() {
        var cycle = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatItemStorage.class);
        var out = hatch("item_output_small").findStorageHandler(FlatItemStorage.class);
        cycle.setStackInSlot(0, new ItemStack(Items.APPLE, 1));
        var empty = java.util.Collections.<ItemSpec.Transform>emptyList();
        var child = new ItemRequirementStack(Items.APPLE, 0, 1)
                .withSpec(new ItemSpec(null, 1, 1, 0, .5f, null, empty, null, false, false));
        var array = new ItemRequirementStack(java.util.Collections.singletonList(child), 1)
                .withSpec(new ItemSpec(null, 1, 1, 0, 1, null, empty, null, true, false));
        var inv = inventory();
        var exec = solve(
                        inv,
                        recipe().add(new RecipeRequirement<>(ITEM, INPUT, array))
                                .add(new RecipeRequirement<>(
                                        ITEM, OUTPUT, new ItemRequirementStack(Items.APPLE, 0, 1))))
                .execution();
        var rolls = new ResultChance(0) {
            int count;

            @Override
            public boolean canWork(float chance) {
                if (chance == .5f) return ++count > 1;
                return true;
            }
        };
        assertTrue(exec.start(rolls));
        assertEquals(1, rolls.count);
        assertTrue(exec.finish(inv));
        assertEquals(1, cycle.countItemMeta(Items.APPLE, 0));
        assertEquals(1, out.countItemMeta(Items.APPLE, 0));
    }

    @Test
    public void liquidConversionIsLongExactAndKeepsFractionalRoom() {
        var config = MMCEUConfig.current.processing;
        String[] original = config.fluidEnergyRatios;
        try {
            assertEquals(1000000000, config.ratio("flux"));
            config.fluidEnergyRatios = new String[] {"water=1000000000", "lava=-2"};
            var tile = hatch("liquid_energizer_hatch_vacuum");
            var fuel = tile.behavior(LiquidEnergizerBehavior.class);
            var energy = tile.findStorageHandler(LongEnergyStorage.class);
            assertEquals(0, fuel.fill(new FluidStack(FluidRegistry.LAVA, 50), true));
            assertEquals(1638400, fuel.fill(new FluidStack(FluidRegistry.WATER, Integer.MAX_VALUE), false));
            assertNull(fuel.drain(1, false));
            assertEquals(1638400, fuel.fill(new FluidStack(FluidRegistry.WATER, Integer.MAX_VALUE), true));
            assertEquals(1638400000000000L, energy.getCapacityLong());
            energy.setEnergyLong(1);
            fuel.onTick(tile);
            assertEquals(1638399000000001L, energy.getEnergyLong());
            assertEquals(1, fuel.drain(50, false).amount);
            var loaded = new TileHatchTickable(tile.spec());
            loaded.readFromNBT(tile.writeToNBT(new NBTTagCompound()));
            var saved = loaded.findStorageHandler(LongEnergyStorage.class);
            assertEquals(1, saved.extractEnergyLong(1, false));
            loaded.update();
            assertEquals(1638400000000000L, saved.getEnergyLong());
            assertNull(loaded.behavior(LiquidEnergizerBehavior.class).drain(1, false));
        } finally {
            config.fluidEnergyRatios = original;
        }
    }

    @Test
    public void configRoundTripsLongCapacitiesAndStacking() throws Exception {
        var path = Files.createTempFile("mmceu-fuel", ".cfg").toFile();
        try {
            var config = new MMCEUConfig(path);
            config.processing.stackThreads = true;
            config.processing.stackOverclocks = true;
            config.processing.threads[1] = 2.125;
            config.processing.fluidCapacity = 4000000000L;
            config.processing.energyCapacity = Long.MAX_VALUE;
            config.processing.fluidEnergyRatios =
                    new String[] {"invalid", "water=12", "water=45", "lava=9223372036854775807"};
            config.save();
            var loaded = new MMCEUConfig(path).processing;
            assertTrue(loaded.stackThreads && loaded.stackOverclocks);
            assertEquals(2.125, loaded.threads[1], 0);
            assertEquals(4000000000L, loaded.fluidCapacity);
            assertEquals(Long.MAX_VALUE, loaded.energyCapacity);
            assertEquals(45, loaded.ratio("water"));
            assertEquals(Long.MAX_VALUE, loaded.ratio("lava"));
        } finally {
            Files.deleteIfExists(path.toPath());
        }
    }

    @Test
    public void tierSelectionRoundingAndRepeatedHatches() {
        int[] counts = {2, 1, 0, 0, 0, 0};
        var config = MMCEUConfig.current.processing;
        assertEquals(3, ProcessingBehavior.threadMultiplier(counts, config.threads, false), 0);
        assertEquals(12, ProcessingBehavior.threadMultiplier(counts, config.threads, true), 0);
        assertEquals(.0625, ProcessingBehavior.multiplier(counts, config.duration, true), 0);
        assertEquals(256, ProcessingBehavior.multiplier(counts, config.energy, true), 0);
        assertEquals(7, ProcessingBehavior.capacity(3, 2, 1.5));
        for (String id : new String[] {"thread_hatch_mk1", "thread_hatch_mk6", "thread_hatch_mk6"}) hatch(id);
        bus.freeze();
        assertEquals(50, bus.capacity(3, 2));
    }

    @Test
    public void stackingDoesNotEagerlyAllocateBillionsOfIdleThreads() {
        var counts = new int[] {0, 0, 0, 0, 0, 8};
        double factor = ProcessingBehavior.threadMultiplier(counts, MMCEUConfig.current.processing.threads, true);
        assertEquals(Integer.MAX_VALUE, ProcessingBehavior.capacity(2, 4, factor));
        try (var fixture = new ControllerFixture(1, 1, 6)) {
            var driver = new ControllerFixture.Driver();
            var tile = fixture.attach(0, driver);
            var slots = new ExecutionSlotPool(tile, driver, 1);
            slots.setBaseCapacity(Integer.MAX_VALUE, fixture.scheduler);
            slots.setExtraCapacity(2, fixture.scheduler);
            assertEquals(Integer.MAX_VALUE, slots.baseCapacity());
            assertEquals(64, slots.view().size());
            assertEquals(Integer.MAX_VALUE, slots.capacity());
            slots.setBaseCapacity(0, fixture.scheduler);
            assertEquals(2, slots.view().size());
            tile.detach();
        }
    }

    @Test
    public void overclockScalesTickCostWithoutScalingStartup() {
        hatch("overclock_hatch_mk1");
        hatch("overclock_hatch_mk2");
        var energy = hatch("energy_input_ludicrous").findStorageHandler(LongEnergyStorage.class);
        energy.setEnergyLong(167);
        var inventory = inventory();
        var match = solve(
                inventory,
                recipe().add(new RecipeRequirement<>(ENERGY, INPUT, new EnergyRequirementStack(7, false)))
                        .add(new RecipeRequirement<>(
                                ENERGY, INPUT, new EnergyRequirementStack(10, true), true, 1, "", true, false)));
        assertNotNull(match);
        assertEquals(16, match.duration);
        var exec = match.execution();
        assertTrue(exec.start());
        assertEquals(160, exec.energyPerTick(true));
        assertEquals(160, energy.getEnergyLong());
    }

    @Test
    public void thresholdIsInclusiveCanBeDisabledAndSurvivesNbt() {
        try (var fixture = new ControllerFixture(1, 1, 6)) {
            TileController tile = fixture.attach(0, new ControllerFixture.Driver());
            fixture.form();
            tile.configureRedstone(true);
            tile.configureRedstone(false);
            tile.updateRedstone(1);
            assertTrue(tile.canRun());
            tile.updateRedstone(2);
            assertFalse(tile.canRun());
            var copy = new TileController(
                    fixture.definition, EnumFacing.NORTH, fixture.types, new ControllerFixture.Driver());
            copy.readFromNBT(tile.writeToNBT(new NBTTagCompound()));
            assertEquals(2, copy.shutdownThreshold());
            for (int i = 2; i <= 15; i++) tile.configureRedstone(false);
            assertEquals(0, tile.shutdownThreshold());
            tile.updateRedstone(15);
            assertTrue(tile.canRun());
            tile.configureRedstone(true);
            assertEquals(1, tile.shutdownThreshold());
            tile.detach();
        }
    }

    @Test
    public void thresholdPausesAndResumesTheSameTimedRecipe() throws Exception {
        try (var fixture = new ControllerFixture(1, 1, 6)) {
            var driver = new ControllerFixture.Driver();
            var tile = fixture.attach(0, driver);
            tile.configureRedstone(true);
            tile.configureRedstone(false);
            fixture.hatches[0].storage.getItems().setStackInSlot(0, new ItemStack(Items.APPLE));
            fixture.form();
            fixture.scheduler.tick(1);
            fixture.scheduler.awaitIdle();
            fixture.scheduler.tick(2);
            fixture.scheduler.tick(4);
            tile.updateRedstone(2);
            fixture.scheduler.tick(44);
            assertEquals(2, tile.slots().get(0).elapsedTicks());
            assertEquals(0, driver.finishes);
            tile.updateRedstone(1);
            fixture.scheduler.tick(47);
            assertEquals(1, driver.starts);
            assertEquals(1, driver.finishes);
            tile.detach();
        }
    }

    @Test
    public void disablingFluxIntegrationRegistersNeitherConnector() {
        var config = MMCEUConfig.current.general;
        boolean initial = config.enableFluxNetworksIntegration;
        try {
            config.enableFluxNetworksIntegration = false;
            var disabled = new HatchRegistry();
            new FluxNetworksCompatPlugin().registerHatches(disabled);
            assertEquals(0, disabled.size());
        } finally {
            config.enableFluxNetworksIntegration = initial;
        }
    }

    @Test
    public void fluxConnectorsExposeOppositeSidesOfOneNativeBuffer() {
        HatchRegistry optional = new HatchRegistry();
        assertNull(registry.getById("flux_output_hatch"));
        new FluxNetworksCompatPlugin().registerHatches(optional);
        assertEquals(2, optional.size());
        var point = new FluxHatchTile.Input(optional.getById("flux_input_hatch"));
        var plug = new FluxHatchTile.Output(optional.getById("flux_output_hatch"));
        var handlers = new ArrayList<IEnergyStorage>();
        point.collectResourceHandlers(ENERGY, handlers);
        plug.collectResourceHandlers(ENERGY, handlers);
        assertEquals(10000, point.getTransferHandler().getRequest());
        assertEquals(0, plug.getTransferHandler().getRequest());
        assertEquals(800, handlers.get(1).receiveEnergy(800, false));
        point.getTransferHandler().addToBuffer(plug.getTransferHandler().removeFromBuffer(1000));
        assertEquals(800, handlers.get(0).getEnergyStored());
        assertEquals(0, handlers.get(1).getEnergyStored());
        var restored = new FluxHatchTile.Input(point.spec());
        restored.readFromNBT(point.writeToNBT(new NBTTagCompound()));
        assertEquals(800, restored.getTransferBuffer());
    }

    @Test
    public void probeAcceptsReplenishmentBetweenStartupAndTickAndNeverSpendsCreditsTwice() {
        var fluid = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatFluidStorage.class);
        var water = new FluidRequirementStack(FluidRegistry.WATER, 100);
        fluid.fill(new FluidStack(FluidRegistry.WATER, 100), true);
        var inv = inventory();
        var spec = recipe().add(new RecipeRequirement<>(FLUID, INPUT, water))
                .add(new RecipeRequirement<>(FLUID, INPUT, water, true, 1, "", true, false))
                .add(new RecipeRequirement<>(FLUID, OUTPUT, water, true, 1, "", true, false))
                .add(new RecipeRequirement<>(FLUID, OUTPUT, water));
        var execution = solve(inv, spec).execution();
        assertEquals(100, fluid.getTankDirect(0).amount);
        assertEquals(
                RecipeDiagnosticProbe.Reason.NONE,
                RecipeExecutionFixture.diagnose(inv, types, spec.build(types::ordinalOf), modifiers).reason);
        assertTrue(execution.start());
        assertNull(fluid.getTankDirect(0));
        assertEquals(DiagnosticMetrics.BlockingReason.MISSING_INPUT, RecipeExecutionFixture.tick(execution, inv));
        fluid.fill(new FluidStack(FluidRegistry.WATER, 100), true);
        assertEquals(DiagnosticMetrics.BlockingReason.NONE, RecipeExecutionFixture.tick(execution, inv));
        assertEquals(100, fluid.getTankDirect(0).amount);
        assertTrue(RecipeExecutionFixture.reload(execution, types).finish(inv));
        assertEquals(200, fluid.getTankDirect(0).amount);
        assertNull(solve(inv, spec.add(new RecipeRequirement<>(FLUID, OUTPUT, water))));
    }

    @Test
    public void flexibleTickInputsUseSharedCycleFirstAndKeepFrozenSharedSuffix() {
        var local = hatch("item_input_small", 1).findStorageHandler(FlatItemStorage.class);
        hatch("item_input_small", 2)
                .findStorageHandler(FlatItemStorage.class)
                .setStackInSlot(0, new ItemStack(Items.STICK));
        var cycle = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatItemStorage.class);
        local.setStackInSlot(0, new ItemStack(Items.APPLE, 5));
        cycle.setStackInSlot(2, new ItemStack(Items.APPLE));
        cycle.setStackInSlot(3, new ItemStack(Items.COAL));
        var apple = new ItemRequirementStack(Items.APPLE, 0, 1);
        var coal = new ItemRequirementStack(Items.COAL, 0, 1);
        var flexible = new ItemRequirementStack(java.util.Arrays.asList(apple, coal), 1);
        var inv = inventory();
        assertTrue(RecipeExecutionFixture.sharesItemSnapshot(inv, types));
        var spec = recipe().add(new RecipeRequirement<>(ITEM, INPUT, flexible))
                .add(new RecipeRequirement<>(ITEM, INPUT, flexible, true, 1, "", true, false))
                .add(new RecipeRequirement<>(
                        ITEM,
                        INPUT,
                        new ItemRequirementStack(java.util.Arrays.asList(coal, apple), 1),
                        true,
                        1,
                        "",
                        true,
                        false))
                .add(new RecipeRequirement<>(ITEM, OUTPUT, apple, true, 1, "", true, false))
                .add(new RecipeRequirement<>(ITEM, OUTPUT, coal, true, 1, "", true, false));
        var exec = solve(inv, spec).execution();
        assertTrue(exec.start());
        assertEquals(5, local.getStackInSlot(0).getCount());
        assertTrue(cycle.getStackInSlot(2).isEmpty());
        cycle.setStackInSlot(2, new ItemStack(Items.APPLE));
        assertEquals(DiagnosticMetrics.BlockingReason.NONE, RecipeExecutionFixture.tick(exec, inv));
        assertEquals(5, local.getStackInSlot(0).getCount());
        assertEquals(1, cycle.getStackInSlot(2).getCount());
        assertEquals(1, cycle.getStackInSlot(3).getCount());
    }

    @Test
    public void relocatedFluidAndGasReturnToTheirExistingTanksAfterReload() {
        var assembly = hatch("self_cycle_assembly_hatch");
        var fluids = assembly.findStorageHandler(FlatFluidStorage.class);
        var gases = assembly.findStorageHandler(FlatGasStorage.class);
        assertEquals(30, fluids.fillTank(0, new FluidStack(FluidRegistry.WATER, 30), true));
        assertEquals(40, gases.fillTank(1, gas, 40));
        var inv = inventory();
        var spec = recipe();
        for (var role : new HatchRole[] {INPUT, OUTPUT}) {
            spec.add(new RecipeRequirement<>(FLUID, role, new FluidRequirementStack(FluidRegistry.WATER, 30)));
            spec.add(new RecipeRequirement<>(MekanismCompatPlugin.GAS, role, new GasRequirementStack(gas, 40)));
        }
        var exec = solve(inv, spec).execution();
        assertTrue(exec.start());
        assertEquals(5, fluids.fillTank(2, new FluidStack(FluidRegistry.WATER, 5), true));
        assertEquals(7, gases.fillTank(3, gas, 7));
        assertTrue(RecipeExecutionFixture.reload(exec, types).finish(inv));
        assertNull(fluids.getTankDirect(0));
        assertNull(gases.getTank(1));
        assertEquals(35, fluids.getTankDirect(2).amount);
        assertEquals(47, gases.getTank(3).amount);
    }

    @Test
    public void fluidAndGasExclusionUsesBothUncommittedTankViews() {
        var assembly = hatch("self_cycle_assembly_hatch");
        var fluids = assembly.findStorageHandler(FlatFluidStorage.class);
        var gases = assembly.findStorageHandler(FlatGasStorage.class);
        var tx = new com.shiver.mmceu.api.resource.TransactionLog();
        var water = new FluidRequirementStack(FluidRegistry.WATER, 30);
        var gasCost = new GasRequirementStack(gas, 40);
        assertEquals(30, FLUID.restore(fluids, 0, water, 30, tx));
        assertEquals(0, MekanismCompatPlugin.GAS.restore(gases, 0, gasCost, 40, tx));
        tx.clear();
        assertNull(fluids.getTankDirect(0));
        assertEquals(40, MekanismCompatPlugin.GAS.restore(gases, 0, gasCost, 40, tx));
        assertEquals(0, FLUID.restore(fluids, 0, water, 30, tx));
        tx.commit();
        tx.clear();
        assertTrue(MekanismCompatPlugin.GAS.reserveInput(gasCost, 1, java.util.Collections.singletonList(gases), tx));
        assertEquals(30, FLUID.restore(fluids, 0, water, 30, tx));
        tx.commit();
        tx.clear();
        assertNull(gases.getTank(0));
        assertEquals(30, fluids.getTankDirect(0).amount);
    }

    @Test
    public void diagnosticUsesOverclockedDemandAndRefundsWithoutCallbacksOrMutation() {
        hatch("overclock_hatch_mk2");
        var energy = hatch("energy_input_ludicrous").findStorageHandler(LongEnergyStorage.class);
        var cycle = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatItemStorage.class);
        cycle.setStackInSlot(1, new ItemStack(Items.APPLE));
        var apple = new ItemRequirementStack(Items.APPLE, 0, 1);
        var recipe = recipe().preCheck(ctx -> fail("diagnostics invoked script"))
                .add(new RecipeRequirement<>(ITEM, INPUT, apple))
                .add(new RecipeRequirement<>(ITEM, OUTPUT, apple))
                .add(new RecipeRequirement<>(
                        ENERGY, INPUT, new EnergyRequirementStack(10, true), true, 1, "", true, false))
                .build(types::ordinalOf);
        var inv = inventory();
        energy.setEnergyLong(159);
        var fault = RecipeExecutionFixture.diagnose(inv, types, recipe, modifiers);
        assertEquals(RecipeDiagnosticProbe.Reason.ENERGY, fault.reason);
        assertEquals("160 FE/t", fault.detail);
        energy.setEnergyLong(160);
        assertEquals(
                RecipeDiagnosticProbe.Reason.NONE,
                RecipeExecutionFixture.diagnose(inv, types, recipe, modifiers).reason);
        assertEquals(160, energy.getEnergyLong());
        assertEquals(1, cycle.getStackInSlot(1).getCount());
    }

    @Test
    public void overclockSourcesFollowSelectedHatchesAndPersistIndividually() {
        var low = hatch("overclock_hatch_mk1");
        var high = hatch("overclock_hatch_mk2");
        var duplicate = hatch("overclock_hatch_mk2");
        var config = MMCEUConfig.current.processing;
        boolean original = config.stackOverclocks;
        try {
            config.stackOverclocks = false;
            inventory();
            var layer = ModifierLedger.Layer.OVERCLOCK;
            assertEquals(1, modifiers.sources(layer).size());
            assertEquals(16, modifiers.sources(layer).get(high.getPos().toLong()).tickEnergy, 0);
            assertEquals(.25, modifiers.resolved().duration, 0);
            assertEquals(1, modifiers.resolved().input(types.ordinalOf(ENERGY)), 0);
            assertEquals(1, modifiers.resolved().output(types.ordinalOf(ENERGY)), 0);
            config.stackOverclocks = true;
            bus.applyOverclocks(modifiers);
            assertEquals(3, modifiers.sources(layer).size());
            assertTrue(modifiers.sources(layer).containsKey(low.getPos().toLong()));
            assertTrue(modifiers.sources(layer).containsKey(duplicate.getPos().toLong()));
            assertEquals(.03125, modifiers.resolved().duration, 0);
            assertEquals(1024, modifiers.resolved().tickEnergy, 0);
            var nbt = new NBTTagCompound();
            modifiers.write(nbt);
            var copy = new ModifierLedger(types.size(), () -> {});
            copy.read(nbt);
            assertEquals(modifiers.sources(layer), copy.sources(layer));
            assertEquals(1024, copy.resolved().tickEnergy, 0);
            assertEquals(.03125, copy.resolved().duration, 0);
            copy.replaceOverclocks(java.util.Collections.singletonMap(0L, ModifierLedger.Factor.overclock(0, 0)));
            assertEquals(0, copy.resolved().duration, 0);
            assertEquals(0, copy.resolved().tickEnergy, 0);
            copy.set(layer, 0, ModifierLedger.Factor.overclock(1, Double.MAX_VALUE));
            assertEquals(Float.MAX_VALUE, copy.resolved().tickEnergy, 0);
        } finally {
            config.stackOverclocks = original;
        }
    }

    @Test
    public void genericItemInputCanRefundTheExactTagActuallyConsumed() {
        var cycle = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatItemStorage.class);
        var tag = new NBTTagCompound();
        tag.setInteger("grade", 3);
        var tagged = new ItemRequirementStack(Items.DIAMOND, 0, tag, 1);
        cycle.setStackInSlot(0, tagged.output(1));
        var inv = inventory();
        var spec = recipe().add(new RecipeRequirement<>(ITEM, INPUT, new ItemRequirementStack(Items.DIAMOND, 0, 1)))
                .add(new RecipeRequirement<>(ITEM, OUTPUT, tagged));
        var exec = solve(inv, spec).execution();
        assertTrue(exec.start());
        assertTrue(cycle.getStackInSlot(0).isEmpty());
        assertTrue(exec.finish(inv));
        assertEquals(tag, cycle.getStackInSlot(0).getTagCompound());
    }

    @Test
    public void perTickIngredientArrayRefundsOnlyItsActualDebit() {
        var cycle = hatch("self_cycle_assembly_hatch").findStorageHandler(FlatItemStorage.class);
        var empty = java.util.Collections.<ItemSpec.Transform>emptyList();
        var child = new ItemRequirementStack(Items.APPLE, 0, 1)
                .withSpec(new ItemSpec(null, 1, 1, 0, 1, null, empty, null, false, false));
        var array = new ItemRequirementStack(java.util.Collections.singletonList(child), 1)
                .withSpec(new ItemSpec(null, 1, 1, 0, 1, null, empty, null, true, false));
        cycle.setStackInSlot(4, new ItemStack(Items.APPLE));
        var inv = inventory();
        var spec = recipe().add(new RecipeRequirement<>(ITEM, INPUT, array, true, 1, "", true, false))
                .add(new RecipeRequirement<>(ITEM, OUTPUT, new ItemRequirementStack(Items.APPLE, 0, 1)));
        var exec = solve(inv, spec).execution();
        assertTrue(exec.start());
        assertEquals(1, cycle.getStackInSlot(4).getCount());
        assertEquals(DiagnosticMetrics.BlockingReason.NONE, RecipeExecutionFixture.tick(exec, inv));
        assertTrue(cycle.getStackInSlot(4).isEmpty());
        assertTrue(RecipeExecutionFixture.reload(exec, types).finish(inv));
        assertEquals(1, cycle.getStackInSlot(4).getCount());
    }
}
