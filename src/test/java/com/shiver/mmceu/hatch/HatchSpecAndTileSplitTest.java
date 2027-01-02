package com.shiver.mmceu.hatch;

import static com.shiver.mmceu.hatch.resource.BuiltinResources.ENERGY;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.FLUID;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.ITEM;
import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.magic.bloodmagic.BloodMagicPlugin;
import com.shiver.mmceu.compat.mekanism.FlatGasStorage;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.behavior.AutoIOBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.EnergyLedger;
import com.shiver.mmceu.hatch.resource.EnergyResourceType;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.HybridMultiStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import mekanism.api.gas.IGasHandler;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.energy.CapabilityEnergy;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import org.junit.BeforeClass;
import org.junit.Test;

public class HatchSpecAndTileSplitTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private static TileHatch create(HatchSpec spec) {
        BlockHatch block = new BlockHatch(spec);
        for (int i = 0; i < 4; i++) {
            assertEquals(i, block.getMetaFromState(block.getStateFromMeta(i)));
        }
        return block.createTileEntity(null, block.getDefaultState());
    }

    @Test
    public void passiveTilesNeverTickAndOnlyActiveBehaviorsAreScheduled() {
        int[] calls = new int[5];
        HatchBehavior passive = new HatchBehavior() {
            public void onAttach(HatchContext ctx) {
                calls[0]++;
            }

            public void onLoad(HatchContext ctx) {
                calls[1]++;
            }

            public void onTick(HatchContext ctx) {
                calls[2]++;
            }

            public void onUnload(HatchContext ctx) {
                calls[3]++;
            }
        };
        HatchSpec.Builder builder = HatchSpec.builder("test")
                .behavior(StorageBehaviors.items(1, 64))
                .behavior(passive);
        HatchSpec idle = builder.build();
        HatchSpec active = builder.behavior(new AutoIOBehavior(2))
                .behavior(new HatchBehavior() {
                    public boolean requiresTick() {
                        return true;
                    }

                    public void onTick(HatchContext ctx) {
                        calls[4]++;
                    }
                })
                .build();
        TileHatch a = create(idle);
        assertTrue(a instanceof TileHatchStatic);
        assertFalse(a instanceof ITickable);
        TileHatch b = create(active);
        assertTrue(b instanceof TileHatchTickable);
        assertTrue(b instanceof ITickable);
        b.onLoad();
        ((ITickable) b).update();
        b.onChunkUnload();
        b.invalidate();
        assertArrayEquals(new int[] {2, 1, 0, 1, 1}, calls);
        assertThrows(IllegalArgumentException.class, () -> new TileHatchStatic(active));
        assertThrows(IllegalArgumentException.class, () -> new TileHatchTickable(idle));
    }

    @Test
    public void allStandardFamiliesHaveDistinctCanonicalIdsAndPassiveTiles() {
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        assertEquals(88, registry.size());
        assertEquals(30, registry.byRole(HatchRole.INPUT).size());
        assertEquals(27, registry.byRole(HatchRole.OUTPUT).size());
        assertEquals(31, registry.byRole(HatchRole.CONTROL).size());
        assertEquals(3, registry.byTier(HatchTier.VACUUM).size());
        assertEquals(5, registry.byTier(HatchTier.ULTIMATE).size());
        int ticking = 0;
        for (HatchSpec spec : registry.all()) {
            assertSame(spec, registry.getById(spec.id()));
            TileHatch tile = create(spec);
            assertEquals(spec.requiresTick(), tile instanceof ITickable);
            boolean expectedTick = spec.id().getPath().equals("liquid_energizer_hatch_vacuum")
                    || spec.id().getPath().startsWith("item_output_")
                    || spec.id().getPath().startsWith("item_input_")
                    || spec.id().getPath().startsWith("energy_output_")
                    || spec.id().getPath().startsWith("muffler_hatch_")
                    || spec.id().getPath().equals("auto_maintenance_hatch")
                    || spec.id().getPath().equals("biome_input")
                    || spec.id().getPath().equals("configurable_biome_input")
                    || spec.id().getPath().equals("dimension_input")
                    || spec.id().getPath().equals("configurable_dimension_input")
                    || spec.id().getPath().equals("environment_hatch");
            assertEquals("Unexpected tick policy for " + spec.id(), expectedTick, spec.requiresTick());
            if (tile instanceof ITickable) {
                ticking++;
            }
        }
        System.out.println("Built-in hatches static=" + (registry.size() - ticking) + " ticking=" + ticking);
        assertEquals(33, ticking);
        assertSame(registry.getById("item_input_big"), registry.getById("modularmachinery:item_input_big"));
        assertThrows(
                IllegalStateException.class,
                () -> registry.register(
                        HatchSpec.builder("modularmagic:item_input_big").build()));
    }

    @Test
    public void customDeclarationUsesIndependentHandlersAndRestoresItsPayload() throws Exception {
        EnergyResourceType charge = new EnergyResourceType(new ResourceLocation("pack:charge"));
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        types.register(charge);
        HatchRegistry hatches = new HatchRegistry();
        HatchSpec spec = hatches.register(HatchSpec.builder("pack:cell")
                .role(HatchRole.INPUT)
                .tier(HatchTier.ULTIMATE)
                .resource(charge)
                .behavior(StorageBehaviors.custom(
                        charge, () -> new LongEnergyStorage(1000), new StorageBehavior.NbtCodec<IEnergyStorage>() {
                            public void write(IEnergyStorage h, NBTTagCompound n) {
                                n.setInteger("Charge", h.getEnergyStored());
                            }

                            public void read(IEnergyStorage h, NBTTagCompound n) {
                                ((LongEnergyStorage) h).setEnergyLong(n.getInteger("Charge"));
                            }
                        }))
                .behavior(AutoIOBehavior.pullFromNeighbors(20))
                .guiSchema(HatchGuiSchema.singleBarWithHeader())
                .build());
        assertSame(charge, types.getById(spec.resource().id()));
        TileHatch a = create(hatches.getById("pack:cell"));
        TileHatch b = create(spec);
        List<IEnergyStorage> handlers = new ArrayList<>();
        a.collectResourceHandlers(charge, handlers);
        b.collectResourceHandlers(charge, handlers);
        assertEquals(2, handlers.size());
        assertNotSame(handlers.get(0), handlers.get(1));
        assertEquals(76, handlers.get(0).receiveEnergy(76, false));
        assertEquals(1, a.getRevision());
        assertEquals(0, b.getRevision());
        b.readFromNBT(a.writeToNBT(new NBTTagCompound()));
        assertEquals(76, handlers.get(1).getEnergyStored());
        EnergyLedger ledger = charge.createLedgerView();
        charge.accumulateIntoLedger(handlers.get(1), ledger);
        assertEquals(76, ledger.available(charge.id()));
        assertEquals(0, ledger.available(ENERGY.id()));
        assertThrows(IllegalArgumentException.class, () -> ledger.copyResidualsTo(ENERGY.createLedgerView()));
        assertThrows(IllegalArgumentException.class, () -> ENERGY.accumulateIntoLedger(handlers.get(1), ledger));
        handlers.clear();
        a.collectResourceHandlers(ENERGY, handlers);
        assertTrue(handlers.isEmpty());

        Capability<IEnergyStorage> previous = CapabilityEnergy.ENERGY;
        try {
            CapabilityEnergy.ENERGY = token(IEnergyStorage.class);
            a.setIoRole(HatchRole.OUTPUT);
            TileHatchTickable target = new TileHatchTickable(spec) {
                @Override
                public ICapabilityProvider neighbor(EnumFacing side) {
                    return side == EnumFacing.NORTH ? a : null;
                }
            };
            target.update();
            target.collectResourceHandlers(charge, handlers);
            assertEquals(76, handlers.get(0).getEnergyStored());
            assertEquals(0, a.getCapability(CapabilityEnergy.ENERGY, null).getEnergyStored());
        } finally {
            CapabilityEnergy.ENERGY = previous;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> Capability<T> token(Class<T> type) throws Exception {
        Constructor<?> constructor = Capability.class.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        return (Capability<T>) constructor.newInstance(type.getName(), null, null);
    }

    private static final class Automated extends TileHatchTickable {
        long tick;
        TileHatch adjacent;

        Automated(HatchRole role) {
            super(HatchSpec.builder("auto")
                    .role(role)
                    .behavior(StorageBehaviors.hybrid(() -> new HybridMultiStorage(
                            new FlatItemStorage(1),
                            new FlatFluidStorage(1, 2000),
                            new LongEnergyStorage(1000, 100, 100))))
                    .behavior(new AutoIOBehavior(5))
                    .build());
        }

        @Override
        public long currentTick() {
            return tick;
        }

        @Override
        public ICapabilityProvider neighbor(EnumFacing face) {
            return face == EnumFacing.UP ? adjacent : null;
        }
    }

    @Test
    public void neighborPullAndPushUseIntervalAndForgeTransferLimits() throws Exception {
        Capability<IItemHandler> oldItem = CapabilityItemHandler.ITEM_HANDLER_CAPABILITY;
        Capability<IFluidHandler> oldFluid = CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY;
        Capability<IEnergyStorage> oldEnergy = CapabilityEnergy.ENERGY;
        try {
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = token(IItemHandler.class);
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = token(IFluidHandler.class);
            CapabilityEnergy.ENERGY = token(IEnergyStorage.class);
            for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
                Automated host = new Automated(role);
                host.adjacent = new TileHatchStatic(HatchSpec.builder("neighbor")
                        .role(HatchRole.HYBRID)
                        .behavior(StorageBehaviors.items(2, 64))
                        .behavior(StorageBehaviors.fluids(1, 2000, false))
                        .behavior(StorageBehaviors.energy(1000, 1000, 1000))
                        .build());
                TileHatch from = role == HatchRole.INPUT ? host.adjacent : host;
                TileHatch to = role == HatchRole.INPUT ? host : host.adjacent;
                assertTrue(from.hasCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, EnumFacing.DOWN));
                IItemHandler items = from.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
                IFluidHandler fluids = from.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
                IEnergyStorage energy = from.getCapability(CapabilityEnergy.ENERGY, null);
                List<IItemHandler> itemStores = new ArrayList<>();
                List<IFluidHandler> fluidStores = new ArrayList<>();
                List<IEnergyStorage> energyStores = new ArrayList<>();
                from.collectResourceHandlers(ITEM, itemStores);
                from.collectResourceHandlers(FLUID, fluidStores);
                from.collectResourceHandlers(ENERGY, energyStores);
                itemStores.get(0).insertItem(0, new ItemStack(Items.COAL, 16), false);
                fluidStores.get(0).fill(new FluidStack(WATER, 1500), true);
                ((LongEnergyStorage) energyStores.get(0)).setEnergyLong(500);
                host.tick = 4;
                host.update();
                assertEquals(0, to.getRevision());
                host.tick++;
                host.update();
                assertEquals(3, to.getRevision());
                assertTrue(items.getStackInSlot(0).isEmpty());
                assertEquals(500, fluids.drain(2000, false).amount);
                assertEquals(400, energy.getEnergyStored());
                assertEquals(
                        16,
                        to.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null)
                                .getStackInSlot(0)
                                .getCount());
                assertEquals(
                        1000,
                        to.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null)
                                .getTankProperties()[0]
                                .getContents()
                                .amount);
                assertEquals(
                        100, to.getCapability(CapabilityEnergy.ENERGY, null).getEnergyStored());
            }
        } finally {
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = oldItem;
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = oldFluid;
            CapabilityEnergy.ENERGY = oldEnergy;
        }
    }

    @Test
    public void manualBucketsUseTheSameTankWithoutChangingPipeDirections() throws Exception {
        Capability<IFluidHandler> previous = CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY;
        try {
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = token(IFluidHandler.class);
            HatchRegistry registry = new HatchRegistry();
            BuiltinHatches.registerAll(registry);
            for (String id : new String[] {"fluid_input_normal", "fluid_output_normal"}) {
                var tile = new TileHatchStatic(registry.getById(id));
                var tank = tile.manualTank();
                var pipe = tile.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, EnumFacing.NORTH);
                FluidStack bucket = new FluidStack(WATER, 1000);
                assertEquals(1000, tank.fill(bucket, true));
                assertEquals(1000, pipe.drain(1000, true).amount);
                assertEquals(1000, pipe.fill(bucket, true));
                assertEquals(1000, tank.drain(1000, true).amount);
                assertSame(pipe, tile.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, EnumFacing.NORTH));
            }
            var internal = new TileHatchStatic(HatchSpec.builder("private_tank")
                    .behavior(StorageBehaviors.fluids(1, 1000, true).internalOnly())
                    .build());
            assertNull(internal.manualTank());
        } finally {
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = previous;
        }
    }

    @Test
    public void cachedPipeViewsTrackRoleWithoutRestrictingRecipeStorage() throws Exception {
        Capability<IItemHandler> oldItem = CapabilityItemHandler.ITEM_HANDLER_CAPABILITY;
        Capability<IFluidHandler> oldFluid = CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY;
        Capability<IEnergyStorage> oldEnergy = CapabilityEnergy.ENERGY;
        try {
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = token(IItemHandler.class);
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = token(IFluidHandler.class);
            CapabilityEnergy.ENERGY = token(IEnergyStorage.class);
            TileHatch tile = new TileHatchStatic(HatchSpec.builder("pipes")
                    .role(HatchRole.INPUT)
                    .behavior(StorageBehaviors.items(1, 64))
                    .behavior(StorageBehaviors.fluids(1, 2000, false))
                    .behavior(StorageBehaviors.energy(1000, 100, 100))
                    .build());
            IItemHandler items = tile.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, EnumFacing.NORTH);
            IFluidHandler fluids = tile.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
            IEnergyStorage energy = tile.getCapability(CapabilityEnergy.ENERGY, null);
            ItemStack coal = new ItemStack(Items.COAL, 10);
            FluidStack water = new FluidStack(WATER, 100);
            assertTrue(items.insertItem(0, coal, false).isEmpty());
            assertTrue(items.extractItem(0, 1, false).isEmpty());
            assertEquals(100, fluids.fill(water, true));
            IFluidTankProperties tank = fluids.getTankProperties()[0];
            assertFalse(tank.canDrain());
            assertFalse(tank.canDrainFluidType(water));
            assertNull(fluids.drain(1, true));
            assertNull(fluids.drain(water, false));
            assertEquals(100, energy.receiveEnergy(100, false));
            assertFalse(energy.canExtract());
            assertEquals(0, energy.extractEnergy(5, false));

            List<IItemHandler> internalItems = new ArrayList<>();
            List<IFluidHandler> internalFluids = new ArrayList<>();
            List<IEnergyStorage> internalEnergy = new ArrayList<>();
            tile.collectResourceHandlers(ITEM, internalItems);
            tile.collectResourceHandlers(FLUID, internalFluids);
            tile.collectResourceHandlers(ENERGY, internalEnergy);
            assertSame(tile.guiItemHandler(), internalItems.get(0));
            assertSame(tile.findStorageHandler(FlatFluidStorage.class), internalFluids.get(0));
            assertSame(tile.findStorageHandler(LongEnergyStorage.class), internalEnergy.get(0));
            assertEquals(1, internalItems.get(0).extractItem(0, 1, false).getCount());
            assertEquals(10, internalFluids.get(0).drain(10, true).amount);
            assertEquals(10, internalEnergy.get(0).extractEnergy(10, false));

            tile.setIoRole(HatchRole.OUTPUT);
            assertSame(items, tile.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null));
            assertSame(fluids, tile.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, EnumFacing.NORTH));
            assertSame(energy, tile.getCapability(CapabilityEnergy.ENERGY, EnumFacing.DOWN));
            assertFalse(items.isItemValid(0, coal));
            assertSame(coal, items.insertItem(0, coal, false));
            assertFalse(tank.canFill());
            assertFalse(tank.canFillFluidType(water));
            assertEquals(0, fluids.fill(water, true));
            assertFalse(energy.canReceive());
            assertEquals(0, energy.receiveEnergy(100, false));
            assertTrue(internalItems.get(0).insertItem(0, coal, false).isEmpty());
            assertEquals(100, internalFluids.get(0).fill(water, true));
            assertEquals(10, internalEnergy.get(0).receiveEnergy(10, false));
            assertEquals(19, items.extractItem(0, 64, false).getCount());
            assertEquals(190, fluids.drain(200, true).amount);
            assertEquals(100, energy.extractEnergy(100, false));
        } finally {
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = oldItem;
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = oldFluid;
            CapabilityEnergy.ENERGY = oldEnergy;
        }
    }

    @Test
    public void ordinaryGasPipesAreBidirectionalAndSpecialSlotsAndAllMeBuffersArePrivate() throws Exception {
        Capability<IGasHandler> oldGas = Capabilities.GAS_HANDLER_CAPABILITY;
        Capability<IItemHandler> oldItem = CapabilityItemHandler.ITEM_HANDLER_CAPABILITY;
        Capability<IFluidHandler> oldFluid = CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY;
        try {
            Capabilities.GAS_HANDLER_CAPABILITY = token(IGasHandler.class);
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = token(IItemHandler.class);
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = token(IFluidHandler.class);
            HatchRegistry registry = new HatchRegistry();
            BuiltinHatches.registerAll(registry);
            new MekanismCompatPlugin().registerHatches(registry);
            new BloodMagicPlugin().registerHatches(registry);
            new AE2CompatPlugin(true).registerHatches(registry);
            Gas gas = GasRegistry.register(new Gas("mmceu_direction_test", 0xFFFFFF));
            assertNull(registry.getById("mmceu:gas_input_tiny"));
            TileHatch tile = new TileHatchStatic(registry.getById("mmceu:fluid_input_tiny"));
            IGasHandler pipe = tile.getCapability(Capabilities.GAS_HANDLER_CAPABILITY, null);
            assertTrue(pipe.canReceiveGas(null, gas));
            assertEquals(80, pipe.receiveGas(null, new GasStack(gas, 80), true));
            assertTrue(pipe.canDrawGas(null, gas));
            assertEquals(40, pipe.drawGas(null, 40, false).amount);
            List<FlatGasStorage> handlers = new ArrayList<>();
            tile.collectResourceHandlers(MekanismCompatPlugin.GAS, handlers);
            assertEquals(10, handlers.get(0).drain(gas, 10, true));
            tile.setIoRole(HatchRole.OUTPUT);
            assertSame(pipe, tile.getCapability(Capabilities.GAS_HANDLER_CAPABILITY, EnumFacing.UP));
            assertTrue(pipe.canReceiveGas(null, gas));
            assertEquals(10, pipe.receiveGas(null, new GasStack(gas, 10), false));
            assertEquals(10, handlers.get(0).fill(gas, 10, true));
            assertTrue(pipe.canDrawGas(null, gas));
            assertEquals(80, pipe.drawGas(null, 100, true).amount);

            for (String id : new String[] {
                "upgrade_bus_normal",
                "life_essence_input",
                "life_essence_output",
                "me_item_input",
                "me_item_output",
                "me_fluid_input",
                "me_fluid_output",
                "me_gas_input",
                "me_gas_output"
            }) {
                HatchSpec spec = registry.getById("mmceu:" + id);
                TileHatch hatch = spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
                for (Capability<?> cap : new Capability<?>[] {
                    CapabilityItemHandler.ITEM_HANDLER_CAPABILITY,
                    CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY,
                    Capabilities.GAS_HANDLER_CAPABILITY
                }) {
                    assertFalse(id, hatch.hasCapability(cap, EnumFacing.EAST));
                    assertNull(id, hatch.getCapability(cap, null));
                }
                assertNull(id, hatch.manualTank());
                if (id.startsWith("me_")) {
                    List<?> stores = collectStores(hatch, spec.resource());
                    assertEquals(id, 1, stores.size());
                    assertSame(hatch.behavior(StorageBehavior.class).handler(), stores.get(0));
                } else {
                    assertNotNull(hatch.guiItemHandler());
                    assertTrue(collectStores(hatch, ITEM).isEmpty());
                }
            }
        } finally {
            Capabilities.GAS_HANDLER_CAPABILITY = oldGas;
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = oldItem;
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = oldFluid;
        }
    }

    private static <T> List<T> collectStores(TileHatch tile, com.shiver.mmceu.api.resource.ResourceType<?, ?, T> type) {
        List<T> stores = new ArrayList<>();
        tile.collectResourceHandlers(type, stores);
        return stores;
    }
}
