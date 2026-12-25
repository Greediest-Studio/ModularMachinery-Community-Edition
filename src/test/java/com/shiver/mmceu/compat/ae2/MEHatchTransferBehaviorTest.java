package com.shiver.mmceu.compat.ae2;

import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.IItemHandler;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.shiver.mmceu.compat.ae2.PatternBlockingStateMachine.Mode.*;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static net.minecraftforge.fluids.FluidRegistry.LAVA;
import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

public class MEHatchTransferBehaviorTest {
    private static final HatchRegistry SPECS = new HatchRegistry();
    private final Network network = new Network();

    @BeforeClass public static void init() {
        Bootstrap.register();
        com.shiver.mmceu.core.registry.ResourceTypeRegistry types = new com.shiver.mmceu.core.registry.ResourceTypeRegistry();
        new com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin().registerResources(types);
        AE2CompatPlugin ae2 = new AE2CompatPlugin();
        ae2.registerResources(types);
        ae2.registerHatches(SPECS);
    }

    private static final class Network implements MEGridBridge, MENetworkTransferEndpoint {
        int queries, patterns, itemsSent, fluidSent, gasSent, limit = Integer.MAX_VALUE;
        Runnable listener;
        @Override public boolean powered() { return true; }
        @Override public boolean hasChannels() { return true; }
        @Override public void notifyPatternsChanged() { patterns++; }
        @Override public void setChangeListener(Runnable listener) { this.listener = listener; }
        @Override public ItemStack pullItem(ItemStack request) {
            queries++;
            request.setCount(Math.min(request.getCount(), limit));
            return request;
        }
        @Override public int pushItem(ItemStack offer) {
            queries++;
            int count = Math.min(offer.getCount(), limit);
            itemsSent += count;
            return count;
        }
        @Override public FluidStack pullFluid(FluidStack request) {
            queries++;
            return new FluidStack(request, Math.min(request.amount, limit));
        }
        @Override public int pushFluid(FluidStack offer) {
            queries++;
            int count = Math.min(offer.amount, limit);
            fluidSent += count;
            return count;
        }
        @Override public Object pullGas(Object request) {
            queries++;
            mekanism.api.gas.GasStack gs = (mekanism.api.gas.GasStack) request;
            return new mekanism.api.gas.GasStack(gs.getGas(), Math.min(gs.amount, limit));
        }
        @Override public int pushGas(Object offer) {
            queries++;
            mekanism.api.gas.GasStack gs = (mekanism.api.gas.GasStack) offer;
            int count = Math.min(gs.amount, limit);
            gasSent += count;
            return count;
        }
    }

    private <T extends TileHatch> T connect(T tile) {
        tile.onLoad();
        tile.behavior(MEGridNodeBehavior.class).connect(network, network);
        return tile;
    }

    private TileHatchTickable bus(String name) {
        return connect(new TileHatchTickable(SPECS.getById("mmceu:me_" + name)));
    }

    private TileHatchStatic provider() {
        return connect(new TileHatchStatic(SPECS.getById("mmceu:me_pattern_provider")));
    }

    @Test public void ghostFilterAndRoleApplyWithoutAnotherNetworkEvent() {
        TileHatchTickable tile = bus("item_input");
        FlatItemStorage items = (FlatItemStorage) tile.behavior(StorageBehavior.class).handler();
        tile.setFilter(0, new ItemStack(Items.APPLE), 17);
        tile.update();
        assertEquals(17, items.getStackInSlot(0).getCount());
        tile.setIoRole(com.shiver.mmceu.api.hatch.HatchRole.OUTPUT);
        tile.update();
        assertEquals(17, network.itemsSent);
        assertTrue(items.getStackInSlot(0).isEmpty());
        tile.setFilter(0, ItemStack.EMPTY, 0);
        tile.setIoRole(com.shiver.mmceu.api.hatch.HatchRole.INPUT);
        tile.update();
        assertEquals(2, network.queries);
    }

    @Test public void itemInputSkipsOfflineUnconfiguredFullAndUnchanged() {
        TileHatchTickable tile = bus("item_input");
        MEGridNodeBehavior node = tile.behavior(MEGridNodeBehavior.class);
        MEHatchTransferBehavior transfer = tile.behavior(MEHatchTransferBehavior.class);
        FlatItemStorage items = (FlatItemStorage) tile.behavior(StorageBehavior.class).handler();
        tile.update();
        node.onPowerChanged(false);
        long off = tile.getRevision();
        node.onPowerChanged(false);
        assertEquals(off, tile.getRevision());
        transfer.setItemFilter(0, new ItemStack(Items.APPLE, 500));
        transfer.setItemFilter(1, new ItemStack(Items.DIAMOND, 100));
        tile.update();
        node.onChannelsChanged(false);
        node.onPowerChanged(true);
        tile.update();
        assertEquals(0, network.queries);
        node.onChannelsChanged(true);
        long before = tile.getRevision();
        tile.update();
        assertEquals(2, network.queries);
        assertEquals(before + 1, tile.getRevision());
        assertEquals(500, items.getSlotDirect(0).getCount());
        assertEquals(100, items.getSlotDirect(1).getCount());
        network.listener.run();
        tile.update();
        assertEquals(2, network.queries);
        network.limit = 0;
        items.extractItem(0, 5, false);
        tile.update();
        for (int i = 0; i < 100; i++) tile.update();
        assertEquals(3, network.queries);
        network.limit = 5;
        network.listener.run();
        tile.update();
        assertEquals(4, network.queries);
        assertEquals(500, items.getSlotDirect(0).getCount());
        long connected = tile.getRevision();
        node.disconnect();
        node.disconnect();
        assertNull(network.listener);
        assertEquals(connected + 1, tile.getRevision());
        node.connect(network, network);
        assertNotNull(network.listener);
        tile.onChunkUnload();
        assertNull(network.listener);
        assertFalse(node.online());
    }

    @Test public void outputOnlySendsMatchingStacksAndRetriesAfterNetworkChanges() {
        TileHatchTickable tile = bus("item_output");
        MEHatchTransferBehavior transfer = tile.behavior(MEHatchTransferBehavior.class);
        FlatItemStorage items = (FlatItemStorage) tile.behavior(StorageBehavior.class).handler();
        transfer.setItemFilter(0, new ItemStack(Items.APPLE));
        tile.update();
        items.setStackInSlot(2, new ItemStack(Items.DIAMOND, 10));
        tile.update();
        assertEquals(0, network.queries);
        items.setStackInSlot(0, new ItemStack(Items.APPLE, 6));
        items.setStackInSlot(1, new ItemStack(Items.APPLE, 9));
        network.limit = 4;
        long before = tile.getRevision();
        tile.update();
        tile.update();
        assertEquals(2, network.queries);
        assertEquals(8, network.itemsSent);
        assertEquals(before + 1, tile.getRevision());
        network.limit = 100;
        network.listener.run();
        tile.update();
        assertEquals(15, network.itemsSent);
        assertTrue(transfer.flushResidualsToNetwork());
        assertEquals(25, network.itemsSent);
        tile.update();
        assertEquals(5, network.queries);
    }

    @Test public void fluidFiltersSurviveSaveAndCombineDuplicateRequests() {
        TileHatchTickable tile = bus("fluid_input");
        MEHatchTransferBehavior transfer = tile.behavior(MEHatchTransferBehavior.class);
        transfer.setFluidFilter(0, new FluidStack(WATER, 100));
        transfer.setFluidFilter(1, new FluidStack(WATER, 50));
        transfer.setFluidFilter(2, new FluidStack(LAVA, 200));
        NBTTagCompound nbt = tile.writeToNBT(new NBTTagCompound());
        tile.onChunkUnload();
        TileHatchTickable loaded = new TileHatchTickable(tile.spec());
        loaded.readFromNBT(nbt);
        connect(loaded);
        long before = loaded.getRevision();
        loaded.update();
        assertEquals(before + 1, loaded.getRevision());
        FlatFluidStorage tanks = (FlatFluidStorage) loaded.behavior(StorageBehavior.class).handler();
        assertEquals(150, tanks.getTankDirect(0).amount);
        assertEquals(200, tanks.getTankDirect(1).amount);
        network.listener.run();
        loaded.update();
        assertEquals(2, network.queries);
        TileHatchTickable output = bus("fluid_output");
        FlatFluidStorage out = (FlatFluidStorage) output.behavior(StorageBehavior.class).handler();
        out.fill(new FluidStack(WATER, 400), true);
        out.fill(new FluidStack(LAVA, 300), true);
        // Unconfigured ME fluid output bus automatically exports all buffered fluids without manual flush.
        output.update();
        output.update();
        assertEquals(700, network.fluidSent);
        assertEquals(4, network.queries);
        assertNull(out.getTankDirect(0));
        assertNull(out.getTankDirect(1));

        // Explicit filter restricts auto-export to matching fluids while leaving others for explicit flush.
        MEHatchTransferBehavior send = output.behavior(MEHatchTransferBehavior.class);
        send.setFluidFilter(0, new FluidStack(LAVA, 1));
        out.fill(new FluidStack(WATER, 400), true);
        out.fill(new FluidStack(LAVA, 300), true);
        output.update();
        assertEquals(1000, network.fluidSent);
        assertEquals(400, out.getTankDirect(0).amount);
        assertTrue(send.flushResidualsToNetwork());
        assertEquals(1400, network.fluidSent);
        output.update();
        assertEquals(6, network.queries);
    }

    @Test public void unconfiguredItemOutputAutoExportsAndStopsPollingWhenEmpty() {
        TileHatchTickable tile = bus("item_output");
        FlatItemStorage items = (FlatItemStorage) tile.behavior(StorageBehavior.class).handler();
        tile.update();
        tile.update();
        assertEquals(0, network.queries);
        items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 12));
        items.setStackInSlot(5, new ItemStack(Items.GOLD_INGOT, 8));
        network.limit = 10;
        tile.update();
        tile.update();
        assertEquals(2, network.queries);
        assertEquals(18, network.itemsSent);
        assertEquals(2, items.getSlotDirect(0).getCount());
        assertTrue(items.getSlotDirect(5).isEmpty());
        network.limit = Integer.MAX_VALUE;
        network.listener.run();
        tile.update();
        tile.update();
        assertEquals(3, network.queries);
        assertEquals(20, network.itemsSent);
        assertTrue(items.getSlotDirect(0).isEmpty());
    }

    @Test public void meGasOutputAutoExportsWithoutFilterAndRespectsExplicitFilter() {
        mekanism.api.gas.Gas hydrogen = mekanism.api.gas.GasRegistry.getGas("mmceu_test_h2");
        if (hydrogen == null) hydrogen = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu_test_h2", 0xFFFFFF));
        mekanism.api.gas.Gas oxygen = mekanism.api.gas.GasRegistry.getGas("mmceu_test_o2");
        if (oxygen == null) oxygen = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu_test_o2", 0x80C0FF));

        TileHatchTickable input = bus("gas_input");
        MEGasTransferBehavior pull = input.behavior(MEGasTransferBehavior.class);
        com.shiver.mmceu.compat.mekanism.FlatGasStorage inStore =
                input.findStorageHandler(com.shiver.mmceu.compat.mekanism.FlatGasStorage.class);
        input.update();
        assertEquals(0, network.queries);
        pull.setGasFilter(0, new mekanism.api.gas.GasStack(hydrogen, 250));
        input.update();
        assertEquals(250, inStore.stored(hydrogen));

        TileHatchTickable output = bus("gas_output");
        MEGasTransferBehavior push = output.behavior(MEGasTransferBehavior.class);
        com.shiver.mmceu.compat.mekanism.FlatGasStorage outStore =
                output.findStorageHandler(com.shiver.mmceu.compat.mekanism.FlatGasStorage.class);
        outStore.fill(hydrogen, 300, true);
        outStore.fill(oxygen, 200, true);
        output.update();
        output.update();
        assertEquals(500, network.gasSent);
        assertEquals(0, outStore.stored(hydrogen));
        assertEquals(0, outStore.stored(oxygen));

        push.setGasFilter(0, new mekanism.api.gas.GasStack(oxygen, 1));
        outStore.fill(hydrogen, 150, true);
        outStore.fill(oxygen, 100, true);
        output.update();
        assertEquals(600, network.gasSent);
        assertEquals(150, outStore.stored(hydrogen));
        assertEquals(0, outStore.stored(oxygen));
        assertTrue(push.flushResidualsToNetwork());
        assertEquals(750, network.gasSent);
        assertEquals(0, outStore.stored(hydrogen));

        PatternMirrorTile mirror = new PatternMirrorTile(SPECS.getById("mmceu:me_pattern_mirror_image"));
        MEPatternMirrorBehavior mirrorBehavior = mirror.behavior(MEPatternMirrorBehavior.class);
        net.minecraft.util.math.BlockPos targetPos = new net.minecraft.util.math.BlockPos(12, 64, -34);
        mirrorBehavior.setProviderPos(targetPos);
        NBTTagCompound saved = mirror.writeToNBT(new NBTTagCompound());
        PatternMirrorTile restored = new PatternMirrorTile(SPECS.getById("mmceu:me_pattern_mirror_image"));
        restored.readFromNBT(saved);
        assertEquals(targetPos, restored.behavior(MEPatternMirrorBehavior.class).providerPos());
    }

    @Test public void patternsPublishOnReconnectAndPushIsAtomicEvenInsideOuterBatch() {
        TileHatchStatic tile = provider();
        MEPatternProviderBehavior behavior = tile.behavior(MEPatternProviderBehavior.class);
        MEGridNodeBehavior node = tile.behavior(MEGridNodeBehavior.class);
        node.onChannelsChanged(false);
        behavior.table().setPattern(1, "a");
        behavior.table().setPattern(2, "b");
        assertEquals(1, network.patterns);
        List<ItemStack> ingredients = singletonList(new ItemStack(Items.APPLE, 7));
        assertFalse(behavior.pushPattern(1, "a", ingredients, emptyList()));
        node.onChannelsChanged(true);
        assertEquals(2, network.patterns);
        assertFalse(behavior.pushPattern(1, "b", ingredients, emptyList()));
        assertFalse(behavior.pushPattern(1, "a", emptyList(), emptyList()));
        assertTrue(behavior.setMode(SMART_BLOCKING));
        List<FluidStack> full = new ArrayList<>();
        for (int i = 0; i < 37; i++) full.add(new FluidStack(WATER, Integer.MAX_VALUE));
        long before = tile.getRevision();
        assertFalse(behavior.pushPattern(1, "a", ingredients, full));
        assertTrue(behavior.table().isEmpty());
        assertEquals(before, tile.getRevision());
        AtomicInteger changes = new AtomicInteger();
        tile.subscribe((revision, mask) -> changes.set(mask));
        tile.batchChanges(() -> assertTrue(behavior.pushPattern(1, "a", ingredients,
                Arrays.asList(new FluidStack(WATER, 40), new FluidStack(LAVA, 30)))));
        assertEquals(before + 1, tile.getRevision());
        assertEquals(ResourceMask.ITEM | ResourceMask.FLUID, changes.get());
        assertFalse(behavior.pushPattern(2, "b", ingredients, emptyList()));
        assertTrue(behavior.pushPattern(1, "a", ingredients, emptyList()));
        assertEquals(14, behavior.table().sharedItems().getSlotDirect(0).getCount());
        assertEquals("a", behavior.state().currentPattern());
        behavior.table().sharedItems().extractItem(0, 14, false);
        behavior.table().sharedFluids().drain(40, true);
        behavior.table().sharedFluids().drain(30, true);
        assertNull(behavior.state().currentPattern());
        assertTrue(behavior.pushPattern(2, "b", ingredients, emptyList()));
    }

    @Test public void isolatedAndSharedResidualsReturnWithoutLosingPartialRemainders() {
        TileHatchStatic tile = provider();
        MEPatternProviderBehavior behavior = tile.behavior(MEPatternProviderBehavior.class);
        behavior.setMode(ISOLATED);
        PatternSlotTable table = behavior.table();
        table.setPattern(0, "a");
        table.setPattern(2, "b");
        assertTrue(behavior.pushPattern(0, "a", singletonList(new ItemStack(Items.APPLE, 7)),
                singletonList(new FluidStack(WATER, 19))));
        assertTrue(behavior.pushPattern(2, "b", singletonList(new ItemStack(Items.DIAMOND, 6)), emptyList()));
        table.sharedItems().setStackInSlot(0, new ItemStack(Items.COAL, 10));
        List<IItemHandler> view = new ArrayList<>();
        behavior.collectSlotHandlers(0, BuiltinResources.ITEM, view);
        assertEquals(2, view.size());
        assertSame(Items.APPLE, view.get(0).getStackInSlot(0).getItem());
        assertSame(Items.COAL, view.get(1).getStackInSlot(0).getItem());
        table.removePattern(0);
        network.limit = 3;
        behavior.state().onRecipeStarted(0);
        long before = tile.getRevision();
        assertFalse(behavior.flushResidualsToNetwork());
        assertEquals(before + 1, tile.getRevision());
        assertTrue(behavior.state().returning());
        assertEquals(4, table.get(0).itemStorage().getSlotDirect(0).getCount());
        assertEquals(16, table.get(0).fluidStorage().getTankDirect(0).amount);
        assertEquals(9, network.itemsSent);
        network.limit = 100;
        before = tile.getRevision();
        assertTrue(tile.behavior(MEHatchTransferBehavior.class).flushResidualsToNetwork());
        assertEquals(before + 1, tile.getRevision());
        assertEquals(23, network.itemsSent);
        assertEquals(19, network.fluidSent);
        assertFalse(behavior.state().returning());
        assertFalse(behavior.state().running(0));
        assertNull(table.get(0));
        assertEquals("b", table.pattern(2));
        assertTrue(table.isEmpty());
    }

    @Test public void patternMirrorSubscribesToProviderAndRebuildsBusIndexOnRebind() {
        net.minecraft.util.math.BlockPos providerPos = new net.minecraft.util.math.BlockPos(10, 64, 20);
        net.minecraft.util.math.BlockPos mirrorPos = new net.minecraft.util.math.BlockPos(12, 64, 20);
        TileHatchStatic providerTile = provider();
        PatternMirrorTile mirrorTile = new PatternMirrorTile(SPECS.getById("mmceu:me_pattern_mirror_image"));

        net.minecraft.world.World stubWorld = new net.minecraft.world.World(
                new net.minecraft.world.storage.SaveHandlerMP(),
                new net.minecraft.world.storage.WorldInfo(new NBTTagCompound()),
                new net.minecraft.world.WorldProviderSurface(),
                new net.minecraft.profiler.Profiler(), false) {
            @Override protected net.minecraft.world.chunk.IChunkProvider createChunkProvider() { return null; }
            @Override protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) { return true; }
            @Override public boolean isBlockLoaded(net.minecraft.util.math.BlockPos pos) { return true; }
            @Override public net.minecraft.block.state.IBlockState getBlockState(net.minecraft.util.math.BlockPos pos) {
                return net.minecraft.init.Blocks.AIR.getDefaultState();
            }
            @Override public void markChunkDirty(net.minecraft.util.math.BlockPos pos, net.minecraft.tileentity.TileEntity tile) {}
            @Override public net.minecraft.tileentity.TileEntity getTileEntity(net.minecraft.util.math.BlockPos pos) {
                if (providerPos.equals(pos)) return providerTile;
                if (mirrorPos.equals(pos)) return mirrorTile;
                return null;
            }
        };
        providerTile.setWorld(stubWorld);
        providerTile.setPos(providerPos);
        mirrorTile.setWorld(stubWorld);
        mirrorTile.setPos(mirrorPos);
        mirrorTile.onLoad();

        // Bind mirror into a Controller's HatchBusIndex BEFORE binding it to the provider.
        com.shiver.mmceu.core.registry.ResourceTypeRegistry types = new com.shiver.mmceu.core.registry.ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        AtomicInteger wakeups = new AtomicInteger();
        try (com.shiver.mmceu.machine.ControllerFixture f = new com.shiver.mmceu.machine.ControllerFixture(1, 1, 6)) {
            com.shiver.mmceu.structure.StructureBlueprint bp = com.shiver.mmceu.structure.StructureBlueprint.builder()
                    .slot(1, 0, 0, com.shiver.mmceu.api.structure.BlockMatcher.wildcard(net.minecraft.init.Blocks.STONE),
                            com.shiver.mmceu.api.structure.FunctionalSlotKind.HATCH).build();
            com.shiver.mmceu.machine.TileController ctrl = new com.shiver.mmceu.machine.TileController(
                    new com.shiver.mmceu.structure.MachineDefinition(f.definition.meta, bp, f.definition.behavior, f.definition.visual),
                    net.minecraft.util.EnumFacing.NORTH, f.types, new com.shiver.mmceu.machine.ControllerFixture.Driver());
            com.shiver.mmceu.api.structure.StructureAccess world = new com.shiver.mmceu.api.structure.StructureAccess() {
                public boolean isChunkLoaded(int x, int z) { return true; }
                public net.minecraft.block.state.IBlockState getBlockState(int x, int y, int z) { return f.getBlockState(x, y, z); }
                public NBTTagCompound getTileNbt(int x, int y, int z) { return null; }
                public Object getTileEntity(int x, int y, int z) { return mirrorTile; }
            };
            ctrl.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) assertTrue(f.validator.tick(world) > 0);
            assertEquals(mirrorTile.physicalHatchId(), ctrl.sharedHatchIds()[0]);
            long beforeRouting = ctrl.hatches().routingVersion();

            // Memory Card binds the mirror to the provider while the machine is already formed.
            mirrorTile.behavior(MEPatternMirrorBehavior.class).setProviderPos(providerPos);
            assertEquals(providerTile.physicalHatchId(), ctrl.sharedHatchIds()[0]);
            assertTrue("Binding mirror must rebuild HatchBusIndex buckets",
                    ctrl.hatches().routingVersion() > beforeRouting);

            // AE2 pushes a pattern into the provider -> mirror MUST forward revision and wake up the controller.
            MEPatternProviderBehavior providerBehavior = providerTile.behavior(MEPatternProviderBehavior.class);
            providerBehavior.table().setPattern(0, "mirrored_recipe");
            long mirrorRevBefore = mirrorTile.getRevision();
            mirrorTile.subscribe((rev, mask) -> wakeups.incrementAndGet());
            assertTrue(providerBehavior.pushPattern(0, "mirrored_recipe",
                    singletonList(new ItemStack(Items.APPLE, 4)), emptyList()));
            assertTrue("Mirror revision must advance when provider receives pattern",
                    mirrorTile.getRevision() > mirrorRevBefore);
            assertTrue("Mirror listener must fire when provider receives pattern", wakeups.get() > 0);

            // Clean detach on unload stops forwarding.
            int beforeUnload = wakeups.get();
            mirrorTile.onChunkUnload();
            providerBehavior.table().sharedItems().extractItem(0, 4, false);
            assertEquals(beforeUnload, wakeups.get());
            ctrl.detach();
        }
    }
}
