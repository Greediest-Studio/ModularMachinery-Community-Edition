package com.shiver.mmceu.compat.ae2.pattern;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.ae2.MEGridBridge;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.compat.mekanism.FlatGasStorage;
import com.shiver.mmceu.compat.mekanism.GasRequirementStack;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class PatternProviderIsolatedFlowTest {
    private static Gas testGas;

    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
        testGas = GasRegistry.getGas("mmceu_ae2_pattern_gas");
        if (testGas == null) {
            testGas = GasRegistry.register(new Gas("mmceu_ae2_pattern_gas", 0x33AAFF));
        }
    }

    private static HatchRegistry createHatches(ResourceTypeRegistry types) {
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        MekanismCompatPlugin mek = new MekanismCompatPlugin();
        mek.registerResources(types);
        mek.registerHatches(hatches);
        AE2CompatPlugin ae2 = new AE2CompatPlugin(true);
        ae2.registerResources(types);
        ae2.registerHatches(hatches);
        return hatches;
    }

    private static final class MockEndpoint implements MENetworkTransferEndpoint {
        final List<ItemStack> pushedItems = new ArrayList<>();
        final List<FluidStack> pushedFluids = new ArrayList<>();
        final List<GasStack> pushedGases = new ArrayList<>();

        @Override
        public ItemStack pullItem(ItemStack req) {
            return ItemStack.EMPTY;
        }

        @Override
        public int pushItem(ItemStack offer) {
            pushedItems.add(offer.copy());
            return offer.getCount();
        }

        @Override
        public FluidStack pullFluid(FluidStack req) {
            return null;
        }

        @Override
        public int pushFluid(FluidStack offer) {
            pushedFluids.add(offer.copy());
            return offer.amount;
        }

        @Override
        public int pushGas(Object offer) {
            if (offer instanceof GasStack g) {
                pushedGases.add(g.copy());
                return g.amount;
            }
            return 0;
        }
    }

    private static void connectOnline(TileHatchStatic providerTile, MENetworkTransferEndpoint endpoint) {
        MEGridNodeBehavior node = providerTile.behavior(MEGridNodeBehavior.class);
        node.connect(
                new MEGridBridge() {
                    @Override
                    public boolean powered() {
                        return true;
                    }

                    @Override
                    public boolean hasChannels() {
                        return true;
                    }

                    @Override
                    public void notifyPatternsChanged() {}
                },
                endpoint);
    }

    @Test
    public void unpacksItemsFluidsAndGasesPersistsNbtAndFlushesGasResiduals() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        HatchRegistry hatches = createHatches(types);
        HatchSpec spec = hatches.getById("mmceu:me_pattern_provider");
        TileHatchStatic tile = new TileHatchStatic(spec);
        MockEndpoint endpoint = new MockEndpoint();
        connectOnline(tile, endpoint);

        MEPatternProviderBehavior behavior = tile.behavior(MEPatternProviderBehavior.class);
        assertTrue(behavior.setMode(PatternBlockingStateMachine.Mode.ISOLATED));
        behavior.table().setPattern(0, "pattern_item_fluid_gas");

        ItemStack fakeFluidToken = new ItemStack(Items.BUCKET, 2);
        ItemStack fakeGasToken = new ItemStack(Items.GLASS_BOTTLE, 3);
        ItemStack realIron = new ItemStack(Items.IRON_INGOT, 4);

        boolean pushed = PatternProviderTile.unpackAndPush(
                behavior,
                0,
                "pattern_item_fluid_gas",
                Arrays.asList(realIron, fakeFluidToken, fakeGasToken),
                s -> s.getItem() == Items.BUCKET ? new FluidStack(FluidRegistry.WATER, 500 * s.getCount()) : null,
                s -> s.getItem() == Items.GLASS_BOTTLE ? new GasStack(testGas, 250 * s.getCount()) : null);
        assertTrue(pushed);

        assertTrue(behavior.table().isSharedEmpty());
        assertFalse(behavior.table().isSlotEmpty(0));
        assertEquals(4, behavior.table().get(0).itemStorage().countItemMeta(Items.IRON_INGOT, 0));
        assertEquals(1000, behavior.table().get(0).fluidStorage().getTankDirect(0).amount);

        List<FlatGasStorage> gasHandlers = new ArrayList<>();
        behavior.collectIsolatedSlotHandlers(0, MekanismCompatPlugin.GAS, gasHandlers);
        assertEquals(1, gasHandlers.size());
        assertEquals(750L, gasHandlers.get(0).stored(testGas));

        NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
        TileHatchStatic restored = new TileHatchStatic(spec);
        connectOnline(restored, new MockEndpoint());
        restored.readFromNBT(saved);
        List<FlatGasStorage> restoredGas = new ArrayList<>();
        restored.behavior(MEPatternProviderBehavior.class)
                .collectIsolatedSlotHandlers(0, MekanismCompatPlugin.GAS, restoredGas);
        assertEquals(1, restoredGas.size());
        assertEquals(750L, restoredGas.get(0).stored(testGas));

        assertTrue(behavior.flushResidualsToNetwork());
        assertTrue(behavior.table().isEmpty());
        assertEquals(1, endpoint.pushedItems.size());
        assertEquals(1, endpoint.pushedFluids.size());
        assertEquals(1, endpoint.pushedGases.size());
        assertEquals(750, endpoint.pushedGases.get(0).amount);
    }

    @Test
    public void isolatedSlotsNeverMixAcrossPatternsAndBlockingLifecycleUnlocksOnFinish() throws Exception {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        HatchRegistry hatches = createHatches(types);
        TileHatchStatic providerTile = new TileHatchStatic(hatches.getById("mmceu:me_pattern_provider"));
        providerTile.setPos(new net.minecraft.util.math.BlockPos(1, 0, 0));
        TileHatchTickable outBus = new TileHatchTickable(hatches.getById("mmceu:item_output_normal"));
        MockEndpoint endpoint = new MockEndpoint();
        connectOnline(providerTile, endpoint);

        MEPatternProviderBehavior provider = providerTile.behavior(MEPatternProviderBehavior.class);
        assertTrue(provider.setMode(PatternBlockingStateMachine.Mode.ISOLATED));
        provider.table().setPattern(0, "p0");
        provider.table().setPattern(1, "p1");

        ResourceLocation machineId = new ResourceLocation("mmceu", "isolated_mixer");
        CompiledRecipe recipe = new CompiledRecipe.Builder(
                        machineId, new ResourceLocation("mmceu", "mix_iron_gold_gas"))
                .duration(4)
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.FLUID, HatchRole.INPUT, new FluidRequirementStack(FluidRegistry.WATER, 100)))
                .add(new RecipeRequirement<>(
                        MekanismCompatPlugin.GAS, HatchRole.INPUT, new GasRequirementStack(testGas, 50)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.DIAMOND, 0, 1)))
                .build(types::ordinalOf);
        CompiledRecipeBook book = new CompiledRecipeBook(types, machineId, Collections.singletonList(recipe));

        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            StructureBlueprint bp = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .slot(-1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            MachineMeta meta = new MachineMeta(
                    machineId, "machine.mmceu.isolated_mixer", "Isolated Mixer", 0xFFFFFF, Collections.emptyList(), 2);
            MachineDefinition def = new MachineDefinition(meta, bp, f.definition.behavior, f.definition.visual);
            TileController ctrl = new TileController(def, EnumFacing.NORTH, types, new CompiledRecipeDriver(book));
            StructureAccess world = new StructureAccess() {
                @Override
                public boolean isChunkLoaded(int x, int z) {
                    return true;
                }

                @Override
                public IBlockState getBlockState(int x, int y, int z) {
                    return Blocks.STONE.getDefaultState();
                }

                @Override
                public NBTTagCompound getTileNbt(int x, int y, int z) {
                    return null;
                }

                @Override
                public Object getTileEntity(int x, int y, int z) {
                    if (x == 1 && y == 0 && z == 0) {
                        return providerTile;
                    }
                    if (x == -1 && y == 0 && z == 0) {
                        return outBus;
                    }
                    return null;
                }
            };
            ctrl.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) {
                assertTrue(f.validator.tick(world) > 0);
            }

            long routing = ctrl.hatches().routingVersion();
            long occupancy = ctrl.hatches().isolatedVersion();
            assertTrue(provider.pushPattern(
                    0,
                    "p0",
                    Collections.singletonList(new ItemStack(Items.IRON_INGOT, 1)),
                    Collections.singletonList(new FluidStack(FluidRegistry.WATER, 100)),
                    Collections.singletonList(new GasStack(testGas, 50))));
            assertTrue(provider.pushPattern(
                    1,
                    "p1",
                    Collections.singletonList(new ItemStack(Items.GOLD_INGOT, 1)),
                    Collections.emptyList(),
                    Collections.emptyList()));

            assertEquals(routing, ctrl.hatches().routingVersion());
            assertTrue(occupancy < ctrl.hatches().isolatedVersion());
            for (int t = 1; t <= 4; t++) {
                f.scheduler.tick(t);
                f.scheduler.awaitIdle();
            }
            assertEquals(
                    "Isolated slots must never mix materials across slots",
                    0,
                    outBus.findStorageHandler(FlatItemStorage.class).countItemMeta(Items.DIAMOND, 0));

            assertTrue(provider.flushResidualsToNetwork());
            assertTrue(provider.pushPattern(
                    0,
                    "p0",
                    Arrays.asList(new ItemStack(Items.IRON_INGOT, 1), new ItemStack(Items.GOLD_INGOT, 1)),
                    Collections.singletonList(new FluidStack(FluidRegistry.WATER, 100)),
                    Collections.singletonList(new GasStack(testGas, 50))));

            assertEquals(routing, ctrl.hatches().routingVersion());
            f.scheduler.tick(5);
            f.scheduler.awaitIdle();
            f.scheduler.tick(6);
            f.scheduler.awaitIdle();
            assertTrue(
                    "Controller should have started recipe from slot 0",
                    ctrl.slots().get(0).active());
            NBTTagCompound savedSlot = ctrl.writeToNBT(new NBTTagCompound())
                    .getTagList("Slots", 10)
                    .getCompoundTagAt(0);
            assertEquals(providerTile.getPos().toLong(), savedSlot.getLong("ProviderPos"));
            assertTrue(savedSlot.hasKey("ProviderSlot"));
            assertEquals(0, savedSlot.getInteger("ProviderSlot"));
            NBTTagCompound controllerSave = ctrl.writeToNBT(new NBTTagCompound());
            NBTTagCompound providerSave = providerTile.writeToNBT(new NBTTagCompound());
            ctrl.detach();
            providerTile.readFromNBT(providerSave);
            ctrl = new TileController(def, EnumFacing.NORTH, types, new CompiledRecipeDriver(book));
            ctrl.readFromNBT(controllerSave);
            ctrl.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) assertTrue(f.validator.tick(world) > 0);
            assertTrue(
                    "Slot 0 must be marked running in PatternBlockingStateMachine",
                    provider.state().running(0));
            assertFalse(
                    "Slot 0 must reject a second push while recipe is still running",
                    provider.pushPattern(
                            0,
                            "p0",
                            Arrays.asList(new ItemStack(Items.IRON_INGOT, 1), new ItemStack(Items.GOLD_INGOT, 1)),
                            Collections.singletonList(new FluidStack(FluidRegistry.WATER, 100)),
                            Collections.singletonList(new GasStack(testGas, 50))));
            assertTrue(
                    "Slot 1 must still accept independent push in ISOLATED mode",
                    provider.pushPattern(
                            1,
                            "p1",
                            Arrays.asList(new ItemStack(Items.IRON_INGOT, 1), new ItemStack(Items.GOLD_INGOT, 1)),
                            Collections.singletonList(new FluidStack(FluidRegistry.WATER, 100)),
                            Collections.singletonList(new GasStack(testGas, 50))));

            for (int t = 7; t <= 16; t++) {
                f.scheduler.tick(t);
                f.scheduler.awaitIdle();
            }
            assertEquals(2, outBus.findStorageHandler(FlatItemStorage.class).countItemMeta(Items.DIAMOND, 0));
            assertFalse(
                    "Slot 0 must unlock after recipe finishes", provider.state().running(0));
            assertFalse(
                    "Slot 1 must unlock after recipe finishes", provider.state().running(1));
            assertTrue(
                    "Slot 0 can accept new pattern push after finishing",
                    provider.pushPattern(
                            0,
                            "p0",
                            Collections.singletonList(new ItemStack(Items.IRON_INGOT, 1)),
                            Collections.emptyList(),
                            Collections.emptyList()));
            ctrl.detach();
        }
    }

    @Test
    public void drainedProviderKeepsCraftingLockAcrossLoadUntilExplicitReturn() {
        HatchSpec spec = createHatches(new ResourceTypeRegistry()).getById("mmceu:me_pattern_provider");
        TileHatchStatic tile = new TileHatchStatic(spec);
        connectOnline(tile, new MockEndpoint());
        MEPatternProviderBehavior provider = tile.behavior(MEPatternProviderBehavior.class);
        assertTrue(provider.setMode(PatternBlockingStateMachine.Mode.CRAFTING_LOCK));
        provider.table().setPattern(0, "iron");
        assertTrue(provider.pushPattern(
                0, "iron", Collections.singletonList(new ItemStack(Items.IRON_INGOT)), Collections.emptyList()));
        assertEquals(
                1, provider.table().existingItems().extractItem(0, 1, false).getCount());
        assertTrue(provider.table().isEmpty());
        provider.onControllerIdle();
        TileHatchStatic restored = new TileHatchStatic(spec);
        connectOnline(restored, new MockEndpoint());
        restored.readFromNBT(tile.writeToNBT(new NBTTagCompound()));
        MEPatternProviderBehavior loaded = restored.behavior(MEPatternProviderBehavior.class);
        assertTrue(loaded.state().busy());
        assertFalse(loaded.state().canAcceptPush(0, "iron", true, true));
        assertTrue(loaded.flushResidualsToNetwork());
        assertTrue(loaded.state().canAcceptPush(0, "iron", true, true));
    }
}
