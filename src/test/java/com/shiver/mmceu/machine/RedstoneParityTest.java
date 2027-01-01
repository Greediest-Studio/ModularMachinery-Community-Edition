package com.shiver.mmceu.machine;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.mekanism.FlatGasStorage;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import mekanism.api.gas.Gas;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class RedstoneParityTest {
    private static final HatchRegistry hatches = new HatchRegistry();

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        BuiltinHatches.registerAll(hatches);
        new MekanismCompatPlugin().registerHatches(hatches);
        new AE2CompatPlugin().registerHatches(hatches);
    }

    private static final class SignalWorld extends World {
        IBlockState state;
        TileEntity tile;
        int updates, saves, adjacent;

        SignalWorld(boolean remote) {
            super(null, new WorldInfo(new NBTTagCompound()), new WorldProviderSurface(), new Profiler(), remote);
        }

        TileHatch place(HatchSpec spec) {
            BlockHatch block = new BlockHatch(spec);
            state = block.getDefaultState();
            TileHatch hatch = block.createTileEntity(this, state);
            tile = hatch;
            hatch.setWorld(this);
            return hatch;
        }

        int signal() {
            return state.getBlock().getComparatorInputOverride(state, this, BlockPos.ORIGIN);
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
            return true;
        }

        @Override
        public IBlockState getBlockState(BlockPos pos) {
            return state;
        }

        @Override
        public boolean setBlockState(BlockPos pos, IBlockState next, int flags) {
            state = next;
            return true;
        }

        @Override
        public TileEntity getTileEntity(BlockPos pos) {
            return tile;
        }

        @Override
        public void markChunkDirty(BlockPos pos, TileEntity source) {
            saves++;
        }

        @Override
        public void updateComparatorOutputLevel(BlockPos pos, Block block) {
            assertSame(state.getBlock(), block);
            assertEquals(BlockPos.ORIGIN, pos);
            updates++;
        }

        @Override
        public int getRedstonePower(BlockPos pos, EnumFacing side) {
            return adjacent;
        }

        @Override
        public int getStrongPower(BlockPos pos, EnumFacing side) {
            return 0;
        }
    }

    @Test
    public void onlyOrdinaryStorageHatchesDriveComparators() {
        for (HatchSpec spec : hatches.all()) {
            String id = spec.id().getPath();
            BlockHatch block = new BlockHatch(spec);
            assertEquals(
                    id,
                    id.startsWith("item_") || id.startsWith("fluid_") || id.startsWith("energy_"),
                    block.hasComparatorInputOverride(block.getDefaultState()));
        }
        SignalWorld world = new SignalWorld(false);
        TileHatch me = world.place(hatches.getById("me_item_input"));
        me.findStorageHandler(FlatItemStorage.class).setStackInSlot(0, new ItemStack(Items.APPLE, 64));
        assertEquals(0, world.signal());
        assertEquals(0, world.updates);
    }

    @Test
    public void itemSignalUsesAllSlotsAndItemStackLimits() {
        SignalWorld world = new SignalWorld(false);
        FlatItemStorage items = world.place(HatchSpec.builder("two_slots")
                        .role(HatchRole.INPUT)
                        .resource(BuiltinResources.ITEM)
                        .behavior(StorageBehaviors.items(2, 64))
                        .build())
                .findStorageHandler(FlatItemStorage.class);
        assertEquals(0, world.signal());
        items.setStackInSlot(0, new ItemStack(Items.IRON_SWORD));
        assertEquals(8, world.signal());
        items.setStackInSlot(1, new ItemStack(Items.APPLE, 1));
        assertEquals(8, world.signal());
        assertEquals(1, world.updates);
        items.setStackInSlot(1, new ItemStack(Items.APPLE, 64));
        assertEquals(15, world.signal());
        assertEquals(2, world.updates);
        world.tile = null;
        assertEquals(0, world.signal());
    }

    @Test
    public void energyStepsNotifyOncePerLevelAndPersistEveryChange() {
        long step = 1L << 37;
        long capacity = 14 * step;
        HatchSpec spec = HatchSpec.builder("long_energy")
                .role(HatchRole.OUTPUT)
                .resource(BuiltinResources.ENERGY)
                .behavior(StorageBehaviors.energy(capacity, capacity, capacity))
                .build();
        SignalWorld world = new SignalWorld(false);
        TileHatch hatch = world.place(spec);
        LongEnergyStorage energy = hatch.findStorageHandler(LongEnergyStorage.class);
        assertEquals(0, world.signal());
        for (int level = 1; level <= 14; level++) {
            energy.setEnergyLong(level == 1 ? 1 : step * (level - 1));
            assertEquals(level, world.signal());
            energy.setEnergyLong(step * level - 1);
            assertEquals(level, world.signal());
            assertEquals(level, world.updates);
        }
        assertEquals(28, world.saves);
        energy.setEnergyLong(capacity);
        assertEquals(15, world.signal());
        assertEquals(15, world.updates);
        hatch.batchChanges(() -> {
            energy.setEnergyLong(capacity / 2);
            energy.setEnergyLong(0);
        });
        assertEquals(0, world.signal());
        assertEquals(16, world.updates);
        SignalWorld client = new SignalWorld(true);
        client.place(spec).findStorageHandler(LongEnergyStorage.class).setEnergyLong(capacity);
        assertEquals(0, client.updates);
    }

    @Test
    public void combinedTankTotalsExceedSignedIntAndEmptyFluidUsesGas() {
        SignalWorld world = new SignalWorld(false);
        FlatFluidStorage fluids = world.place(HatchSpec.builder("two_tanks")
                        .role(HatchRole.INPUT)
                        .resource(BuiltinResources.FLUID)
                        .behavior(StorageBehaviors.fluids(2, 1500000000, false))
                        .build())
                .findStorageHandler(FlatFluidStorage.class);
        assertEquals(0, world.signal());
        fluids.fill(new FluidStack(FluidRegistry.WATER, 1500000000), true);
        assertEquals(8, world.signal());
        fluids.fill(new FluidStack(FluidRegistry.LAVA, 1500000000), true);
        assertEquals(15, world.signal());
        TileHatch hybrid = world.place(hatches.getById("fluid_input_tiny"));
        FlatGasStorage gas = hybrid.findStorageHandler(FlatGasStorage.class);
        Gas testGas = new Gas("mmceu_comparator_test", 0x223344);
        assertEquals(0, world.signal());
        gas.fill(testGas, gas.capacity() / 2, true);
        assertEquals(8, world.signal());
        gas.fill(testGas, gas.capacity(), true);
        assertEquals(15, world.signal());
        gas.drain(testGas, gas.capacity(), true);
        assertEquals(0, world.signal());
        hybrid.findStorageHandler(FlatFluidStorage.class).fill(new FluidStack(FluidRegistry.WATER, 1), true);
        assertEquals(1, world.signal());
        assertEquals(6, world.updates);
    }

    @Test
    public void controllersReadAdjacentPowerOnLoadAndNeighborChanges() {
        for (int initial : new int[] {0, 1}) {
            try (ControllerFixture fixture = new ControllerFixture(1, 1, 6)) {
                SignalWorld world = new SignalWorld(false);
                BlockController block =
                        new BlockController(fixture.definition, fixture.types, ControllerFixture.Driver::new);
                world.state = block.getDefaultState();
                TileController controller = new TileController(
                        fixture.definition, EnumFacing.NORTH, fixture.types, new ControllerFixture.Driver());
                world.tile = controller;
                controller.setWorld(world);
                world.adjacent = initial;
                assertEquals(initial > 0, world.isBlockPowered(BlockPos.ORIGIN));
                assertEquals(0, world.getStrongPower(BlockPos.ORIGIN));
                controller.readPower();
                controller.attach(fixture.scheduler, fixture.index, fixture);
                fixture.form();
                assertEquals(initial == 0 ? MachineState.SLEEP : MachineState.REDSTONE_DISABLED, controller.state());
                for (int power : new int[] {15, 0, 1}) {
                    world.adjacent = power;
                    block.neighborChanged(world.state, world, BlockPos.ORIGIN, Blocks.STONE, BlockPos.ORIGIN.east());
                    assertEquals(power == 0, controller.canRun());
                    assertEquals(power == 0 ? MachineState.SLEEP : MachineState.REDSTONE_DISABLED, controller.state());
                }
                controller.detach();
            }
        }
    }
}
