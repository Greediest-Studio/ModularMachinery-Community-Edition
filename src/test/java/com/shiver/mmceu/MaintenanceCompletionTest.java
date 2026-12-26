package com.shiver.mmceu;

import static org.junit.Assert.*;

import cofh.redstoneflux.api.IEnergyReceiver;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.api.nbt.NBTPatternString;
import com.shiver.mmceu.api.nbt.NbtMatcher;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.client.renderer.geo.GeoModelRegistry;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.crafttweaker.CraftTweakerDriver;
import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.compat.crafttweaker.GeckoModelEventBridge;
import com.shiver.mmceu.compat.crafttweaker.builder.MachineBuilder;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder;
import com.shiver.mmceu.compat.crafttweaker.builder.ScriptBuilders;
import com.shiver.mmceu.compat.crafttweaker.builder.StatedMachineComponentBuilder;
import com.shiver.mmceu.compat.crafttweaker.controller.MachineController;
import com.shiver.mmceu.compat.crafttweaker.event.ControllerModelAnimationEvent;
import com.shiver.mmceu.compat.crafttweaker.event.ControllerModelGetEvent;
import com.shiver.mmceu.compat.fluxnetworks.FluxNetworksCompatPlugin;
import com.shiver.mmceu.compat.magic.ThaumcraftPlugin;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.compat.rf.RFCompatPlugin;
import com.shiver.mmceu.core.block.BlockStatedComponent;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.core.registry.RegistrySnapshotCompiler;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.behavior.AutoIOBehavior;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemLedger;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;
import com.shiver.mmceu.recipe.adapter.AdapterBinding;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.adapter.AdapterRuleSpec;
import com.shiver.mmceu.recipe.loader.AdapterBindingIR;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.MachineDefinitionIR;
import com.shiver.mmceu.recipe.loader.RecipeDefinitionIR;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.energy.CapabilityEnergy;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import org.junit.BeforeClass;
import org.junit.Test;
import sonar.fluxnetworks.api.energy.ITileEnergyHandler;
import sonar.fluxnetworks.common.handler.TileEntityHandler;

public class MaintenanceCompletionTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    @Test
    public void task2NoGtceuOrLumenizedResidualsInBuildLibsOrLang() throws Exception {
        String gradle = new String(Files.readAllBytes(Paths.get("build.gradle.kts")), StandardCharsets.UTF_8);
        assertFalse(
                "build.gradle.kts must not depend on gregtech",
                gradle.toLowerCase().contains("gregtech-ce-unofficial"));
        assertFalse(
                "build.gradle.kts must not depend on lumenized",
                gradle.toLowerCase().contains("lumenized"));
        assertFalse(
                "libs/lumenized-1.0.3-dev.jar must be deleted",
                Files.exists(Paths.get("libs/lumenized-1.0.3-dev.jar")));

        for (String lang : Arrays.asList("en_US.lang", "zh_CN.lang")) {
            String text = new String(
                    Files.readAllBytes(Paths.get("src/main/resources/assets/mmceu/lang/" + lang)),
                    StandardCharsets.UTF_8);
            assertFalse(
                    lang + " must not contain obsolete tooltip.energyhatch.gregtech keys",
                    text.contains("tooltip.energyhatch.gregtech."));
        }
        assertThrows(NoSuchFieldException.class, () -> MMCEUConfig.ClientConfig.class.getField("bloom"));
        assertThrows(NoSuchFieldException.class, () -> MMCEUConfig.class.getField("compat"));
    }

    private static MachineDefinitionIR dummyMachine(String id) {
        ResourceLocation rl = NamespaceAliases.parse(id);
        MachineMeta meta = new MachineMeta(
                rl, "machine." + rl.getPath(), rl.getPath(), 0xFFFFFF, Collections.emptyList(), 1, false);
        StructureBlueprint bp = StructureBlueprint.builder()
                .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                .build();
        return new MachineDefinitionIR(
                "test",
                meta,
                bp,
                new MachineBehaviorSpec(1, MachineBehaviorSpec.FailurePolicy.STILL, Collections.emptyList(), false),
                new MachineVisualSpec(null, false, null, 0xFFFFFF));
    }

    @Test
    public void task4MachineToMachineChainedAdaptersAndCycleDiagnostics() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        AdapterRegistry adapters = new AdapterRegistry();

        RecipeDefinitionIR baseRecipe = new RecipeDefinitionIR(
                "ct",
                "base_smelt",
                "machine_a",
                100,
                5,
                4,
                ~0,
                Arrays.asList(
                        new RecipeRequirement<>(
                                BuiltinResources.ITEM,
                                HatchRole.INPUT,
                                new ItemRequirementStack(Items.IRON_INGOT, 0, 2)),
                        new RecipeRequirement<>(
                                BuiltinResources.ITEM,
                                HatchRole.OUTPUT,
                                new ItemRequirementStack(Items.GOLD_INGOT, 0, 1))),
                Collections.emptyList(),
                Collections.emptyList(),
                false,
                false,
                "smelting");

        DefinitionIRBundle chain = new DefinitionIRBundle.Builder()
                .add(dummyMachine("machine_a"))
                .add(dummyMachine("machine_b"))
                .add(dummyMachine("machine_c"))
                .add(baseRecipe)
                .add(new AdapterBindingIR(
                        "ct",
                        AdapterBinding.builder("machine_b", "modularmachinery:machine_a")
                                .global(AdapterRuleSpec.builder()
                                        .scaleDuration(0.5)
                                        .build())
                                .build()))
                .add(new AdapterBindingIR(
                        "ct",
                        AdapterBinding.builder("machine_c", "modularmagic:machine_b")
                                .global(AdapterRuleSpec.builder()
                                        .scaleDuration(0.5)
                                        .priority(10)
                                        .build())
                                .build()))
                .build();

        RegistrySnapshot snap = new RegistrySnapshotCompiler(types, adapters, 2).compile(chain);
        assertTrue("Expected valid chained adapter snapshot: " + snap.report.diagnostics, snap.report.valid());
        assertEquals(1, snap.books.get(NamespaceAliases.parse("machine_a")).size());
        assertEquals(1, snap.books.get(NamespaceAliases.parse("machine_b")).size());
        assertEquals(1, snap.books.get(NamespaceAliases.parse("machine_c")).size());
        assertEquals(50, snap.books.get(NamespaceAliases.parse("machine_b")).at(0).durationTicks);
        CompiledRecipe cRecipe =
                snap.books.get(NamespaceAliases.parse("machine_c")).at(0);
        assertEquals(25, cRecipe.durationTicks);
        assertEquals(10, cRecipe.priority);
        assertEquals(4, cRecipe.maxParallel);

        DefinitionIRBundle cyclic = new DefinitionIRBundle.Builder()
                .add(dummyMachine("cyc_x"))
                .add(dummyMachine("cyc_y"))
                .add(dummyMachine("cyc_z"))
                .add(new AdapterBindingIR(
                        "ct", AdapterBinding.builder("cyc_x", "cyc_y").build()))
                .add(new AdapterBindingIR(
                        "ct", AdapterBinding.builder("cyc_y", "cyc_x").build()))
                .add(new AdapterBindingIR(
                        "ct", AdapterBinding.builder("cyc_z", "cyc_z").build()))
                .build();
        RegistrySnapshot badSnap = new RegistrySnapshotCompiler(types, adapters, 2).compile(cyclic);
        assertFalse("Cyclic adapters must produce invalid report", badSnap.report.valid());
        assertTrue(
                "Expected cycle diagnostics, got: " + badSnap.report.diagnostics,
                badSnap.report.diagnostics.stream()
                        .anyMatch(d -> d.message.toLowerCase().contains("cyclic")));
    }

    @SuppressWarnings("unchecked")
    private static <T> Capability<T> capToken(Class<T> type) throws Exception {
        Constructor<?> ctor = Capability.class.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        return (Capability<T>) ctor.newInstance(type.getName(), null, null);
    }

    private static final class MockRfReceiver extends TileEntity implements IEnergyReceiver {
        int stored;

        @Override
        public int receiveEnergy(EnumFacing from, int maxReceive, boolean simulate) {
            int accepted = Math.min(1000 - stored, maxReceive);
            if (!simulate) {
                stored += accepted;
            }
            return accepted;
        }

        @Override
        public int getEnergyStored(EnumFacing from) {
            return stored;
        }

        @Override
        public int getMaxEnergyStored(EnumFacing from) {
            return 1000;
        }

        @Override
        public boolean canConnectEnergy(EnumFacing from) {
            return true;
        }
    }

    @Test
    public void task5StandardInputGroupBehaviorAndOutputAutoPushZeroOverheadWhenEmpty() throws Exception {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        MekanismCompatPlugin mek = new MekanismCompatPlugin();
        mek.registerResources(types);
        mek.registerHatches(hatches);
        AE2CompatPlugin ae2 = new AE2CompatPlugin(true);
        ae2.registerResources(types);
        ae2.registerHatches(hatches);
        ThaumcraftPlugin tc = new ThaumcraftPlugin();
        tc.registerResources(types);
        tc.registerHatches(hatches);

        for (String id : Arrays.asList(
                "mmceu:item_input_normal",
                "mmceu:fluid_input_normal",
                "mmceu:me_item_input",
                "mmceu:me_fluid_input",
                "mmceu:me_gas_input",
                "mmceu:aspect_input")) {
            HatchSpec spec = hatches.getById(id);
            assertNotNull("Missing hatch " + id, spec);
            TileHatch tile = spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
            GroupInputBehavior group = tile.behavior(GroupInputBehavior.class);
            assertNotNull("Input hatch must support GroupInputBehavior: " + id, group);
            assertEquals(0, group.groupId());
            group.setGroupId(3);
            assertEquals(3, group.groupId());
        }

        Capability<IItemHandler> oldItemCap = CapabilityItemHandler.ITEM_HANDLER_CAPABILITY;
        Capability<IEnergyStorage> oldEnergyCap = CapabilityEnergy.ENERGY;
        boolean prevPush = MMCEUConfig.current.server.outputHatchAutoPush;
        int prevItemInterval = MMCEUConfig.current.server.itemOutputPushInterval;
        int prevEnergyInterval = MMCEUConfig.current.server.energyOutputPushInterval;
        try {
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = capToken(IItemHandler.class);
            CapabilityEnergy.ENERGY = capToken(IEnergyStorage.class);
            MMCEUConfig.current.server.outputHatchAutoPush = true;
            MMCEUConfig.current.server.itemOutputPushInterval = 5;
            MMCEUConfig.current.server.energyOutputPushInterval = 1;
            AutoIOBehavior.registerFallbackEnergyPushHook(RFCompatPlugin.RF_PUSH_HOOK);
            AutoIOBehavior.registerEnergyPushHook(FluxNetworksCompatPlugin.FLUX_PUSH_HOOK);

            AtomicInteger itemNeighborScans = new AtomicInteger();
            TileHatchStatic neighborChest = new TileHatchStatic(HatchSpec.builder("adjacent_chest")
                    .role(HatchRole.INPUT)
                    .behavior(com.shiver.mmceu.hatch.behavior.StorageBehaviors.items(9, 64))
                    .build());
            long[] tick = {0};
            TileHatchTickable itemOut = new TileHatchTickable(hatches.getById("mmceu:item_output_normal")) {
                @Override
                public long currentTick() {
                    return tick[0];
                }

                @Override
                public ICapabilityProvider neighbor(EnumFacing side) {
                    itemNeighborScans.incrementAndGet();
                    return side == EnumFacing.EAST ? neighborChest : null;
                }
            };
            tick[0] = 5;
            itemOut.update();
            tick[0] = 10;
            itemOut.update();
            assertEquals("Empty output hatch must never scan neighbors", 0, itemNeighborScans.get());

            itemOut.findStorageHandler(FlatItemStorage.class).insertItem(0, new ItemStack(Items.IRON_INGOT, 8), false);
            tick[0] = 15;
            itemOut.update();
            assertEquals(
                    8, neighborChest.findStorageHandler(FlatItemStorage.class).countItemMeta(Items.IRON_INGOT, 0));

            MMCEUConfig.current.server.outputHatchAutoPush = false;
            itemOut.findStorageHandler(FlatItemStorage.class).insertItem(0, new ItemStack(Items.GOLD_INGOT, 4), false);
            tick[0] = 20;
            itemOut.update();
            assertEquals(
                    0, neighborChest.findStorageHandler(FlatItemStorage.class).countItemMeta(Items.GOLD_INGOT, 0));
            MMCEUConfig.current.server.outputHatchAutoPush = true;

            AtomicInteger energyNeighborScans = new AtomicInteger();
            MockRfReceiver rfReceiver = new MockRfReceiver();
            TileHatchTickable energyOut = new TileHatchTickable(hatches.getById("mmceu:energy_output_normal")) {
                @Override
                public long currentTick() {
                    return tick[0];
                }

                @Override
                public ICapabilityProvider neighbor(EnumFacing side) {
                    energyNeighborScans.incrementAndGet();
                    return side == EnumFacing.UP ? rfReceiver : null;
                }
            };
            tick[0] = 1;
            energyOut.update();
            assertEquals("Empty energy output hatch must never scan neighbors", 0, energyNeighborScans.get());

            energyOut.findStorageHandler(LongEnergyStorage.class).setEnergyLong(500);
            tick[0] = 2;
            energyOut.update();
            assertEquals(500, rfReceiver.stored);
            assertEquals(
                    0L, energyOut.findStorageHandler(LongEnergyStorage.class).getEnergyLong());

            long[] fluxReceived = {0};
            TileEntity fluxSink = new TileEntity() {
                @Override
                public <T> T getCapability(Capability<T> capability, EnumFacing side) {
                    if (capability == CapabilityEnergy.ENERGY) {
                        return CapabilityEnergy.ENERGY.cast(
                                new net.minecraftforge.energy.EnergyStorage(Integer.MAX_VALUE));
                    }
                    return super.getCapability(capability, side);
                }
            };
            ITileEnergyHandler mockFluxHandler = new ITileEnergyHandler() {
                @Override
                public boolean hasCapability(TileEntity t, EnumFacing side) {
                    return t == fluxSink;
                }

                @Override
                public boolean canAddEnergy(TileEntity t, EnumFacing side) {
                    return t == fluxSink;
                }

                @Override
                public boolean canRemoveEnergy(TileEntity t, EnumFacing side) {
                    return false;
                }

                @Override
                public long addEnergy(long amount, TileEntity t, EnumFacing side, boolean simulate) {
                    if (!simulate) {
                        fluxReceived[0] += amount;
                    }
                    return amount;
                }

                @Override
                public long removeEnergy(long amount, TileEntity t, EnumFacing side) {
                    return 0;
                }
            };
            TileEntityHandler.tileEnergyHandlers.add(mockFluxHandler);
            try {
                HatchSpec highCapacity = HatchSpec.builder("flux_output")
                        .role(HatchRole.OUTPUT)
                        .tier(HatchTier.ULTIMATE)
                        .resource(BuiltinResources.ENERGY)
                        .guiSchema(HatchGuiSchema.energyBar())
                        .behavior(StorageBehaviors.energy(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE))
                        .behavior(AutoIOBehavior.configuredEnergyPush())
                        .build();
                TileHatchTickable fluxEnergyOut = new TileHatchTickable(highCapacity) {
                    @Override
                    public long currentTick() {
                        return 1;
                    }

                    @Override
                    public ICapabilityProvider neighbor(EnumFacing side) {
                        return side == EnumFacing.NORTH ? fluxSink : null;
                    }
                };
                long amount = (long) Integer.MAX_VALUE + 100_000;
                fluxEnergyOut.findStorageHandler(LongEnergyStorage.class).setEnergyLong(amount);
                fluxEnergyOut.update();
                assertEquals(amount, fluxReceived[0]);
                HatchSpec limited = HatchSpec.builder("limited")
                        .role(HatchRole.OUTPUT)
                        .tier(HatchTier.ULTIMATE)
                        .resource(BuiltinResources.ENERGY)
                        .guiSchema(HatchGuiSchema.energyBar())
                        .behavior(StorageBehaviors.energy(1000, 1000, 100))
                        .behavior(AutoIOBehavior.configuredEnergyPush())
                        .build();
                AtomicInteger feLookups = new AtomicInteger(), fallback = new AtomicInteger();
                TileEntity sink = new TileEntity() {
                    @Override
                    public <T> T getCapability(Capability<T> capability, EnumFacing side) {
                        if (capability != CapabilityEnergy.ENERGY) {
                            return null;
                        }
                        feLookups.incrementAndGet();
                        return CapabilityEnergy.ENERGY.cast(new net.minecraftforge.energy.EnergyStorage(35));
                    }
                };
                AutoIOBehavior.EnergyPushHook partial = (local, neighbor, side) ->
                        neighbor == sink && side == EnumFacing.UP ? local.extractEnergyLong(40, false) : 0;
                AutoIOBehavior.EnergyPushHook rf = (local, neighbor, side) -> {
                    fallback.incrementAndGet();
                    return local.extractEnergyLong(100, false);
                };
                AutoIOBehavior.registerEnergyPushHook(partial);
                AutoIOBehavior.registerFallbackEnergyPushHook(rf);
                try {
                    TileHatchTickable push = new TileHatchTickable(limited) {
                        @Override
                        public long currentTick() {
                            return 1;
                        }

                        @Override
                        public ICapabilityProvider neighbor(EnumFacing side) {
                            return sink;
                        }
                    };
                    LongEnergyStorage local = push.findStorageHandler(LongEnergyStorage.class);
                    local.setEnergyLong(600);
                    push.update();
                    assertEquals(500, local.getEnergyLong());
                    assertEquals(100, local.maxExtractLong());
                    assertEquals(2, feLookups.get());
                    assertEquals(0, fallback.get());
                } finally {
                    AutoIOBehavior.unregisterEnergyPushHook(partial);
                    AutoIOBehavior.unregisterEnergyPushHook(rf);
                }
                assertEquals(
                        0L,
                        fluxEnergyOut
                                .findStorageHandler(LongEnergyStorage.class)
                                .getEnergyLong());
            } finally {
                TileEntityHandler.tileEnergyHandlers.remove(mockFluxHandler);
            }
        } finally {
            AutoIOBehavior.unregisterEnergyPushHook(RFCompatPlugin.RF_PUSH_HOOK);
            AutoIOBehavior.unregisterEnergyPushHook(FluxNetworksCompatPlugin.FLUX_PUSH_HOOK);
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = oldItemCap;
            CapabilityEnergy.ENERGY = oldEnergyCap;
            MMCEUConfig.current.server.outputHatchAutoPush = prevPush;
            MMCEUConfig.current.server.itemOutputPushInterval = prevItemInterval;
            MMCEUConfig.current.server.energyOutputPushInterval = prevEnergyInterval;
        }
    }

    @Test
    public void statedComponentsFollowSleepingRecipePauseAndBreakWithoutPolling() throws Exception {
        BlockStatedComponent block = new BlockStatedComponent(new ResourceLocation("mmceu:test_rotor"), false);
        IBlockState idle = block.getDefaultState(), running = block.getStateFromMeta(1);
        BlockMatcher rotor = BlockMatcher.of(idle);
        assertNull(rotor.match(running, null));
        assertNull(BlockMatcher.of(running).match(idle, null));
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            IBlockState casingState = new com.shiver.mmceu.core.block.BlockCasing().getDefaultState();
            StructureBlueprint blueprint = StructureBlueprint.builder()
                    .place(1, 0, 0, rotor)
                    .place(2, 0, 0, BlockMatcher.of(casingState))
                    .dynamic(DynamicPatternSpec.builder("rotors")
                            .start(3, 0, 0)
                            .step(1, 0, 0)
                            .repeats(1, 2)
                            .place(0, 0, 0, rotor)
                            .build())
                    .build();
            MachineDefinition def =
                    new MachineDefinition(f.definition.meta, blueprint, f.definition.behavior, f.definition.visual);
            ControllerFixture.Driver driver = new ControllerFixture.Driver();
            driver.automatic = true;
            TileController tile = new TileController(def, EnumFacing.NORTH, f.types, driver);
            IBlockState[] states = {idle, idle, casingState, idle, idle};
            AtomicInteger reads = new AtomicInteger();
            com.shiver.mmceu.core.block.TileCasing casing = new com.shiver.mmceu.core.block.TileCasing();
            StructureAccess world = new StructureAccess() {
                public boolean isChunkLoaded(int x, int z) {
                    return true;
                }

                public IBlockState getBlockState(int x, int y, int z) {
                    reads.incrementAndGet();
                    return states[x];
                }

                public NBTTagCompound getTileNbt(int x, int y, int z) {
                    return null;
                }

                public Object getTileEntity(int x, int y, int z) {
                    return x == 2 ? casing : null;
                }

                public void setComponentState(int x, int y, int z, IBlockState state) {
                    states[x] = state;
                }
            };
            tile.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) {
                assertTrue(f.validator.tick(world) > 0);
            }
            reads.set(0);
            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            assertEquals(3, reads.get());
            for (int x : new int[] {1, 3, 4}) {
                assertSame(running, states[x]);
                f.validator.onBlockChanged(world, x, 0, 0);
            }
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            int before = reads.get();
            f.scheduler.tick(3);
            assertEquals(before, reads.get());
            tile.setDisabled(true);
            assertSame(idle, states[3]);
            tile.setDisabled(false);
            assertSame(running, states[4]);
            f.validator.onChunkUnload(0, 0);
            assertSame(idle, states[4]);
            f.validator.onChunkLoad(world, 0, 0);
            assertSame(running, states[4]);
            states[2] = Blocks.AIR.getDefaultState();
            f.validator.onBlockChanged(world, 2, 0, 0);
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            for (int x : new int[] {1, 3, 4}) {
                assertSame(idle, states[x]);
            }
            states[2] = casingState;
            f.validator.requestRefresh(tile.structure(), true);
            while (f.index.pendingCount() > 0) {
                assertTrue(f.validator.tick(world) > 0);
            }
            f.scheduler.tick(4);
            f.scheduler.awaitIdle();
            f.scheduler.tick(5);
            assertSame(running, states[1]);
            assertEquals(def.visual.displayColor, casing.machineColor());
            java.lang.reflect.Method unbind = TileController.class.getDeclaredMethod("unbindBlueprint");
            unbind.setAccessible(true);
            unbind.invoke(tile);
            for (int x : new int[] {1, 3, 4}) {
                assertSame(idle, states[x]);
            }
            assertEquals(com.shiver.mmceu.core.block.TileCasing.UNDYED, casing.machineColor());
        }
    }

    @Test
    public void task6AllSixCtAndRuntimeGapsWired() throws Exception {
        CraftTweakerIRBridge.GLOBAL.clearForReload();
        StatedMachineComponentBuilder.newBuilder("custom_test_rotor")
                .setColoured(true)
                .build();
        BlockStatedComponent rotor =
                ModContent.STATED_COMPONENT_MAP.get(new ResourceLocation("mmceu", "custom_test_rotor"));
        assertNotNull(rotor);
        assertTrue(rotor.isColourable());
        assertEquals(
                BlockStatedComponent.WorkingState.IDLE,
                rotor.getDefaultState().getValue(BlockStatedComponent.WORKING_STATE));

        int before = ModContent.DEDICATED_CONTROLLERS.size();
        MachineBuilder.registerMachine("ct_only_press_test", "CT Press", true, false);
        MachineBuilder press = MachineBuilder.getBuilder("ct_only_press_test")
                .setHasFactory(true)
                .setFactoryOnly(true)
                .setInternalParallelism(3)
                .setMaxParallelism(18);
        press.getBlockArrayBuilder().addBlock(1, 0, 0, "minecraft:stone");
        assertEquals(3, press.definition().behavior.internalParallelism);
        assertEquals(18, press.definition().behavior.maxParallelism);
        assertThrows(
                IllegalArgumentException.class,
                () -> MachineBuilder.registerMachine("ct_only_press_test", "Duplicate"));
        assertEquals(before, ModContent.DEDICATED_CONTROLLERS.size());
        ScriptBuilders.syncPreInitBlocks();
        assertEquals(before + 1, ModContent.DEDICATED_CONTROLLERS.size());
        assertNull(ModContent.DEDICATED_CONTROLLER_MAP.get(
                new ResourceLocation("mmceu", "ct_only_press_test_controller")));
        assertNotNull(ModContent.DEDICATED_CONTROLLER_MAP.get(
                new ResourceLocation("mmceu", "ct_only_press_test_factory_controller")));
        assertTrue(ModContent.CONTROLLER.isOpaqueCube(ModContent.CONTROLLER.getDefaultState()));

        GeckoModelEventBridge.install();
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        ResourceLocation modelMachineId = new ResourceLocation("mmceu", "geo_event_machine");
        CompiledRecipeBook emptyBook = new CompiledRecipeBook(types, modelMachineId, Collections.emptyList());
        MachineMeta geoMeta =
                new MachineMeta(modelMachineId, "m.geo", "Geo", 0xFFFFFF, Collections.emptyList(), 1, false);
        AxisAlignedBB customBox = new AxisAlignedBB(0.1, 0.0, 0.1, 0.9, 1.5, 0.9);
        MachineDefinition geoDef = new MachineDefinition(
                geoMeta,
                StructureBlueprint.builder()
                        .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                        .build(),
                new MachineBehaviorSpec(1, MachineBehaviorSpec.FailurePolicy.STILL, Collections.emptyList(), false),
                new MachineVisualSpec(new ResourceLocation("mmceu", "default_geo"), false, customBox, 0xFFFFFF));

        CraftTweakerDriver ctDriver = CraftTweakerIRBridge.GLOBAL.driver(emptyBook);
        TileController geoTile = new TileController(geoDef, EnumFacing.NORTH, types, ctDriver);
        assertEquals(new ResourceLocation("mmceu", "default_geo"), GeoModelRegistry.resolveModelId(geoTile));
        CraftTweakerIRBridge.GLOBAL.onMachine(
                modelMachineId.toString(), ControllerModelGetEvent.class, e -> e.setModelName("override_geo_model"));
        assertEquals(new ResourceLocation("mmceu", "override_geo_model"), GeoModelRegistry.resolveModelId(geoTile));
        CraftTweakerIRBridge.GLOBAL.onMachine(modelMachineId.toString(), ControllerModelAnimationEvent.class, e -> {
            e.setAnimation("custom_spin", true);
            e.setPlayState(0);
        });
        MachineController mc = ctDriver.controller();
        assertEquals(1, geoTile.slots().size());
        mc.setExtraThreadCount(2);
        assertEquals(1, geoTile.slots().size());
        assertEquals(0, mc.getExtraThreadCount());
        NBTTagCompound savedCtrl = geoTile.writeToNBT(new NBTTagCompound());
        CraftTweakerDriver ctDriver2 = CraftTweakerIRBridge.GLOBAL.driver(emptyBook);
        TileController restoredCtrl = new TileController(geoDef, EnumFacing.NORTH, types, ctDriver2);
        restoredCtrl.readFromNBT(savedCtrl);
        assertEquals(1, restoredCtrl.slots().size());
        assertEquals(0, ctDriver2.controller().getExtraThreadCount());
        ctDriver2.controller().setExtraThreadCount(0);
        assertEquals(1, restoredCtrl.slots().size());

        BlockController blockCtrl = new BlockController(geoDef, types, () -> new CompiledRecipeDriver(emptyBook));
        assertEquals(customBox, BlockController.resolveBoundingBox(geoTile, BlockController.FULL_BLOCK_AABB));
        assertFalse(blockCtrl.isOpaqueCube(blockCtrl.getDefaultState()));
        assertFalse(blockCtrl.isFullCube(blockCtrl.getDefaultState()));
        assertTrue(blockCtrl.canConnectRedstone(blockCtrl.getDefaultState(), null, null, EnumFacing.NORTH));
        assertTrue(blockCtrl.hasComparatorInputOverride(blockCtrl.getDefaultState()));
        assertEquals(
                "Unformed controller must output 0 comparator signal",
                0,
                BlockController.computeComparatorSignal(geoTile));

        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            MachineMeta bpMeta = new MachineMeta(
                    new ResourceLocation("mmceu", "bp_required"),
                    "m.bp",
                    "BP",
                    0xFFFFFF,
                    Collections.emptyList(),
                    1,
                    true);
            MachineDefinition bpDef =
                    new MachineDefinition(bpMeta, f.definition.blueprint, f.definition.behavior, f.definition.visual);
            TileController genericTile =
                    new TileController(bpDef, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            genericTile.attach(f.scheduler, f.index, f);
            f.validator.tick(f);
            assertEquals(StructureState.UNFORMED, genericTile.structure().structureState());
            ItemStack matchingBp = new ItemStack(Items.PAPER);
            NBTTagCompound bpTag = new NBTTagCompound();
            bpTag.setString("dynamicmachine", "mmceu:bp_required");
            matchingBp.setTagCompound(bpTag);
            genericTile.setBlueprintStack(matchingBp);
            f.validator.requestRefresh(genericTile.structure(), false);
            while (f.index.pendingCount() > 0 && genericTile.structure().structureState() != StructureState.FORMED) {
                f.validator.tick(f);
            }
            assertEquals(StructureState.FORMED, genericTile.structure().structureState());
            assertEquals(
                    "Formed idle controller must output 1 comparator signal",
                    1,
                    BlockController.computeComparatorSignal(genericTile));
            genericTile.detach();
        }

        for (MachineBehaviorSpec.FailurePolicy policy : MachineBehaviorSpec.FailurePolicy.values()) {
            try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
                ResourceLocation mid =
                        new ResourceLocation("mmceu", "fp_" + policy.name().toLowerCase());
                CompiledRecipe perTickRecipe = new CompiledRecipe.Builder(
                                mid,
                                new ResourceLocation(
                                        "mmceu", "r_" + policy.name().toLowerCase()))
                        .duration(10)
                        .add(new RecipeRequirement<>(
                                BuiltinResources.ENERGY,
                                HatchRole.INPUT,
                                new EnergyRequirementStack(10, true),
                                true,
                                1f,
                                "",
                                true,
                                false))
                        .build(f.types::ordinalOf);
                CompiledRecipeBook book =
                        new CompiledRecipeBook(f.types, mid, Collections.singletonList(perTickRecipe));
                MachineMeta meta = new MachineMeta(mid, "m.fp", "FP", 0xFFFFFF, Collections.emptyList(), 1, false);
                MachineBehaviorSpec behavior = new MachineBehaviorSpec(1, policy, Collections.emptyList(), false);
                MachineDefinition def =
                        new MachineDefinition(meta, f.definition.blueprint, behavior, f.definition.visual);
                TileController ctrl =
                        new TileController(def, EnumFacing.NORTH, f.types, new CompiledRecipeDriver(book));
                ctrl.attach(f.scheduler, f.index, f);
                f.hatches[0].storage.getEnergy().setEnergyLong(30);
                f.form();
                for (int t = 1; t <= 5; t++) {
                    f.scheduler.tick(t);
                    f.scheduler.awaitIdle();
                }
                assertEquals(3L, ctrl.slots().get(0).elapsedTicks());
                assertTrue(
                        "Running controller comparator should be > 1",
                        BlockController.computeComparatorSignal(ctrl) > 1);
                f.scheduler.tick(6);
                f.scheduler.awaitIdle();
                long afterStall = ctrl.slots().get(0).elapsedTicks();
                if (policy == MachineBehaviorSpec.FailurePolicy.STILL) {
                    assertEquals(3L, afterStall);
                } else if (policy == MachineBehaviorSpec.FailurePolicy.RESET) {
                    assertEquals(0L, afterStall);
                } else if (policy == MachineBehaviorSpec.FailurePolicy.DECREASE) {
                    assertEquals(2L, afterStall);
                }
                ctrl.detach();
            }
        }
        CraftTweakerIRBridge.GLOBAL.clearForReload();
    }

    @Test
    public void task7AdvancedNbtMatcherAndCumulativeFuelWithParallelAndRollback() {
        NBTTagCompound actual = new NBTTagCompound();
        actual.setInteger("tier", 3);
        actual.setDouble("temp", 1250.5);
        actual.setString("label", "Super_Alloy_MK3");
        actual.setString("extraUncheckedKey", "ignoredBySubset");
        NBTTagList actualList = new NBTTagList();
        actualList.appendTag(new NBTTagString("alpha"));
        actualList.appendTag(new NBTTagString("beta_2"));
        actual.setTag("tags", actualList);

        NBTTagCompound expected = new NBTTagCompound();
        expected.setString("tier", ">=3");
        expected.setString("temp", "<1300.0");
        expected.setTag("label", new NBTPatternString("^super_.*_mk[1-3]$"));
        NBTTagList expList = new NBTTagList();
        expList.appendTag(new NBTPatternString("^beta_\\d+$"));
        expected.setTag("tags", expList);

        assertTrue(NbtMatcher.match(expected, actual));
        NBTTagCompound failNum = expected.copy();
        failNum.setString("tier", ">3");
        assertFalse(NbtMatcher.match(failNum, actual));
        ItemRequirementStack itemReq = new ItemRequirementStack(Items.IRON_INGOT, 0, expected, 1);
        ItemStack stack = new ItemStack(Items.IRON_INGOT, 1);
        stack.setTagCompound(actual);
        assertTrue(itemReq.matches(stack));
        assertNull(BlockMatcher.wildcard(Blocks.STONE).withNbt(expected).match(Blocks.STONE.getDefaultState(), actual));
        assertEquals(
                MatchFailure.WRONG_NBT,
                BlockMatcher.wildcard(Blocks.STONE).withNbt(failNum).match(Blocks.STONE.getDefaultState(), actual));

        FlatFluidStorage fluidStorage = new FlatFluidStorage(1, 1000);
        fluidStorage.fill(new FluidStack(FluidRegistry.WATER, 500, actual), true);
        FluidRequirementStack fluidReq = new FluidRequirementStack(FluidRegistry.WATER, expected, 200);
        TransactionLog fluidTx = new TransactionLog();
        assertTrue(BuiltinResources.FLUID.reserveInput(fluidReq, 1, Collections.singletonList(fluidStorage), fluidTx));
        fluidTx.commit();
        assertEquals(300, fluidStorage.getTankDirect(0).amount);

        FlatItemStorage fuelBus = new FlatItemStorage(4, 64);
        fuelBus.setStackInSlot(0, new ItemStack(Items.STICK, 2));
        fuelBus.setStackInSlot(1, new ItemStack(Blocks.PLANKS, 1));
        RecipeDefinitionIR fuelRecipe = RecipeBuilder.newBuilder("fuel_test", "fuel_machine", 20)
                .addFuelItemInput(350)
                .definition();
        ItemRequirementStack fuelReq = (ItemRequirementStack) fuelRecipe.requirements.get(0).stack;
        assertTrue(fuelReq.isFuel());
        assertEquals(350L, fuelReq.amount());

        ItemLedger ledger = BuiltinResources.ITEM.createLedgerView();
        BuiltinResources.ITEM.accumulateIntoLedger(fuelBus, ledger);
        assertEquals(500L, ledger.available(fuelReq));
        assertEquals(1, BuiltinResources.ITEM.computeMaxInputParallel(fuelReq, 8, ledger));

        TransactionLog tx = new TransactionLog();
        assertTrue(BuiltinResources.ITEM.reserveInput(fuelReq, 1, Collections.singletonList(fuelBus), tx));
        tx.commit();
        assertTrue("2 sticks (200) must be consumed", fuelBus.getSlotDirect(0).isEmpty());
        assertTrue(
                "1 plank (300) must be consumed to cover remaining 150 burn",
                fuelBus.getSlotDirect(1).isEmpty());

        fuelBus.setStackInSlot(0, new ItemStack(Items.STICK, 10));
        ledger.clear();
        BuiltinResources.ITEM.accumulateIntoLedger(fuelBus, ledger);
        ItemRequirementStack fuel300 = ItemRequirementStack.fuel(300);
        assertEquals(3, BuiltinResources.ITEM.computeMaxInputParallel(fuel300, 4, ledger));
        tx.clear();
        assertTrue(BuiltinResources.ITEM.reserveInput(fuel300, 3, Collections.singletonList(fuelBus), tx));
        tx.commit();
        assertEquals(1, fuelBus.getSlotDirect(0).getCount());

        fuelBus.setStackInSlot(0, new ItemStack(Items.STICK, 2));
        fuelBus.setStackInSlot(1, new ItemStack(Blocks.PLANKS, 2));
        tx.clear();
        assertTrue(BuiltinResources.ITEM.reserveInput(fuelReq, 1, Collections.singletonList(fuelBus), tx));
        tx.record(new TransactionLog.Action() {
            @Override
            public void commit() {
                throw new IllegalStateException("forced rollback");
            }

            @Override
            public void rollback() {}
        });
        assertThrows(IllegalStateException.class, tx::commit);
        assertEquals(2, fuelBus.getSlotDirect(0).getCount());
        assertEquals(2, fuelBus.getSlotDirect(1).getCount());
    }

    @Test
    public void lockedStatedComponentsAreReadOnlyAndCannotAcquireNewIds() throws Exception {
        java.lang.reflect.Field lock = ModContent.class.getDeclaredField("controllersLocked");
        lock.setAccessible(true);
        boolean previous = lock.getBoolean(null);
        try {
            lock.setBoolean(null, true);
            ResourceLocation id = new ResourceLocation("mmceu", "late_rotor");
            assertNull(ModContent.registerStatedComponent(id, true));
            assertFalse(ModContent.STATED_COMPONENT_MAP.containsKey(id));
            assertThrows(UnsupportedOperationException.class, ModContent.STATED_COMPONENT_MAP::clear);
            assertThrows(UnsupportedOperationException.class, ModContent.STATED_COMPONENTS::clear);
        } finally {
            lock.setBoolean(null, previous);
        }
    }

    @Test
    public void inputBusAdaptsToEachNeighborAndSkipsOtherBuses() throws Exception {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        Capability<IItemHandler> previous = CapabilityItemHandler.ITEM_HANDLER_CAPABILITY;
        try {
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = capToken(IItemHandler.class);
            HatchSpec chest = HatchSpec.builder("adjacent_chest")
                    .role(HatchRole.OUTPUT)
                    .behavior(com.shiver.mmceu.hatch.behavior.StorageBehaviors.items(2, 64))
                    .build();
            TileHatchStatic first = new TileHatchStatic(chest), second = new TileHatchStatic(chest);
            TileHatchTickable excluded = new TileHatchTickable(hatches.getById("mmceu:item_output_normal"));
            first.findStorageHandler(FlatItemStorage.class).setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 7));
            second.findStorageHandler(FlatItemStorage.class).setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 4));
            excluded.findStorageHandler(FlatItemStorage.class).setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 2));
            long[] tick = {60};
            TileHatchTickable input = new TileHatchTickable(hatches.getById("mmceu:item_input_normal")) {
                public long currentTick() {
                    return tick[0];
                }

                public ICapabilityProvider neighbor(EnumFacing side) {
                    if (side == EnumFacing.DOWN) return first;
                    if (side == EnumFacing.UP) return second;
                    return side == EnumFacing.WEST ? excluded : null;
                }
            };
            input.update();
            assertEquals(11, input.findStorageHandler(FlatItemStorage.class).countItemMeta(Items.IRON_INGOT, 0));
            assertEquals(2, excluded.findStorageHandler(FlatItemStorage.class).countItemMeta(Items.IRON_INGOT, 0));
            assertEquals(50, input.behavior(AutoIOBehavior.class).interval());
            tick[0] = 100;
            input.update();
            assertEquals(60, input.behavior(AutoIOBehavior.class).interval());
        } finally {
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = previous;
        }
    }
}
