package com.shiver.mmceu.machine;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.machine.ExecutionSlotView;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.HybridMultiStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.TickCost;
import com.shiver.mmceu.machine.component.HatchBusIndex;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.runtime.MachineRuntimeScheduler;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import com.shiver.mmceu.structure.validation.IncrementalStructureValidator;
import com.shiver.mmceu.structure.validation.WorldStructureIndex;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.Callable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

public final class ControllerFixture implements StructureAccess, AutoCloseable {
    public static final ResourceLocation RECIPE = new ResourceLocation("mmceu", "runtime_test");
    public final ResourceTypeRegistry types = new ResourceTypeRegistry();
    public final WorldStructureIndex index = new WorldStructureIndex();
    public final IncrementalStructureValidator validator = new IncrementalStructureValidator(index, 65536);
    public final MachineRuntimeScheduler scheduler = new MachineRuntimeScheduler(3);
    public final Hatch[] hatches;
    public final MachineDefinition definition;
    public boolean broken;
    public int reads;
    public final Hatch[] dynamic = new Hatch[2];
    public ModifierLedger.Factor factor;

    public static final class Hatch extends TileHatchStatic {
        public long tick;
        public final HybridMultiStorage storage;

        public Hatch() {
            super(HatchSpec.builder("runtime_test")
                    .role(HatchRole.HYBRID)
                    .resource(BuiltinResources.ITEM)
                    .resource(BuiltinResources.FLUID)
                    .resource(BuiltinResources.ENERGY)
                    .behavior(StorageBehaviors.hybrid(() -> new HybridMultiStorage(
                            new FlatItemStorage(2), new FlatFluidStorage(1, 100000), new LongEnergyStorage(200000))))
                    .build());
            storage = (HybridMultiStorage) behavior(StorageBehavior.class).handler();
        }

        @Override
        public long currentTick() {
            return tick;
        }
    }

    public ControllerFixture(int count, int slots, int size) {
        BuiltinResources.registerAll(types);
        hatches = new Hatch[count];
        for (int i = 0; i < count; i++) {
            hatches[i] = new Hatch();
        }
        BlockMatcher stone = BlockMatcher.wildcard(Blocks.STONE);
        StructureBlueprint.Builder builder =
                StructureBlueprint.builder().slot(1, 0, 0, stone, FunctionalSlotKind.HATCH, "primary", 7, null);
        if (size == 64) {
            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) {
                    for (int z = 0; z < size; z++) {
                        if (x < 2 && y == 0 && z == 0) {
                            continue;
                        }
                        if (x == 0 || x == 63 || y == 0 || y == 63 || z == 0 || z == 63) {
                            builder.place(x, y, z, stone);
                        }
                    }
                }
            }
        } else {
            dynamic[0] = new Hatch();
            dynamic[1] = new Hatch();
            builder.place(2, 0, 0, stone)
                    .slot(3, 0, 0, stone, FunctionalSlotKind.MODIFIER)
                    .dynamic(DynamicPatternSpec.builder("extensions")
                            .start(4, 0, 0)
                            .step(1, 0, 0)
                            .repeats(1, 2)
                            .slot(0, 0, 0, stone, FunctionalSlotKind.HATCH, "secondary", 9, null)
                            .build());
        }
        definition = new MachineDefinition(
                new MachineMeta(
                        new ResourceLocation("mmceu", "test_controller"),
                        "machine.test",
                        "Test controller",
                        0x445566,
                        Arrays.asList("first", "second"),
                        slots,
                        false),
                builder.build(),
                new MachineBehaviorSpec(16, MachineBehaviorSpec.FailurePolicy.STILL, Collections.emptyList(), false),
                new MachineVisualSpec(null, false, null, 0x445566));
    }

    public TileController attach(int i, Driver driver) {
        TileController tile = new TileController(definition, EnumFacing.NORTH, types, driver);
        tile.setPos(new BlockPos(i * 64, 0, 0));
        tile.attach(scheduler, index, this);
        return tile;
    }

    public void form() {
        while (index.pendingCount() > 0) {
            if (validator.tick(this) == 0) {
                throw new AssertionError("No scan progress");
            }
        }
    }

    @Override
    public boolean isChunkLoaded(int cx, int cz) {
        return true;
    }

    @Override
    public IBlockState getBlockState(int x, int y, int z) {
        return broken && x == 2 ? Blocks.AIR.getDefaultState() : Blocks.STONE.getDefaultState();
    }

    @Override
    public NBTTagCompound getTileNbt(int x, int y, int z) {
        return null;
    }

    @Override
    public Object getTileEntity(int x, int y, int z) {
        reads++;
        if (x == 3) {
            return factor;
        }
        if (x == 4 || x == 5) {
            return dynamic[x - 4];
        }
        return hatches[x / 64];
    }

    @Override
    public void close() {
        scheduler.close();
    }

    public static class Driver implements RecipeDriver {
        public boolean automatic, cost, machineEvent, recipeEvent, factoryEvent, full;
        public int duration = 5, starts, finishes, machineTicks, recipeTicks, factoryTicks, prepares;
        public Runnable gate = () -> {};

        @Override
        public boolean machineTickEvent() {
            return machineEvent;
        }

        @Override
        public void machineTick(TileController tile, long tick) {
            machineTicks++;
        }

        @Override
        public void recipeTick(TileController tile, ExecutionSlotView slot, long tick) {
            recipeTicks++;
        }

        @Override
        public void factoryTick(TileController tile, ExecutionSlotView slot, long tick) {
            factoryTicks++;
        }

        @Override
        public ModifierLedger.Factor modifier(FunctionalSlot slot, Object tile) {
            return (ModifierLedger.Factor) tile;
        }

        private Object handler(TileController tile, int ordinal) {
            HatchBusIndex bus = tile.hatches();
            return bus.handler(bus.bucket(ordinal, HatchRole.HYBRID, "primary", 7), 0);
        }

        private static final class Input extends SearchProposal {
            final int slot, duration;
            final boolean cost, recipeEvent, factoryEvent;

            Input(SearchVersionSnapshot versions, int slot, Driver d) {
                super(versions);
                this.slot = slot;
                duration = d.duration;
                cost = d.cost;
                recipeEvent = d.recipeEvent;
                factoryEvent = d.factoryEvent;
            }
        }

        @Override
        public SearchProposal prepare(TileController tile, int slot, SearchVersionSnapshot versions, long tick) {
            prepares++;
            if (!automatic
                    && ((FlatItemStorage) handler(tile, 0)).getSlotDirect(0).isEmpty()) {
                return null;
            }
            return new Input(versions, slot, this);
        }

        @Override
        public Callable<CommitProposal> search(SearchProposal proposal) {
            Input input = (Input) proposal;
            Runnable detached = gate;
            return () -> {
                detached.run();
                return new Start(
                        input.versions,
                        input.slot,
                        input.duration,
                        RECIPE,
                        1,
                        input.cost,
                        input.recipeEvent,
                        input.factoryEvent);
            };
        }

        @Override
        public boolean commit(TileController tile, Start proposal) {
            if (!automatic
                    && ((FlatItemStorage) handler(tile, 0))
                            .extractItem(0, 1, false)
                            .isEmpty()) {
                return false;
            }
            starts++;
            return true;
        }

        @Override
        public TickCost bind(TileController tile, ResourceLocation recipe, int slot, int parallelism) {
            return new TickCost(
                    (LongEnergyStorage) handler(tile, 2),
                    3,
                    (FlatFluidStorage) handler(tile, 1),
                    0,
                    new FluidStack(FluidRegistry.WATER, 2));
        }

        @Override
        public boolean finish(TileController tile, ExecutionSlotView slot) {
            if (full) {
                return false;
            }
            finishes++;
            return true;
        }
    }
}
