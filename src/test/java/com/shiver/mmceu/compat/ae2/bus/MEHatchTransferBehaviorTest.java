package com.shiver.mmceu.compat.ae2.bus;

import static com.shiver.mmceu.compat.ae2.pattern.PatternBlockingStateMachine.Mode.*;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static net.minecraftforge.fluids.FluidRegistry.LAVA;
import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.ae2.MEGridBridge;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternMirrorBehavior;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior;
import com.shiver.mmceu.compat.ae2.pattern.PatternMirrorTile;
import com.shiver.mmceu.compat.ae2.pattern.PatternSlotTable;
import com.shiver.mmceu.compat.mekanism.FlatGasStorage;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.PendingItemDrops;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.items.IItemHandler;
import org.junit.BeforeClass;
import org.junit.Test;

public class MEHatchTransferBehaviorTest {
    private static final HatchRegistry SPECS = new HatchRegistry();
    private final Network network = new Network();

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        com.shiver.mmceu.core.registry.ResourceTypeRegistry types =
                new com.shiver.mmceu.core.registry.ResourceTypeRegistry();
        new com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin().registerResources(types);
        AE2CompatPlugin ae2 = new AE2CompatPlugin();
        ae2.registerResources(types);
        ae2.registerHatches(SPECS);
    }

    private static final class Network implements MEGridBridge, MENetworkTransferEndpoint {
        int queries, patterns, itemsSent, fluidSent, gasSent, limit = Integer.MAX_VALUE;
        Runnable listener;
        boolean substituteFluid;
        Gas substituteGas;

        @Override
        public boolean powered() {
            return true;
        }

        @Override
        public boolean hasChannels() {
            return true;
        }

        @Override
        public void notifyPatternsChanged() {
            patterns++;
        }

        @Override
        public void setChangeListener(Runnable listener) {
            this.listener = listener;
        }

        @Override
        public ItemStack pullItem(ItemStack request) {
            queries++;
            request.setCount(Math.min(request.getCount(), limit));
            return request;
        }

        @Override
        public int pushItem(ItemStack offer) {
            queries++;
            int count = Math.min(offer.getCount(), limit);
            itemsSent += count;
            return count;
        }

        @Override
        public FluidStack pullFluid(FluidStack request) {
            queries++;
            if (substituteFluid) return new FluidStack(LAVA, request.amount);
            return new FluidStack(request, Math.min(request.amount, limit));
        }

        @Override
        public int pushFluid(FluidStack offer) {
            queries++;
            int count = Math.min(offer.amount, limit);
            fluidSent += count;
            return count;
        }

        @Override
        public Object pullGas(Object request) {
            queries++;
            mekanism.api.gas.GasStack gs = (mekanism.api.gas.GasStack) request;
            if (substituteGas != null) return new GasStack(substituteGas, gs.amount);
            return new mekanism.api.gas.GasStack(gs.getGas(), Math.min(gs.amount, limit));
        }

        @Override
        public int pushGas(Object offer) {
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

    @Test
    public void savedMufflerDrainsEveryTickAfterReloadWithoutDuplicatingItems() {
        var original = new TileHatchTickable(SPECS.getById("mmceu:muffler_hatch_me"));
        var saved = original.behavior(MEMufflerBehavior.class);
        saved.handler().setStackInSlot(12, new ItemStack(Items.COAL, 3));
        var restored = new TileHatchTickable(original.spec()) {
            long tick = 7;

            @Override
            public long currentTick() {
                return tick++;
            }
        };
        restored.readFromNBT(original.writeToNBT(new net.minecraft.nbt.NBTTagCompound()));
        var hatch = restored.behavior(MEMufflerBehavior.class);
        assertFalse(hatch.online());
        restored.update();
        assertEquals(3, hatch.handler().getStackInSlot(12).getCount());
        network.limit = 1;
        connect(restored);
        for (int i = 1; i <= 3; i++) {
            restored.update();
            assertEquals(i, network.itemsSent);
            assertEquals(3 - i, hatch.handler().getStackInSlot(12).getCount());
        }
        restored.update();
        assertEquals(3, network.itemsSent);
    }

    @Test
    public void meMufflerPrefersNetworkAndDrainsLocalFallbackAfterReconnection() {
        var config = com.shiver.mmceu.core.config.MMCEUConfig.current.muffler;
        String previous = config.byproductItem;
        double chance = config.meByproductChance;
        try {
            config.byproductItem = "minecraft:coal";
            config.meByproductChance = 1;
            var tile = connect(new TileHatchTickable(SPECS.getById("mmceu:muffler_hatch_me")));
            var exhaust = tile.behavior(MEMufflerBehavior.class);
            assertTrue(exhaust.online());
            assertFalse(exhaust.obstructed());
            exhaust.completed();
            assertEquals(1, network.itemsSent);
            assertTrue(exhaust.handler().getStackInSlot(0).isEmpty());
            network.limit = 0;
            exhaust.completed();
            tile.behavior(MEGridNodeBehavior.class).onPowerChanged(false);
            network.limit = 1;
            exhaust.completed();
            tile.update();
            assertEquals(2, exhaust.handler().getStackInSlot(0).getCount());
            assertEquals(1, network.itemsSent);
            tile.behavior(MEGridNodeBehavior.class).onPowerChanged(true);
            tile.update();
            assertEquals(1, exhaust.handler().getStackInSlot(0).getCount());
            tile.update();
            assertTrue(exhaust.handler().getStackInSlot(0).isEmpty());
            assertEquals(3, network.itemsSent);
        } finally {
            config.byproductItem = previous;
            config.meByproductChance = chance;
        }
    }

    @Test
    public void rejectedMufflerWaitsForLocalStorageOrGridChanges() {
        var tile = connect(new MEHatchTile(SPECS.getById("mmceu:muffler_hatch_me")));
        var node = tile.behavior(MEGridNodeBehavior.class);
        var exhaust = tile.behavior(MEMufflerBehavior.class);
        assertTrue(exhaust.online());
        assertEquals(appeng.api.util.AECableType.COVERED, tile.getCableConnectionType(null));
        assertFalse(node.connection().poweredInsert);
        assertFalse(node.connection().gasBridge);
        var buffer = exhaust.handler();
        for (int slot = 0; slot < buffer.getSlots(); ++slot) {
            buffer.setStackInSlot(slot, new ItemStack(Items.COAL, 64));
        }
        network.limit = 0;
        for (int i = 0; i < 200; ++i) tile.update();
        assertEquals(16, network.queries);
        assertTrue(exhaust.full());
        buffer.extractItem(0, 1, false);
        tile.update();
        assertEquals(32, network.queries);
        network.limit = 1;
        network.listener.run();
        tile.update();
        assertEquals(16, network.itemsSent);
        tile.update();
        assertEquals(32, network.itemsSent);
        node.onChannelsChanged(false);
        tile.update();
        assertFalse(exhaust.online());
        assertEquals(32, network.itemsSent);
        node.onChannelsChanged(true);
        network.limit = 64;
        tile.update();
        assertEquals(16 * 64 - 1, network.itemsSent);
        assertEquals(80, network.queries);
        network.listener.run();
        tile.update();
        node.disconnect();
        tile.update();
        assertFalse(exhaust.online());
        assertEquals(80, network.queries);
    }

    @Test
    public void missingGridBehaviorKeepsTheMufflerBufferIntact() {
        var spec = com.shiver.mmceu.hatch.builtin.BuiltinHatches.muffler(
                        com.shiver.mmceu.hatch.behavior.MufflerBehavior.Size.ME)
                .behavior(MEMufflerBehavior::new)
                .build();
        var tile = new TileHatchTickable(spec);
        var exhaust = tile.behavior(MEMufflerBehavior.class);
        assertFalse(exhaust.online());
        exhaust.handler().setStackInSlot(0, new ItemStack(Items.COAL, 8));
        tile.update();
        assertEquals(8, exhaust.handler().getSlotDirect(0).getCount());
    }

    @Test
    public void ghostFilterAndRoleApplyWithoutAnotherNetworkEvent() {
        TileHatchTickable tile = bus("item_input");
        FlatItemStorage items =
                (FlatItemStorage) tile.behavior(StorageBehavior.class).handler();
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

    @Test
    public void itemInputSkipsOfflineUnconfiguredFullAndUnchanged() {
        TileHatchTickable tile = bus("item_input");
        MEGridNodeBehavior node = tile.behavior(MEGridNodeBehavior.class);
        MEHatchTransferBehavior transfer = tile.behavior(MEHatchTransferBehavior.class);
        FlatItemStorage items =
                (FlatItemStorage) tile.behavior(StorageBehavior.class).handler();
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
        for (int i = 0; i < 100; i++) {
            tile.update();
        }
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

    @Test
    public void outputOnlySendsMatchingStacksAndRetriesAfterNetworkChanges() {
        TileHatchTickable tile = bus("item_output");
        MEHatchTransferBehavior transfer = tile.behavior(MEHatchTransferBehavior.class);
        FlatItemStorage items =
                (FlatItemStorage) tile.behavior(StorageBehavior.class).handler();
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

    @Test
    public void fluidFiltersSurviveSaveAndCombineDuplicateRequests() {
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
        FlatFluidStorage tanks =
                (FlatFluidStorage) loaded.behavior(StorageBehavior.class).handler();
        assertEquals(150, tanks.getTankDirect(0).amount);
        assertEquals(200, tanks.getTankDirect(1).amount);
        network.listener.run();
        loaded.update();
        assertEquals(2, network.queries);
        TileHatchTickable output = bus("fluid_output");
        FlatFluidStorage out =
                (FlatFluidStorage) output.behavior(StorageBehavior.class).handler();
        out.fill(new FluidStack(WATER, 400), true);
        out.fill(new FluidStack(LAVA, 300), true);
        output.update();
        output.update();
        assertEquals(700, network.fluidSent);
        assertEquals(4, network.queries);
        assertNull(out.getTankDirect(0));
        assertNull(out.getTankDirect(1));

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

    @Test
    public void unconfiguredItemOutputAutoExportsAndStopsPollingWhenEmpty() {
        TileHatchTickable tile = bus("item_output");
        FlatItemStorage items =
                (FlatItemStorage) tile.behavior(StorageBehavior.class).handler();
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

    @Test
    public void meGasOutputAutoExportsWithoutFilterAndRespectsExplicitFilter() {
        mekanism.api.gas.Gas hydrogen = mekanism.api.gas.GasRegistry.getGas("mmceu_test_h2");
        if (hydrogen == null) {
            hydrogen = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu_test_h2", 0xFFFFFF));
        }
        mekanism.api.gas.Gas oxygen = mekanism.api.gas.GasRegistry.getGas("mmceu_test_o2");
        if (oxygen == null) {
            oxygen = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu_test_o2", 0x80C0FF));
        }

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

    @Test
    public void patternsPublishOnReconnectAndPushIsAtomicEvenInsideOuterBatch() {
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
        for (int i = 0; i < 37; i++) {
            full.add(new FluidStack(WATER, Integer.MAX_VALUE));
        }
        long before = tile.getRevision();
        assertFalse(behavior.pushPattern(1, "a", ingredients, full));
        assertTrue(behavior.table().isEmpty());
        assertEquals(before, tile.getRevision());
        AtomicInteger changes = new AtomicInteger();
        tile.subscribe((revision, mask) -> changes.set(mask));
        tile.batchChanges(() -> assertTrue(behavior.pushPattern(
                1, "a", ingredients, Arrays.asList(new FluidStack(WATER, 40), new FluidStack(LAVA, 30)))));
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

    @Test
    public void isolatedAndSharedResidualsReturnWithoutLosingPartialRemainders() {
        TileHatchStatic tile = provider();
        MEPatternProviderBehavior behavior = tile.behavior(MEPatternProviderBehavior.class);
        behavior.setMode(ISOLATED);
        PatternSlotTable table = behavior.table();
        table.setPattern(0, "a");
        table.setPattern(2, "b");
        assertTrue(behavior.pushPattern(
                0, "a", singletonList(new ItemStack(Items.APPLE, 7)), singletonList(new FluidStack(WATER, 19))));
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

    @Test
    public void patternMirrorSubscribesToProviderAndRebuildsBusIndexOnRebind() {
        net.minecraft.util.math.BlockPos providerPos = new net.minecraft.util.math.BlockPos(10, 64, 20);
        net.minecraft.util.math.BlockPos mirrorPos = new net.minecraft.util.math.BlockPos(12, 64, 20);
        TileHatchStatic providerTile = provider();
        PatternMirrorTile mirrorTile = new PatternMirrorTile(SPECS.getById("mmceu:me_pattern_mirror_image"));

        net.minecraft.world.World stubWorld =
                new net.minecraft.world.World(
                        new net.minecraft.world.storage.SaveHandlerMP(),
                        new net.minecraft.world.storage.WorldInfo(new NBTTagCompound()),
                        new net.minecraft.world.WorldProviderSurface(),
                        new net.minecraft.profiler.Profiler(),
                        false) {
                    @Override
                    protected net.minecraft.world.chunk.IChunkProvider createChunkProvider() {
                        return null;
                    }

                    @Override
                    protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
                        return true;
                    }

                    @Override
                    public boolean isBlockLoaded(net.minecraft.util.math.BlockPos pos) {
                        return true;
                    }

                    @Override
                    public net.minecraft.block.state.IBlockState getBlockState(net.minecraft.util.math.BlockPos pos) {
                        return net.minecraft.init.Blocks.AIR.getDefaultState();
                    }

                    @Override
                    public void markChunkDirty(
                            net.minecraft.util.math.BlockPos pos, net.minecraft.tileentity.TileEntity tile) {}

                    @Override
                    public net.minecraft.tileentity.TileEntity getTileEntity(net.minecraft.util.math.BlockPos pos) {
                        if (providerPos.equals(pos)) {
                            return providerTile;
                        }
                        if (mirrorPos.equals(pos)) {
                            return mirrorTile;
                        }
                        return null;
                    }
                };
        providerTile.setWorld(stubWorld);
        providerTile.setPos(providerPos);
        mirrorTile.setWorld(stubWorld);
        mirrorTile.setPos(mirrorPos);
        mirrorTile.onLoad();

        com.shiver.mmceu.core.registry.ResourceTypeRegistry types =
                new com.shiver.mmceu.core.registry.ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        AtomicInteger wakeups = new AtomicInteger();
        try (com.shiver.mmceu.machine.ControllerFixture f = new com.shiver.mmceu.machine.ControllerFixture(1, 1, 6)) {
            com.shiver.mmceu.structure.spec.StructureBlueprint bp =
                    com.shiver.mmceu.structure.spec.StructureBlueprint.builder()
                            .slot(
                                    1,
                                    0,
                                    0,
                                    com.shiver.mmceu.api.structure.BlockMatcher.wildcard(
                                            net.minecraft.init.Blocks.STONE),
                                    com.shiver.mmceu.api.structure.FunctionalSlotKind.HATCH)
                            .build();
            com.shiver.mmceu.machine.TileController ctrl = new com.shiver.mmceu.machine.TileController(
                    new com.shiver.mmceu.structure.spec.MachineDefinition(
                            f.definition.meta, bp, f.definition.behavior, f.definition.visual),
                    net.minecraft.util.EnumFacing.NORTH,
                    f.types,
                    new com.shiver.mmceu.machine.ControllerFixture.Driver());
            com.shiver.mmceu.api.structure.StructureAccess world =
                    new com.shiver.mmceu.api.structure.StructureAccess() {
                        public boolean isChunkLoaded(int x, int z) {
                            return true;
                        }

                        public net.minecraft.block.state.IBlockState getBlockState(int x, int y, int z) {
                            return f.getBlockState(x, y, z);
                        }

                        public NBTTagCompound getTileNbt(int x, int y, int z) {
                            return null;
                        }

                        public Object getTileEntity(int x, int y, int z) {
                            return mirrorTile;
                        }
                    };
            ctrl.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) {
                assertTrue(f.validator.tick(world) > 0);
            }
            assertEquals(mirrorTile.physicalHatchId(), ctrl.sharedHatchIds()[0]);
            long beforeRouting = ctrl.hatches().routingVersion();

            mirrorTile.behavior(MEPatternMirrorBehavior.class).setProviderPos(providerPos);
            assertEquals(providerTile.physicalHatchId(), ctrl.sharedHatchIds()[0]);
            assertTrue(
                    "Binding mirror must rebuild HatchBusIndex buckets",
                    ctrl.hatches().routingVersion() > beforeRouting);

            MEPatternProviderBehavior providerBehavior = providerTile.behavior(MEPatternProviderBehavior.class);
            providerBehavior.table().setPattern(0, "mirrored_recipe");
            long mirrorRevBefore = mirrorTile.getRevision();
            mirrorTile.subscribe((rev, mask) -> wakeups.incrementAndGet());
            assertTrue(providerBehavior.pushPattern(
                    0, "mirrored_recipe", singletonList(new ItemStack(Items.APPLE, 4)), emptyList()));
            assertTrue(
                    "Mirror revision must advance when provider receives pattern",
                    mirrorTile.getRevision() > mirrorRevBefore);
            assertTrue("Mirror listener must fire when provider receives pattern", wakeups.get() > 0);

            int beforeUnload = wakeups.get();
            mirrorTile.onChunkUnload();
            providerBehavior.table().sharedItems().extractItem(0, 4, false);
            assertEquals(beforeUnload, wakeups.get());
            ctrl.detach();
        }
    }

    @Test
    public void inputReturnsOldItemsBeforeReplacementAndSleepsAfterLastReturn() {
        TileHatchTickable tile = bus("item_input");
        FlatItemStorage items = tile.findStorageHandler(FlatItemStorage.class);
        tile.setFilter(0, new ItemStack(Items.APPLE), 500);
        tile.update();
        tile.setFilter(0, new ItemStack(Items.APPLE), 100);
        tile.update();
        assertEquals(400, network.itemsSent);
        assertEquals(100, items.getSlotDirect(0).getCount());

        network.limit = 30;
        tile.setFilter(0, new ItemStack(Items.COAL), 25);
        tile.update();
        assertEquals(Items.APPLE, items.getSlotDirect(0).getItem());
        assertEquals(70, items.getSlotDirect(0).getCount());
        for (int i = 0; i < 3; i++) {
            tile.update();
        }
        assertEquals(500, network.itemsSent);
        assertEquals(Items.COAL, items.getSlotDirect(0).getItem());
        assertEquals(25, items.getSlotDirect(0).getCount());

        network.limit = 0;
        tile.setFilter(0, ItemStack.EMPTY, 0);
        tile.update();
        assertEquals(25, items.getSlotDirect(0).getCount());
        int blocked = network.queries;
        tile.update();
        assertEquals(blocked, network.queries);
        network.limit = 100;
        network.listener.run();
        tile.update();
        assertTrue(items.getSlotDirect(0).isEmpty());
        assertEquals(525, network.itemsSent);
        network.listener.run();
        tile.update();
        assertEquals(blocked + 1, network.queries);
    }

    @Test
    public void fluidReturnCombinesDuplicateTargetsAndFreesTanksBeforeRefill() {
        TileHatchTickable tile = bus("fluid_input");
        MEHatchTransferBehavior transfer = tile.behavior(MEHatchTransferBehavior.class);
        FlatFluidStorage tanks = tile.findStorageHandler(FlatFluidStorage.class);
        transfer.setFluidFilter(0, new FluidStack(WATER, 200000));
        transfer.setFluidFilter(1, new FluidStack(WATER, 56000));
        tile.update();
        assertEquals(256000, tanks.getTankDirect(0).amount);
        transfer.setFluidFilter(0, new FluidStack(WATER, 1000));
        tile.update();
        assertEquals(199000, network.fluidSent);
        assertEquals(57000, tanks.getTankDirect(0).amount);
        transfer.setFluidFilter(0, new FluidStack(LAVA, 1000));
        transfer.setFluidFilter(1, null);
        tile.update();
        assertEquals(256000, network.fluidSent);
        assertSame(LAVA, tanks.getTankDirect(0).getFluid());
        network.limit = 600;
        transfer.setFluidFilter(0, null);
        tile.update();
        assertEquals(400, tanks.getTankDirect(0).amount);
        tile.update();
        assertNull(tanks.getTankDirect(0));
        assertEquals(257000, network.fluidSent);
        int queries = network.queries;
        network.listener.run();
        tile.update();
        assertEquals(queries, network.queries);
    }

    @Test
    public void gasReturnCombinesDuplicateTargetsAndDrainsResidualsOnClear() {
        Gas first = GasRegistry.register(new Gas("mmceu_return_a", 0xABCDEF));
        Gas second = GasRegistry.register(new Gas("mmceu_return_b", 0x123456));
        TileHatchTickable tile = bus("gas_input");
        MEGasTransferBehavior transfer = tile.behavior(MEGasTransferBehavior.class);
        FlatGasStorage tanks = tile.findStorageHandler(FlatGasStorage.class);
        transfer.setGasFilter(0, new GasStack(first, 200000));
        transfer.setGasFilter(1, new GasStack(first, 56000));
        tile.update();
        assertEquals(256000, tanks.stored(first));
        transfer.setGasFilter(0, new GasStack(first, 4000));
        tile.update();
        assertEquals(196000, network.gasSent);
        assertEquals(60000, tanks.stored(first));
        transfer.setGasFilter(0, new GasStack(second, 2500));
        transfer.setGasFilter(1, null);
        tile.update();
        assertEquals(256000, network.gasSent);
        assertEquals(0, tanks.stored(first));
        assertEquals(2500, tanks.stored(second));
        network.limit = 2000;
        transfer.setGasFilter(0, null);
        tile.update();
        assertEquals(500, tanks.stored(second));
        tile.update();
        assertEquals(258500, network.gasSent);
        assertEquals(0, tanks.amount());
        int queries = network.queries;
        network.listener.run();
        tile.update();
        assertEquals(queries, network.queries);
    }

    private static final class DropWorld extends World {
        final List<ItemStack> dropped = new ArrayList<>();

        DropWorld() {
            super(null, new WorldInfo(new NBTTagCompound()), new WorldProviderSurface(), new Profiler(), false);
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
        public boolean spawnEntity(Entity entity) {
            ItemStack stack = ((EntityItem) entity).getItem();
            assertTrue(stack.getCount() > 0 && stack.getCount() <= stack.getMaxStackSize());
            dropped.add(stack.copy());
            return true;
        }
    }

    @Test
    public void breakingBusFlushesOnlineAndDropsOnlyTheUnacceptedRemainderOnce() {
        DropWorld world = new DropWorld();
        MEHatchTile tile = new MEHatchTile(SPECS.getById("mmceu:me_item_output"));
        MEGridNodeBehavior node = tile.behavior(MEGridNodeBehavior.class);
        node.connect(network, network);
        FlatItemStorage items = tile.findStorageHandler(FlatItemStorage.class);
        tile.setFilter(0, new ItemStack(Items.COAL), 1);
        items.setStackInSlot(0, new ItemStack(Items.APPLE, 300000));
        assertTrue(tile.preservesNbtOnDrop());
        assertTrue(tile.hasDropNbtData());
        tile.dropContents(world, BlockPos.ORIGIN);
        assertEquals(0, network.itemsSent);
        assertTrue(world.dropped.isEmpty());
        assertEquals(300000, items.getSlotDirect(0).getCount());

        com.shiver.mmceu.hatch.BlockHatch block = new com.shiver.mmceu.hatch.BlockHatch(tile.spec());
        ItemStack dropped = block.createDropStack(tile);
        assertTrue(dropped.hasTagCompound());
        MEHatchTile restored = new MEHatchTile(tile.spec());
        restored.readDropNbt(dropped.getTagCompound());
        assertEquals(
                300000,
                restored.findStorageHandler(FlatItemStorage.class)
                        .getSlotDirect(0)
                        .getCount());
    }

    @Test
    public void largeOfflineDropResumesAfterWorldSaveWithoutAnEntityBurst() {
        DropWorld world = new DropWorld();
        FlatItemStorage items = new FlatItemStorage(16, Integer.MAX_VALUE);
        items.setStackInSlot(0, new ItemStack(Items.COAL, 64 * 67 + 1));
        PendingItemDrops.drop(world, BlockPos.ORIGIN, items);
        assertTrue(items.getSlotDirect(0).isEmpty());
        assertEquals(64, world.dropped.size());
        String key = "mmceu_pending_drops";
        NBTTagCompound saved = world.getPerWorldStorage()
                .getOrLoadData(PendingItemDrops.class, key)
                .writeToNBT(new NBTTagCompound());
        PendingItemDrops.unload(new WorldEvent.Unload(world));
        DropWorld restored = new DropWorld();
        PendingItemDrops queue = new PendingItemDrops(key);
        queue.readFromNBT(saved);
        restored.getPerWorldStorage().setData(key, queue);
        PendingItemDrops.load(new WorldEvent.Load(restored));
        for (int tick = 0; tick <= 50; tick++) {
            restored.setTotalWorldTime(tick);
            PendingItemDrops.tick(new TickEvent.WorldTickEvent(Side.SERVER, TickEvent.Phase.END, restored));
        }
        assertEquals(4, restored.dropped.size());
        assertEquals(
                193, restored.dropped.stream().mapToInt(ItemStack::getCount).sum());
        assertTrue(
                queue.writeToNBT(new NBTTagCompound()).getTagList("Drops", 10).isEmpty());
    }

    @Test
    public void combinedTankTargetAndExcessDoNotOverflowAnInteger() {
        TileHatchTickable tile = bus("fluid_input");
        MEHatchTransferBehavior transfer = tile.behavior(MEHatchTransferBehavior.class);
        FlatFluidStorage tanks = tile.findStorageHandler(FlatFluidStorage.class);
        transfer.setFluidFilter(0, new FluidStack(WATER, Integer.MAX_VALUE));
        transfer.setFluidFilter(1, new FluidStack(WATER, 256000));
        tile.update();
        tile.update();
        assertEquals(Integer.MAX_VALUE, tanks.getTankDirect(0).amount);
        assertEquals(256000, tanks.getTankDirect(1).amount);
        transfer.setFluidFilter(1, null);
        tile.update();
        assertEquals(256000, network.fluidSent);
        assertEquals(Integer.MAX_VALUE, (long) tanks.getTankDirect(0).amount + tanks.getTankDirect(1).amount);
    }

    @Test
    public void mismatchedTankDeliveriesAreReturnedAndRefusedRemaindersTriggerRetry() {
        TileHatchTickable fluid = bus("fluid_input");
        fluid.behavior(MEHatchTransferBehavior.class).setFluidFilter(0, new FluidStack(WATER, 50));
        network.substituteFluid = true;
        fluid.update();
        assertEquals(50, network.fluidSent);
        assertNull(fluid.findStorageHandler(FlatFluidStorage.class).getTankDirect(0));

        Gas wanted = GasRegistry.register(new Gas("mmceu_wanted", 0xFFFFFF));
        network.substituteGas = GasRegistry.register(new Gas("mmceu_substitute", 0xFAFAFA));
        TileHatchTickable gas = bus("gas_input");
        gas.behavior(MEGasTransferBehavior.class).setGasFilter(0, new GasStack(wanted, 50));
        gas.update();
        assertEquals(50, network.gasSent);
        assertEquals(0, gas.findStorageHandler(FlatGasStorage.class).amount());

        network.limit = 0;
        network.listener.run();
        assertThrows(IllegalStateException.class, gas::update);
        network.limit = 50;
        network.substituteGas = null;
        gas.update();
        assertEquals(50, gas.findStorageHandler(FlatGasStorage.class).stored(wanted));
    }
}
