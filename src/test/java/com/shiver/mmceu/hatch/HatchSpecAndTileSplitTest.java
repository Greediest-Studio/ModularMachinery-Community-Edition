package com.shiver.mmceu.hatch;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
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
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;

import static com.shiver.mmceu.hatch.resource.BuiltinResources.ENERGY;
import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

public class HatchSpecAndTileSplitTest {
    @BeforeClass public static void init() { Bootstrap.register(); }

    private static TileHatch create(HatchSpec spec) {
        BlockHatch block = new BlockHatch(spec);
        for (int i = 0; i < 4; i++) assertEquals(i, block.getMetaFromState(block.getStateFromMeta(i)));
        return block.createTileEntity(null, block.getDefaultState());
    }

    @Test
    public void passiveTilesNeverTickAndOnlyActiveBehaviorsAreScheduled() {
        int[] calls = new int[5];
        HatchBehavior passive = new HatchBehavior() {
            public void onAttach(HatchContext ctx) { calls[0]++; }
            public void onLoad(HatchContext ctx) { calls[1]++; }
            public void onTick(HatchContext ctx) { calls[2]++; }
            public void onUnload(HatchContext ctx) { calls[3]++; }
        };
        HatchSpec.Builder builder = HatchSpec.builder("test").behavior(StorageBehaviors.items(1, 64)).behavior(passive);
        HatchSpec idle = builder.build();
        HatchSpec active = builder.behavior(new AutoIOBehavior(2)).behavior(new HatchBehavior() {
            public boolean requiresTick() { return true; }
            public void onTick(HatchContext ctx) { calls[4]++; }
        }).build();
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
        assertArrayEquals(new int[]{2, 1, 0, 1, 1}, calls);
        assertThrows(IllegalArgumentException.class, () -> new TileHatchStatic(active));
        assertThrows(IllegalArgumentException.class, () -> new TileHatchTickable(idle));
    }

    @Test
    public void allStandardFamiliesHaveDistinctCanonicalIdsAndPassiveTiles() {
        HatchRegistry registry = new HatchRegistry();
        BuiltinHatches.registerAll(registry);
        assertEquals(70, registry.size());
        assertEquals(28, registry.byRole(HatchRole.INPUT).size());
        assertEquals(27, registry.byRole(HatchRole.OUTPUT).size());
        assertEquals(15, registry.byRole(HatchRole.CONTROL).size());
        assertEquals(6, registry.byTier(HatchTier.INSANE).size());
        int ticking = 0;
        for (HatchSpec spec : registry.all()) {
            assertSame(spec, registry.getById(spec.id()));
            TileHatch tile = create(spec);
            assertEquals(spec.requiresTick(), tile instanceof ITickable);
            boolean expectedTick = spec.id().getPath().startsWith("item_output_")
                    || spec.id().getPath().startsWith("energy_output_");
            assertEquals("Unexpected tick policy for " + spec.id(), expectedTick, spec.requiresTick());
            if (tile instanceof ITickable) ticking++;
        }
        System.out.println("Built-in hatches static=" + (registry.size() - ticking) + " ticking=" + ticking);
        assertEquals(18, ticking);
        assertSame(registry.getById("item_input_big"), registry.getById("modularmachinery:item_input_big"));
        assertThrows(IllegalStateException.class, () -> registry.register(HatchSpec.builder("modularmagic:item_input_big").build()));
    }

    @Test
    public void customDeclarationUsesIndependentHandlersAndRestoresItsPayload() throws Exception {
        EnergyResourceType charge = new EnergyResourceType(new ResourceLocation("pack:charge"));
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        types.register(charge);
        HatchRegistry hatches = new HatchRegistry();
        HatchSpec spec = hatches.register(HatchSpec.builder("pack:cell").role(HatchRole.INPUT).tier(HatchTier.INSANE)
                .resource(charge).behavior(StorageBehaviors.custom(charge, () -> new LongEnergyStorage(1000),
                        new StorageBehavior.NbtCodec<IEnergyStorage>() {
                            public void write(IEnergyStorage h, NBTTagCompound n) { n.setInteger("Charge", h.getEnergyStored()); }
                            public void read(IEnergyStorage h, NBTTagCompound n) {
                                ((LongEnergyStorage) h).setEnergyLong(n.getInteger("Charge"));
                            }
                        }))
                .behavior(AutoIOBehavior.pullFromNeighbors(20)).guiSchema(HatchGuiSchema.singleBarWithHeader()).build());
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
            TileHatchTickable target = new TileHatchTickable(spec) {
                @Override public ICapabilityProvider neighbor(EnumFacing side) {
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

    // Forge's injection pass does not run in the test JVM. Supply capability identities for this test only.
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
            super(HatchSpec.builder("auto").role(role).behavior(StorageBehaviors.hybrid(() ->
                    new HybridMultiStorage(new FlatItemStorage(1), new FlatFluidStorage(1, 2000),
                            new LongEnergyStorage(1000, 100, 100)))).behavior(new AutoIOBehavior(5)).build());
        }

        @Override public long currentTick() { return tick; }
        @Override public ICapabilityProvider neighbor(EnumFacing face) { return face == EnumFacing.UP ? adjacent : null; }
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
            for (HatchRole role : new HatchRole[]{HatchRole.INPUT, HatchRole.OUTPUT}) {
                Automated host = new Automated(role);
                host.adjacent = new TileHatchStatic(HatchSpec.builder("neighbor")
                        .behavior(StorageBehaviors.items(2, 64)).behavior(StorageBehaviors.fluids(1, 2000, false))
                        .behavior(StorageBehaviors.energy(1000, 1000, 1000)).build());
                TileHatch from = role == HatchRole.INPUT ? host.adjacent : host;
                TileHatch to = role == HatchRole.INPUT ? host : host.adjacent;
                assertTrue(from.hasCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, EnumFacing.DOWN));
                IItemHandler items = from.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
                IFluidHandler fluids = from.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null);
                IEnergyStorage energy = from.getCapability(CapabilityEnergy.ENERGY, null);
                items.insertItem(0, new ItemStack(Items.COAL, 16), false);
                fluids.fill(new FluidStack(WATER, 1500), true);
                ((LongEnergyStorage) energy).setEnergyLong(500);
                host.tick = 4;
                host.update();
                assertEquals(0, to.getRevision());
                host.tick++;
                host.update();
                assertEquals(3, to.getRevision());
                assertTrue(items.getStackInSlot(0).isEmpty());
                assertEquals(500, fluids.drain(2000, false).amount);
                assertEquals(400, energy.getEnergyStored());
                assertEquals(16, to.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null).getStackInSlot(0).getCount());
                assertEquals(1000, to.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, null).drain(2000, false).amount);
                assertEquals(100, to.getCapability(CapabilityEnergy.ENERGY, null).getEnergyStored());
            }
        } finally {
            CapabilityItemHandler.ITEM_HANDLER_CAPABILITY = oldItem;
            CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY = oldFluid;
            CapabilityEnergy.ENERGY = oldEnergy;
        }
    }
}
