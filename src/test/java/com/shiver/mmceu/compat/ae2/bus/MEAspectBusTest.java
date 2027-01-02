package com.shiver.mmceu.compat.ae2.bus;

import static org.junit.Assert.*;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.api.storage.data.IItemList;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.client.renderer.HatchModelMapper;
import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.compat.ae2.MEGridBridge;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.crafttweaker.builder.MagicPrimer;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipePrimer;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.compat.magic.thaumcraft.TileAspectHatch;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopSectionChain;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.LegacyBlockAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.loader.RecipeDefinitionIR;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.ParallelRecipeSolver;
import com.shiver.mmceu.recipe.RecipeExecution;
import com.shiver.mmceu.recipe.RecipeInventory;
import com.shiver.mmceu.recipe.RecipeQuery;
import java.io.File;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumicenergistics.api.EssentiaStack;
import thaumicenergistics.api.storage.IAEEssentiaStack;
import thaumicenergistics.api.storage.IEssentiaStorageChannel;

public class MEAspectBusTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static ResourceTypeRegistry TYPES;
    private static HatchRegistry HATCHES;

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        TYPES = new ResourceTypeRegistry();
        BuiltinResources.registerAll(TYPES);
        HATCHES = new HatchRegistry();
        BuiltinHatches.registerAll(HATCHES);
        Set<String> mods = new HashSet<>(Arrays.asList("appliedenergistics2", "thaumcraft", "thaumicenergistics"));
        CompatPluginManager plugins = new CompatPluginManager(mods::contains).registerDefaults();
        plugins.load(TYPES, HATCHES);
        assertTrue(plugins.failures().toString(), plugins.failures().isEmpty());
    }

    /** In-memory fake ME Essentia network supporting multiple attached buses, capacity caps, and race injection. */
    private static final class FakeEssentiaNetwork {
        final Object identity = new Object();
        final Map<Aspect, Long> stored = new LinkedHashMap<>();
        final List<Runnable> listeners = new ArrayList<>();
        final Set<Aspect> denied = new HashSet<>();
        long injectCapacityPerCall = Long.MAX_VALUE;
        long totalStorageCap = Long.MAX_VALUE;
        long maxModulateExtract = Long.MAX_VALUE;
        int throwOnExtractCall;
        int readCalls;
        int simulateCalls;
        int modulateExtractCalls;
        int modulateInjectCalls;
        boolean powered = true;
        boolean hasChannels = true;

        void set(Aspect aspect, long amount) {
            if (amount <= 0L) {
                stored.remove(aspect);
            } else {
                stored.put(aspect, amount);
            }
            notifyStorageChanged();
        }

        long get(Aspect aspect) {
            return stored.getOrDefault(aspect, 0L);
        }

        long totalStored() {
            long sum = 0L;
            for (long v : stored.values()) {
                sum += v;
            }
            return sum;
        }

        void notifyStorageChanged() {
            for (Runnable listener : new ArrayList<>(listeners)) {
                listener.run();
            }
        }

        MEGridBridge bridge() {
            return new MEGridBridge() {
                @Override
                public boolean powered() {
                    return powered;
                }

                @Override
                public boolean hasChannels() {
                    return hasChannels;
                }

                @Override
                public void notifyPatternsChanged() {}
            };
        }

        MEEssentiaEndpoint endpoint() {
            return new MEEssentiaEndpoint() {
                private Runnable registered;

                @Override
                public Object networkIdentity() {
                    return identity;
                }

                @Override
                public void setChangeListener(@Nullable Runnable listener) {
                    if (registered != null) {
                        listeners.remove(registered);
                    }
                    registered = listener;
                    if (listener != null) {
                        listeners.add(listener);
                    }
                }

                @Override
                public void readAvailableEssentia(BiConsumer<Aspect, Long> sink) {
                    readCalls++;
                    for (Map.Entry<Aspect, Long> entry : stored.entrySet()) {
                        if (entry.getValue() > 0L) {
                            sink.accept(entry.getKey(), entry.getValue());
                        }
                    }
                }

                @Override
                public long extractEssentia(Aspect aspect, long amount, boolean simulate) {
                    if (simulate) {
                        simulateCalls++;
                    } else {
                        if (++modulateExtractCalls == throwOnExtractCall) {
                            throw new IllegalStateException("Simulated storage error");
                        }
                    }
                    if (denied.contains(aspect)) return 0L;
                    long have = stored.getOrDefault(aspect, 0L);
                    long take = Math.min(amount, have);
                    if (!simulate) {
                        take = Math.min(take, maxModulateExtract);
                        if (take > 0L) {
                            long left = have - take;
                            if (left <= 0L) {
                                stored.remove(aspect);
                            } else {
                                stored.put(aspect, left);
                            }
                        }
                    }
                    return take;
                }

                @Override
                public long injectEssentia(Aspect aspect, long amount, boolean simulate) {
                    if (!simulate) {
                        modulateInjectCalls++;
                    }
                    long room = Math.max(0L, totalStorageCap - totalStored());
                    long accept = Math.min(Math.min(amount, injectCapacityPerCall), room);
                    if (!simulate && accept > 0L) {
                        stored.put(aspect, stored.getOrDefault(aspect, 0L) + accept);
                    }
                    return accept;
                }
            };
        }
    }

    private static MEHatchTile createBus(String id, FakeEssentiaNetwork network) {
        MEHatchTile tile = new MEHatchTile(HATCHES.getById(id));
        tile.onLoad();
        tile.behavior(MEGridNodeBehavior.class).connect(network.bridge(), network.endpoint());
        tile.update();
        return tile;
    }

    // =========================================================================
    // 1. ME Aspect Input: Extraction, Revision Tracking, Race Conflict & Rollback
    // =========================================================================

    @Test
    public void meAspectInputExtractsWithSimulateModulateAndRollsBackOnConflictOrDownstreamFailure() {
        FakeEssentiaNetwork net = new FakeEssentiaNetwork();
        net.set(Aspect.FIRE, 100L);
        net.set(Aspect.WATER, 80L);

        MEHatchTile bus = createBus("me_aspect_input", net);
        AspectList handler = bus.findStorageHandler(AspectList.class);
        assertNotNull(handler);
        assertTrue(AspectResourceType.INSTANCE.tracksInputRevision(handler));
        assertNotNull(bus.behavior(GroupInputBehavior.class));
        assertEquals(HatchRole.INPUT, bus.ioRole());
        assertTrue(bus.spec().fixedRole());

        // Revision does not advance when ME network fires a no-op update with identical balances
        long revAfterSync = ((AspectResourceType.NetworkInput) handler).getRevision();
        net.notifyStorageChanged();
        bus.update();
        assertEquals(
                "Unchanged snapshot must not trigger recipe re-search",
                revAfterSync,
                ((AspectResourceType.NetworkInput) handler).getRevision());

        // 1) Successful transaction performs SIMULATE + MODULATE and immediately updates snapshot
        TransactionLog okTx = new TransactionLog();
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.FIRE, 30), 1, Collections.singletonList(handler), okTx));
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.WATER, 20), 1, Collections.singletonList(handler), okTx));
        okTx.commit();
        assertEquals(70L, net.get(Aspect.FIRE));
        assertEquals(60L, net.get(Aspect.WATER));
        assertTrue("Expected real SIMULATE checks before MODULATE", net.simulateCalls >= 2);
        assertEquals(2, net.modulateExtractCalls);
        assertEquals(70L, ((AspectResourceType.NetworkInput) handler).snapshotAmount(Aspect.FIRE));
        assertEquals(60L, ((AspectResourceType.NetworkInput) handler).snapshotAmount(Aspect.WATER));

        // 2) Concurrent contention: another consumer drains ignis after snapshot/staging -> validate rejects &
        // refreshes
        TransactionLog raceTx = new TransactionLog();
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.FIRE, 50), 1, Collections.singletonList(handler), raceTx));
        net.stored.put(Aspect.FIRE, 10L); // stolen before commit without firing listener yet
        int modBefore = net.modulateExtractCalls;
        assertThrows(TransactionLog.TransferRejected.class, raceTx::commit);
        assertEquals("Failed SIMULATE must never call MODULATE", modBefore, net.modulateExtractCalls);
        assertEquals("Stolen balance must remain untouched", 10L, net.get(Aspect.FIRE));
        assertEquals(
                "Stale snapshot must refresh immediately after conflict",
                10L,
                ((AspectResourceType.NetworkInput) handler).snapshotAmount(Aspect.FIRE));

        // 3) Downstream action failure after ME essentia commit rolls back by re-injecting extracted essentia
        net.set(Aspect.FIRE, 100L);
        net.set(Aspect.WATER, 100L);
        bus.update();
        TransactionLog rollbackTx = new TransactionLog();
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.FIRE, 40), 1, Collections.singletonList(handler), rollbackTx));
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.WATER, 35), 1, Collections.singletonList(handler), rollbackTx));
        rollbackTx.record(new TransactionLog.Action() {
            @Override
            public void commit() {
                throw new TransactionLog.TransferRejected("downstream item missing");
            }

            @Override
            public void rollback() {}
        });
        assertThrows(TransactionLog.TransferRejected.class, rollbackTx::commit);
        assertEquals("Rollback must restore FIRE to ME network", 100L, net.get(Aspect.FIRE));
        assertEquals("Rollback must restore WATER to ME network", 100L, net.get(Aspect.WATER));
        assertEquals(100L, ((AspectResourceType.NetworkInput) handler).snapshotAmount(Aspect.FIRE));

        // 4) Partial MODULATE extraction mid-commit restores extracted aspects and rejects cleanly
        net.maxModulateExtract = 25L;
        TransactionLog partialTx = new TransactionLog();
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.FIRE, 20), 1, Collections.singletonList(handler), partialTx));
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.WATER, 40), 1, Collections.singletonList(handler), partialTx));
        assertThrows(TransactionLog.TransferRejected.class, partialTx::commit);
        assertEquals("First extracted aspect must be restored on partial second failure", 100L, net.get(Aspect.FIRE));
        assertEquals("Partially extracted second aspect must be restored", 100L, net.get(Aspect.WATER));
        net.maxModulateExtract = Long.MAX_VALUE;

        // 5) Offline mid-transaction rejects commit and clears snapshot on tick
        TransactionLog offlineTx = new TransactionLog();
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.FIRE, 10), 1, Collections.singletonList(handler), offlineTx));
        bus.behavior(MEGridNodeBehavior.class).onPowerChanged(false);
        assertThrows(TransactionLog.TransferRejected.class, offlineTx::commit);
        bus.update();
        assertEquals(0L, ((AspectResourceType.NetworkInput) handler).snapshotAmount(Aspect.FIRE));
        assertEquals(100L, net.get(Aspect.FIRE));
    }

    // =========================================================================
    // 2. Multi-Aspect Parallel Calculation, Shared Network Dedup & Multi-Thread Contention
    // =========================================================================

    @Test
    public void multiAspectParallelSolverDeduplicatesSharedNetworkAndHandlesMultiThreadContention() {
        FakeEssentiaNetwork net = new FakeEssentiaNetwork();
        net.set(Aspect.FIRE, 125L);
        net.set(Aspect.WATER, 180L);
        net.set(Aspect.EARTH, 60L);

        // Two ME input buses on the SAME ME network + one normal aspect hatch with 25 extra ignis
        MEHatchTile busA = createBus("me_aspect_input", net);
        MEHatchTile busB = createBus("me_aspect_input", net);
        TileAspectHatch jarHatch = new TileAspectHatch(HATCHES.getById("aspect_input"));
        jarHatch.aspectList().add(Aspect.FIRE, 25);

        // Recipe: 30 ignis + 40 aqua + 10 terra (max parallel 10)
        // True totals: ignis = 125 (ME, deduped!) + 25 (jar) = 150 -> max 5
        //              aqua  = 180 (ME, deduped!)            = 180 -> max 4
        //              terra = 60  (ME, deduped!)            = 60  -> max 6
        // Expected parallel = min(5, 4, 6) = 4! (Without dedup, aqua would falsely appear as 360 -> 5!)
        RecipePrimer primer = RecipeBuilder.newBuilder("me_multi_aspect", "mmceu:arcane_factory", 20)
                .setParallelized(true)
                .setMaxParallelism(10);
        MagicPrimer.addEssentiaInput(primer, "ignis", 30);
        MagicPrimer.addEssentiaInput(primer, "aqua", 40);
        MagicPrimer.addEssentiaInput(primer, "terra", 10);
        CompiledRecipe compiled = primer.definition().compile(TYPES);
        CompiledRecipeBook book =
                new CompiledRecipeBook(TYPES, compiled.machineId, Collections.singletonList(compiled));

        RecipeInventory inv = new RecipeInventory.Builder(TYPES)
                .add(AspectResourceType.INSTANCE, HatchRole.INPUT, "", 0, jarHatch.aspectList())
                .add(AspectResourceType.INSTANCE, HatchRole.INPUT, "", 0, busA.findStorageHandler(AspectList.class))
                .add(AspectResourceType.INSTANCE, HatchRole.INPUT, "", 0, busB.findStorageHandler(AspectList.class))
                .build();
        inv.refresh();

        RecipeQuery query = new RecipeQuery(
                inv, 0, 0, new ModifierLedger(TYPES.size(), () -> {}).resolved(), 10, false, ConditionContext.EMPTY);

        // Simulate two factory threads finding matches from the SAME inventory snapshot concurrently
        ParallelRecipeSolver.Match thread1Match = book.find(query, null);
        ParallelRecipeSolver.Match thread2Match = book.find(query, null);
        assertNotNull(thread1Match);
        assertNotNull(thread2Match);
        assertEquals("Parallel must deduplicate shared ME network across both buses", 4, thread1Match.parallel);
        assertEquals(4, thread2Match.parallel);

        // Thread 1 commits first: consumes 25 ignis from jar + 95 ignis from ME, 160 aqua, 40 terra
        RecipeExecution exec1 = thread1Match.execution();
        assertTrue(exec1.start());
        assertEquals(0, jarHatch.containerContains(Aspect.FIRE));
        assertEquals(30L, net.get(Aspect.FIRE));
        assertEquals(20L, net.get(Aspect.WATER));
        assertEquals(20L, net.get(Aspect.EARTH));

        // Thread 2 tries to commit using its stale match -> MUST be cleanly rejected without corrupting balances!
        RecipeExecution exec2 = thread2Match.execution();
        assertFalse("Second concurrent thread must be rejected when essentia already consumed", exec2.start());
        assertEquals(30L, net.get(Aspect.FIRE));
        assertEquals(20L, net.get(Aspect.WATER));
        assertEquals(20L, net.get(Aspect.EARTH));

        // Two ME buses on same network cannot be double-spent even when reserveInput is invoked directly
        TransactionLog doubleSpend = new TransactionLog();
        assertFalse(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.FIRE, 40),
                1,
                Arrays.asList(busA.findStorageHandler(AspectList.class), busB.findStorageHandler(AspectList.class)),
                doubleSpend));
    }

    // =========================================================================
    // 3. ME Aspect Output: Local Buffer, Capacity/Blocking, NBT Persistence, Drop & Drain
    // =========================================================================

    @Test
    public void meAspectOutputBuffersOfflinePersistsNbtBlocksWhenFullAndDrainsOnReconnect() throws Exception {
        MMCEUConfig prevCfg = MMCEUConfig.current;
        try {
            File cfgFile = new File(folder.newFolder("me_aspect_cfg"), "mmceu.cfg");
            MMCEUConfig cfg = new MMCEUConfig(cfgFile);
            assertEquals(10_000, cfg.hatches.meAspectBusCapacity);
            assertTrue(cfg.hatches.meAspectOutputBlockOnFull);
            cfg.hatches.meAspectBusCapacity = 100;
            cfg.hatches.meAspectOutputBlockOnFull = true;
            cfg.save();

            MMCEUConfig reloaded = new MMCEUConfig(cfgFile);
            assertEquals(100, reloaded.hatches.meAspectBusCapacity);
            assertTrue(reloaded.hatches.meAspectOutputBlockOnFull);
            MMCEUConfig.current = reloaded;

            FakeEssentiaNetwork net = new FakeEssentiaNetwork();
            net.powered = false; // start offline
            MEHatchTile outBus = createBus("me_aspect_output", net);
            AspectList outHandler = outBus.findStorageHandler(AspectList.class);
            assertNotNull(outHandler);
            assertTrue(outBus.preservesNbtOnDrop());
            assertFalse("Empty output bus drops without NBT", outBus.hasDropNbtData());

            // Produce 60 ignis + 40 aqua while ME network is offline -> fills local buffer to 100/100
            TransactionLog tx1 = new TransactionLog();
            assertTrue(AspectResourceType.INSTANCE.reserveOutput(
                    new AspectResourceType.Cost(Aspect.FIRE, 60), 1, Collections.singletonList(outHandler), tx1));
            assertTrue(AspectResourceType.INSTANCE.reserveOutput(
                    new AspectResourceType.Cost(Aspect.WATER, 40), 1, Collections.singletonList(outHandler), tx1));
            tx1.commit();
            outBus.update();
            assertEquals(60, outHandler.getAmount(Aspect.FIRE));
            assertEquals(40, outHandler.getAmount(Aspect.WATER));
            assertEquals(0L, net.get(Aspect.FIRE));
            assertTrue("Non-empty output bus preserves NBT on drop", outBus.hasDropNbtData());

            // Buffer full (100/100) with blockOnFull=true -> blocks additional output!
            assertEquals(
                    0,
                    AspectResourceType.INSTANCE.computeMaxOutputParallel(
                            new AspectResourceType.Cost(Aspect.EARTH, 1), 4, Collections.singletonList(outHandler)));
            assertFalse(AspectResourceType.INSTANCE.reserveOutput(
                    new AspectResourceType.Cost(Aspect.EARTH, 1),
                    1,
                    Collections.singletonList(outHandler),
                    new TransactionLog()));

            // Verify BlockHatch drop stack preserves buffered essentia and strips AE2 proxy tag
            BlockHatch outBlock = new BlockHatch(outBus.spec());
            ItemStack dropped = outBlock.createDropStack(outBus);
            assertTrue(dropped.hasTagCompound());
            NBTTagCompound dropData = dropped.getTagCompound().getCompoundTag(BlockHatch.DROP_NBT_KEY);
            assertFalse("AE2 proxy NBT must be stripped on drop", dropData.hasKey("proxy"));

            // Restore from Tile NBT into a brand new MEHatchTile (simulating chunk reload / re-place)
            MEHatchTile restored = new MEHatchTile(HATCHES.getById("me_aspect_output"));
            restored.readDropNbt(dropped.getTagCompound());
            AspectList restoredBuf = restored.findStorageHandler(AspectList.class);
            assertEquals(60, restoredBuf.getAmount(Aspect.FIRE));
            assertEquals(40, restoredBuf.getAmount(Aspect.WATER));

            // Still offline -> retains buffer
            restored.onLoad();
            restored.behavior(MEGridNodeBehavior.class).connect(net.bridge(), net.endpoint());
            restored.update();
            assertEquals(60, restoredBuf.getAmount(Aspect.FIRE));
            assertEquals(0L, net.get(Aspect.FIRE));

            // Come online with limited ME storage (cap = 50 total) -> drains 50, holds remaining 50
            net.powered = true;
            net.totalStorageCap = 50L;
            restored.behavior(MEGridNodeBehavior.class).onPowerChanged(true);
            restored.update();
            assertEquals(50L, net.totalStored());
            assertEquals(50, restoredBuf.visSize());

            // Subsequent ticks when ME network is full do NOT spam network (until space changes or retry interval)
            int injectBefore = net.modulateInjectCalls;
            restored.update();
            restored.update();
            assertEquals("Must not spam full ME network every tick", injectBefore, net.modulateInjectCalls);

            // ME storage frees up + notifies listener -> automatically drains remaining 50!
            net.totalStorageCap = 10_000L;
            net.notifyStorageChanged();
            restored.update();
            assertEquals(0, restoredBuf.visSize());
            assertEquals(60L, net.get(Aspect.FIRE));
            assertEquals(40L, net.get(Aspect.WATER));
            assertFalse("Drained output bus no longer needs drop NBT", restored.hasDropNbtData());

            // When meAspectOutputBlockOnFull = false, overflow is discarded silently without blocking or flux leak
            reloaded.hatches.meAspectOutputBlockOnFull = false;
            restored.behavior(MEGridNodeBehavior.class).onPowerChanged(false);
            restoredBuf.add(Aspect.FIRE, 100);
            assertEquals(
                    4,
                    AspectResourceType.INSTANCE.computeMaxOutputParallel(
                            new AspectResourceType.Cost(Aspect.WATER, 25), 4, Collections.singletonList(restoredBuf)));
            TransactionLog overflowTx = new TransactionLog();
            assertTrue(AspectResourceType.INSTANCE.reserveOutput(
                    new AspectResourceType.Cost(Aspect.WATER, 25),
                    1,
                    Collections.singletonList(restoredBuf),
                    overflowTx));
            overflowTx.commit();
            assertEquals(100, restoredBuf.visSize());
            assertEquals(0, restoredBuf.getAmount(Aspect.WATER));

            // Explicit MEFlushable drain works when back online
            restored.behavior(MEGridNodeBehavior.class).onPowerChanged(true);
            assertTrue(restored.behavior(MEAspectOutputBehavior.class).flushResidualsToNetwork());
            assertEquals(0, restoredBuf.visSize());
            assertEquals(160L, net.get(Aspect.FIRE));
        } finally {
            MMCEUConfig.current = prevCfg;
        }
    }

    // =========================================================================
    // 4. Real ThEEssentiaBridge Integration with IEssentiaStorageChannel / IAEEssentiaStack
    // =========================================================================

    @Test
    @SuppressWarnings("unchecked")
    public void theEssentiaBridgeTranslatesChannelStacksListenersAndSimulateModulate() {
        Map<Aspect, Long> store = new LinkedHashMap<>();
        store.put(Aspect.FIRE, 250L);
        store.put(Aspect.ORDER, 75L);

        List<IMEMonitorHandlerReceiver<IAEEssentiaStack>> receivers = new ArrayList<>();
        IActionSource selfSource = (IActionSource) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IActionSource.class}, (p, m, a) -> null);
        IActionSource otherSource = (IActionSource) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IActionSource.class}, (p, m, a) -> null);

        IEssentiaStorageChannel channel = (IEssentiaStorageChannel) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IEssentiaStorageChannel.class}, (proxy, method, args) -> {
                    if ("createStack".equals(method.getName())) {
                        Aspect aspect = args[0] instanceof Aspect a
                                ? a
                                : args[0] instanceof EssentiaStack es ? es.getAspect() : null;
                        if (aspect == null) return null;
                        long initAmt = args[0] instanceof EssentiaStack es ? es.getAmount() : 1L;
                        return fakeAEStack(aspect, initAmt);
                    }
                    return null;
                });

        IMEMonitor<IAEEssentiaStack> monitor = (IMEMonitor<IAEEssentiaStack>) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IMEMonitor.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "addListener":
                            receivers.add((IMEMonitorHandlerReceiver<IAEEssentiaStack>) args[0]);
                            return null;
                        case "removeListener":
                            receivers.remove(args[0]);
                            return null;
                        case "getStorageList": {
                            List<IAEEssentiaStack> items = new ArrayList<>();
                            store.forEach((a, amt) -> items.add(fakeAEStack(a, amt)));
                            return Proxy.newProxyInstance(
                                    getClass().getClassLoader(),
                                    new Class<?>[] {IItemList.class},
                                    (lp, lm, la) -> "iterator".equals(lm.getName()) ? items.iterator() : null);
                        }
                        case "extractItems": {
                            IAEEssentiaStack req = (IAEEssentiaStack) args[0];
                            Actionable mode = (Actionable) args[1];
                            long have = store.getOrDefault(req.getAspect(), 0L);
                            long taken = Math.min(have, req.getStackSize());
                            if (taken <= 0L) return null;
                            if (mode == Actionable.MODULATE) {
                                store.put(req.getAspect(), have - taken);
                            }
                            return fakeAEStack(req.getAspect(), taken);
                        }
                        case "injectItems": {
                            IAEEssentiaStack offer = (IAEEssentiaStack) args[0];
                            Actionable mode = (Actionable) args[1];
                            long accepted = Math.min(offer.getStackSize(), 100L);
                            if (mode == Actionable.MODULATE && accepted > 0L) {
                                store.put(offer.getAspect(), store.getOrDefault(offer.getAspect(), 0L) + accepted);
                            }
                            long rest = offer.getStackSize() - accepted;
                            return rest <= 0L ? null : fakeAEStack(offer.getAspect(), rest);
                        }
                        default:
                            return null;
                    }
                });

        ThEEssentiaBridge bridge = new ThEEssentiaBridge(channel, selfSource, monitor);
        assertSame(monitor, bridge.networkIdentity());

        AtomicInteger updates = new AtomicInteger();
        bridge.setChangeListener(updates::incrementAndGet);
        assertEquals(1, receivers.size());
        receivers.get(0).postChange(monitor, Collections.emptyList(), selfSource);
        assertEquals("Self-caused postChange must be ignored", 0, updates.get());
        receivers.get(0).postChange(monitor, Collections.emptyList(), otherSource);
        assertEquals("External postChange must trigger update", 1, updates.get());

        Map<Aspect, Long> read = new HashMap<>();
        bridge.readAvailableEssentia(read::put);
        assertEquals(Long.valueOf(250L), read.get(Aspect.FIRE));
        assertEquals(Long.valueOf(75L), read.get(Aspect.ORDER));

        assertEquals(250L, bridge.extractEssentia(Aspect.FIRE, 300L, true));
        assertEquals(Long.valueOf(250L), store.get(Aspect.FIRE));
        assertEquals(100L, bridge.extractEssentia(Aspect.FIRE, 100L, false));
        assertEquals(Long.valueOf(150L), store.get(Aspect.FIRE));

        assertEquals(100L, bridge.injectEssentia(Aspect.WATER, 150L, true));
        assertNull(store.get(Aspect.WATER));
        assertEquals(100L, bridge.injectEssentia(Aspect.WATER, 150L, false));
        assertEquals(Long.valueOf(100L), store.get(Aspect.WATER));

        bridge.setChangeListener(null);
        assertTrue(receivers.isEmpty());
    }

    private static IAEEssentiaStack fakeAEStack(Aspect aspect, long initialAmount) {
        long[] size = {initialAmount};
        return (IAEEssentiaStack) Proxy.newProxyInstance(
                MEAspectBusTest.class.getClassLoader(),
                new Class<?>[] {IAEEssentiaStack.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAspect" -> aspect;
                    case "getStackSize" -> size[0];
                    case "setStackSize" -> {
                        size[0] = (Long) args[0];
                        yield proxy;
                    }
                    default -> null;
                });
    }

    // =========================================================================
    // 5. TOP Display, CraftTweaker Routing, Legacy Aliases & Classloading Isolation
    // =========================================================================

    @Test
    public void topShowsMeStateAndOutputLocalBufferOnly() {
        TopSectionChain chain = TopSectionChain.defaults();
        TopContext aeCtx = new TopContext(false, false, false, null, "appliedenergistics2"::equals);
        FakeEssentiaNetwork net = new FakeEssentiaNetwork();
        net.set(Aspect.FIRE, 500L);

        // Input bus: shows ME online/missing_channel/offline ONLY (never dumps whole ME network essentia!)
        MEHatchTile inBus = new MEHatchTile(HATCHES.getById("me_aspect_input"));
        List<String> lines = new ArrayList<>();
        chain.appendHatch(inBus, aeCtx, lines::add);
        assertEquals(Collections.singletonList("§c{*top.mmceu.me.offline*}"), lines);

        net.powered = true;
        net.hasChannels = false;
        inBus.onLoad();
        inBus.behavior(MEGridNodeBehavior.class).connect(net.bridge(), net.endpoint());
        lines.clear();
        chain.appendHatch(inBus, aeCtx, lines::add);
        assertEquals(Collections.singletonList("§e{*top.mmceu.me.missing_channel*}"), lines);

        inBus.behavior(MEGridNodeBehavior.class).onChannelsChanged(true);
        inBus.update();
        lines.clear();
        chain.appendHatch(inBus, aeCtx, lines::add);
        assertEquals(Collections.singletonList("§a{*top.mmceu.me.online*}"), lines);

        // Output bus: shows ME state + cached local buffer aspects via AspectResourceType.topFormatter()
        net.powered = false;
        MEHatchTile outBus = createBus("me_aspect_output", net);
        outBus.findStorageHandler(AspectList.class).add(Aspect.FIRE, 42);
        outBus.findStorageHandler(AspectList.class).add(Aspect.WATER, 13);
        lines.clear();
        chain.appendHatch(outBus, aeCtx, lines::add);
        assertEquals(3, lines.size());
        assertEquals("§c{*top.mmceu.me.offline*}", lines.get(0));
        assertTrue(lines.contains("{*tc.aspect.ignis*} ×42"));
        assertTrue(lines.contains("{*tc.aspect.aqua*} ×13"));
    }

    @Test
    public void craftTweakerEssentiaAndLegacyGuguMethodsAllRouteToAspectResourceType() {
        RecipePrimer primer = RecipeBuilder.newBuilder("ct_essentia_unified", "mmceu:test_machine", 40);
        MagicPrimer.addEssentiaInput(primer, "ignis", 12);
        MagicPrimer.addEssentiaOutput(primer, "aqua", 8);
        MagicPrimer.addAspcetInput(primer, 6, "terra");
        MagicPrimer.addAspcetOutput(primer, 4, "aer");
        MagicPrimer.addThaumcraftAspcetInput(primer, 10, "ordo");
        MagicPrimer.addThaumcraftAspcetOutput(primer, 5, "perditio");

        RecipeDefinitionIR ir = primer.definition();
        assertEquals(6, ir.requirements.size());
        Aspect[] expectedAspects = {Aspect.FIRE, Aspect.WATER, Aspect.EARTH, Aspect.AIR, Aspect.ORDER, Aspect.ENTROPY};
        long[] expectedAmounts = {12, 8, 6, 4, 10, 5};
        HatchRole[] expectedRoles = {
            HatchRole.INPUT, HatchRole.OUTPUT, HatchRole.INPUT, HatchRole.OUTPUT, HatchRole.INPUT, HatchRole.OUTPUT
        };
        for (int i = 0; i < 6; i++) {
            RecipeRequirement<?, ?, ?> req = ir.requirements.get(i);
            assertSame("line " + i, AspectResourceType.INSTANCE, req.type);
            assertEquals("role " + i, expectedRoles[i], req.io);
            AspectResourceType.Cost cost = (AspectResourceType.Cost) req.stack;
            assertSame("aspect " + i, expectedAspects[i], cost.aspect);
            assertEquals("amount " + i, expectedAmounts[i], cost.amount());
        }
        assertThrows(
                IllegalArgumentException.class, () -> MagicPrimer.addEssentiaInput(primer, "nonexistent_aspect", 5));
    }

    @Test
    public void legacyBlockAliasesAndModelsResolveAllSixOldIds() {
        HatchSpec inSpec = HATCHES.getById("me_aspect_input");
        HatchSpec outSpec = HATCHES.getById("me_aspect_output");
        assertNotNull(inSpec);
        assertNotNull(outSpec);

        HatchModelMapper.ModelBinding inModel = HatchModelMapper.resolve(inSpec);
        HatchModelMapper.ModelBinding outModel = HatchModelMapper.resolve(outSpec);
        assertEquals("blockmeaspectinputbus", inModel.blockState.getPath());
        assertEquals("blockmeaspectoutputbus", outModel.blockState.getPath());

        List<String> inputAliases = Arrays.asList(
                "modularmachineryaddons:blockmeessentiainputbus",
                "whimcraft:blockmeaspectinputbus",
                "whimcraft:blockmeaspectinputbusmmce");
        List<String> outputAliases = Arrays.asList(
                "modularmachineryaddons:blockmeessentiaoutputbus",
                "whimcraft:blockmeaspectoutputbus",
                "whimcraft:blockmeaspectoutputbusmmce");

        for (String id : inputAliases) {
            assertTrue(
                    "Expected legacy input alias: " + id, LegacyBlockAliases.isLegacyBlockId(new ResourceLocation(id)));
        }
        for (String id : outputAliases) {
            assertTrue(
                    "Expected legacy output alias: " + id,
                    LegacyBlockAliases.isLegacyBlockId(new ResourceLocation(id)));
        }

        // Verify exact alias target resolution to mmceu:me_aspect_input / mmceu:me_aspect_output
        ResourceLocation inReg = new ResourceLocation("mmceu", "me_aspect_input");
        ResourceLocation outReg = new ResourceLocation("mmceu", "me_aspect_output");
        for (String id : inputAliases) {
            assertEquals(
                    id,
                    Collections.singletonList(inReg),
                    LegacyBlockAliases.resolveTargetIds(new ResourceLocation(id), -1));
            assertEquals(
                    id,
                    Collections.singletonList(inReg),
                    LegacyBlockAliases.resolveTargetIds(new ResourceLocation(id), 0));
        }
        for (String id : outputAliases) {
            assertEquals(
                    id,
                    Collections.singletonList(outReg),
                    LegacyBlockAliases.resolveTargetIds(new ResourceLocation(id), -1));
            assertEquals(
                    id,
                    Collections.singletonList(outReg),
                    LegacyBlockAliases.resolveTargetIds(new ResourceLocation(id), 0));
        }
        // Unregistered blocks safely return empty list from resolveBlocks (e.g. when TE is absent)
        assertTrue(LegacyBlockAliases.resolveBlocks(new ResourceLocation("whimcraft:blockmeaspectinputbusmmce"), -1)
                .isEmpty());
    }

    @Test
    public void absentThaumicEnergisticsSkipsRegistrationWithoutLoadingThEClasses() throws Exception {
        // 1) Even when AE2 + Thaumcraft are present, missing thaumicenergistics skips ME Aspect buses cleanly
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        Set<String> noThE = new HashSet<>(Arrays.asList("appliedenergistics2", "thaumcraft"));
        CompatPluginManager manager = new CompatPluginManager(noThE::contains).registerDefaults();
        manager.load(types, hatches);
        assertTrue(manager.failures().toString(), manager.failures().isEmpty());
        assertNotNull(types.getById(new ResourceLocation("mmceu", "aspect")));
        assertNotNull(hatches.getById("me_item_input"));
        assertNull("me_aspect_input must not register without thaumicenergistics", hatches.getById("me_aspect_input"));
        assertNull(
                "me_aspect_output must not register without thaumicenergistics", hatches.getById("me_aspect_output"));

        // 2) Strict ClassLoader test blocking thaumicenergistics.* AND MEAspectSupport
        URL mainClasses = Paths.get("build/classes/java/main").toUri().toURL();
        AtomicBoolean blockedLoadAttempted = new AtomicBoolean(false);
        try (URLClassLoader isolated =
                new URLClassLoader(new URL[] {mainClasses}, getClass().getClassLoader()) {
                    @Override
                    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                        if (name.startsWith("thaumicenergistics.")
                                || name.equals("com.shiver.mmceu.compat.ae2.bus.MEAspectSupport")
                                || name.equals("com.shiver.mmceu.compat.ae2.bus.ThEEssentiaBridge")) {
                            blockedLoadAttempted.set(true);
                            throw new NoClassDefFoundError("Blocked optional class: " + name);
                        }
                        if (name.startsWith("com.shiver.mmceu.compat.ae2.")) {
                            Class<?> found = findLoadedClass(name);
                            if (found == null) {
                                found = findClass(name);
                            }
                            if (resolve) {
                                resolveClass(found);
                            }
                            return found;
                        }
                        return super.loadClass(name, resolve);
                    }
                }) {
            Class<?> pluginClass = Class.forName("com.shiver.mmceu.compat.ae2.AE2CompatPlugin", true, isolated);
            Object plugin = pluginClass.getDeclaredConstructor().newInstance();
            java.util.function.Predicate<String> pred =
                    id -> "appliedenergistics2".equals(id) || "thaumcraft".equals(id);
            pluginClass
                    .getMethod("setModLoadedPredicate", java.util.function.Predicate.class)
                    .invoke(plugin, pred);

            ResourceTypeRegistry isoTypes = new ResourceTypeRegistry();
            BuiltinResources.registerAll(isoTypes);
            isoTypes.register(AspectResourceType.INSTANCE);
            HatchRegistry isoHatches = new HatchRegistry();
            BuiltinHatches.registerAll(isoHatches);

            pluginClass
                    .getMethod("registerResources", ResourceTypeRegistry.class)
                    .invoke(plugin, isoTypes);
            pluginClass.getMethod("registerHatches", HatchRegistry.class).invoke(plugin, isoHatches);

            assertFalse(
                    "MEAspectSupport / thaumicenergistics must never be loaded when TE is absent",
                    blockedLoadAttempted.get());
            assertNotNull(isoHatches.getById("me_item_input"));
            assertNull(isoHatches.getById("me_aspect_input"));
            assertNull(isoHatches.getById("me_aspect_output"));

            // Also ensure MEHatchTile class loads cleanly without touching MEAspectSupport
            Class<?> tileClass = Class.forName("com.shiver.mmceu.compat.ae2.bus.MEHatchTile", true, isolated);
            tileClass.getDeclaredMethods();
            assertFalse("MEHatchTile linking must not load MEAspectSupport", blockedLoadAttempted.get());
        }
    }

    // =========================================================================
    // 6. Code Review Regression Tests (CRITICAL, HIGH, MEDIUM, LOW Fixes)
    // =========================================================================

    @Test
    public void crossGroupSameNetworkDeduplicatesByValueEqualityWithoutLivelock() {
        FakeEssentiaNetwork sharedNet = new FakeEssentiaNetwork();
        sharedNet.set(Aspect.FIRE, 100L);

        MEHatchTile group0Bus = new MEHatchTile(HATCHES.getById("me_aspect_input"));
        group0Bus.onLoad();
        group0Bus
                .behavior(MEGridNodeBehavior.class)
                .connect(sharedNet.bridge(), endpointWithKey(sharedNet, new String("grid-alpha")));
        group0Bus.update();

        MEHatchTile group1Bus = new MEHatchTile(HATCHES.getById("me_aspect_input"));
        group1Bus.onLoad();
        group1Bus
                .behavior(MEGridNodeBehavior.class)
                .connect(sharedNet.bridge(), endpointWithKey(sharedNet, new String("grid-alpha")));
        group1Bus.update();

        RecipePrimer r60 = RecipeBuilder.newBuilder("cross_group_60", "mmceu:cg_machine", 20)
                .setParallelized(true)
                .setMaxParallelism(4);
        MagicPrimer.addEssentiaInput(r60, "ignis", 60);
        RecipePrimer r150 = RecipeBuilder.newBuilder("cross_group_150", "mmceu:cg_machine", 20)
                .setParallelized(true)
                .setMaxParallelism(4);
        MagicPrimer.addEssentiaInput(r150, "ignis", 150);

        CompiledRecipeBook book = new CompiledRecipeBook(
                TYPES,
                new ResourceLocation("mmceu", "cg_machine"),
                Arrays.asList(r150.definition().compile(TYPES), r60.definition().compile(TYPES)));

        RecipeInventory inv = new RecipeInventory.Builder(TYPES)
                .add(
                        AspectResourceType.INSTANCE,
                        HatchRole.INPUT,
                        "",
                        0,
                        group0Bus.findStorageHandler(AspectList.class))
                .add(
                        AspectResourceType.INSTANCE,
                        HatchRole.INPUT,
                        "",
                        1,
                        group1Bus.findStorageHandler(AspectList.class))
                .build();
        inv.refresh();

        RecipeQuery query = new RecipeQuery(
                inv, 0, 0, new ModifierLedger(TYPES.size(), () -> {}).resolved(), 4, false, ConditionContext.EMPTY);
        ParallelRecipeSolver.Match match = book.find(query, null);
        assertNotNull("Valid parallel=1 craft must be found", match);
        assertEquals(
                "Cross-group duplicate network must not pick r150",
                new ResourceLocation("mmceu:cross_group_60"),
                match.recipe.id);
        assertEquals("Cross-group duplicate network must cap parallel at 1 (not 3)", 1, match.parallel);
        assertTrue(match.execution().start());
        assertEquals(40L, sharedNet.get(Aspect.FIRE));
    }

    private static MEEssentiaEndpoint endpointWithKey(FakeEssentiaNetwork net, Object customKey) {
        MEEssentiaEndpoint delegate = net.endpoint();
        return new MEEssentiaEndpoint() {
            @Override
            public Object networkIdentity() {
                return customKey;
            }

            @Override
            public void setChangeListener(@Nullable Runnable listener) {
                delegate.setChangeListener(listener);
            }

            @Override
            public void readAvailableEssentia(BiConsumer<Aspect, Long> sink) {
                delegate.readAvailableEssentia(sink);
            }

            @Override
            public long extractEssentia(Aspect aspect, long amount, boolean simulate) {
                return delegate.extractEssentia(aspect, amount, simulate);
            }

            @Override
            public long injectEssentia(Aspect aspect, long amount, boolean simulate) {
                return delegate.injectEssentia(aspect, amount, simulate);
            }
        };
    }

    @Test
    @SuppressWarnings("unchecked")
    public void theBridgeReadsLiveAvailableItemsChunksAboveIntMaxAndClampsWriteOnlyLivelocks() {
        assertFalse(
                "ESSENTIA_BUS uses idle grid power, not per-unit poweredInsert",
                MEGridNodeBehavior.Connection.ESSENTIA_BUS.poweredInsert);

        List<Long> extractSlices = new ArrayList<>();
        List<Long> injectSlices = new ArrayList<>();
        IActionSource src = (IActionSource) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IActionSource.class}, (p, m, a) -> null);
        IEssentiaStorageChannel channel = (IEssentiaStorageChannel) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IEssentiaStorageChannel.class}, (proxy, method, args) -> {
                    if ("createList".equals(method.getName())) {
                        List<IAEEssentiaStack> backing = new ArrayList<>();
                        return Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {IItemList.class},
                                (lp, lm, la) -> switch (lm.getName()) {
                                    case "add", "addStorage" -> {
                                        backing.add((IAEEssentiaStack) la[0]);
                                        yield null;
                                    }
                                    case "iterator" -> backing.iterator();
                                    default -> null;
                                });
                    }
                    if ("createStack".equals(method.getName())) {
                        Aspect aspect = args[0] instanceof Aspect a
                                ? a
                                : args[0] instanceof EssentiaStack es ? es.getAspect() : null;
                        return aspect == null ? null : fakeAEStack(aspect, 1L);
                    }
                    return null;
                });

        IMEMonitor<IAEEssentiaStack> monitor = (IMEMonitor<IAEEssentiaStack>) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IMEMonitor.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getStorageList": {
                            List<IAEEssentiaStack> stale = Collections.singletonList(fakeAEStack(Aspect.FIRE, 250L));
                            return Proxy.newProxyInstance(
                                    getClass().getClassLoader(),
                                    new Class<?>[] {IItemList.class},
                                    (lp, lm, la) -> "iterator".equals(lm.getName()) ? stale.iterator() : null);
                        }
                        case "getAvailableItems": {
                            IItemList<IAEEssentiaStack> out = (IItemList<IAEEssentiaStack>) args[0];
                            out.addStorage(fakeAEStack(Aspect.FIRE, 150L));
                            return out;
                        }
                        case "extractItems": {
                            IAEEssentiaStack req = (IAEEssentiaStack) args[0];
                            if (args[1] == Actionable.MODULATE) {
                                assertTrue("MODULATE slice must fit in int32", req.getStackSize() <= Integer.MAX_VALUE);
                                extractSlices.add(req.getStackSize());
                            }
                            return fakeAEStack(req.getAspect(), req.getStackSize());
                        }
                        case "injectItems": {
                            IAEEssentiaStack offer = (IAEEssentiaStack) args[0];
                            if (args[1] == Actionable.MODULATE) {
                                assertTrue(
                                        "MODULATE slice must fit in int32", offer.getStackSize() <= Integer.MAX_VALUE);
                                injectSlices.add(offer.getStackSize());
                            }
                            return null;
                        }
                        default:
                            return null;
                    }
                });

        ThEEssentiaBridge bridge = new ThEEssentiaBridge(channel, src, monitor);
        Map<Aspect, Long> liveRead = new HashMap<>();
        bridge.readAvailableEssentia(liveRead::put);
        assertEquals(
                "Must read live getAvailableItems (150), not stale getStorageList (250)",
                Long.valueOf(150L),
                liveRead.get(Aspect.FIRE));

        long huge = 3_000_000_000L;
        assertEquals(huge, bridge.extractEssentia(Aspect.FIRE, huge, false));
        assertEquals(huge, bridge.injectEssentia(Aspect.FIRE, huge, false));
        assertEquals(2, extractSlices.size());
        assertEquals(Long.valueOf(Integer.MAX_VALUE), extractSlices.get(0));
        assertEquals(Long.valueOf(huge - Integer.MAX_VALUE), extractSlices.get(1));
        assertEquals(2, injectSlices.size());
        assertEquals(Long.valueOf(Integer.MAX_VALUE), injectSlices.get(0));
        assertEquals(Long.valueOf(huge - Integer.MAX_VALUE), injectSlices.get(1));

        // Write-only Storage Bus / missing EXTRACT permission: readAvailableEssentia reports 200, SIMULATE returns 0
        MEEssentiaEndpoint writeOnly = new MEEssentiaEndpoint() {
            @Override
            public void readAvailableEssentia(BiConsumer<Aspect, Long> sink) {
                sink.accept(Aspect.FIRE, 200L);
            }

            @Override
            public long extractEssentia(Aspect aspect, long amount, boolean simulate) {
                return 0L;
            }

            @Override
            public long injectEssentia(Aspect aspect, long amount, boolean simulate) {
                return 0L;
            }
        };
        FakeEssentiaNetwork onlineState = new FakeEssentiaNetwork();
        MEHatchTile bus = new MEHatchTile(HATCHES.getById("me_aspect_input"));
        bus.onLoad();
        bus.behavior(MEGridNodeBehavior.class).connect(onlineState.bridge(), writeOnly);
        bus.update();
        AspectResourceType.NetworkInput input =
                (AspectResourceType.NetworkInput) bus.findStorageHandler(AspectList.class);
        assertEquals(200L, input.snapshotAmount(Aspect.FIRE));

        TransactionLog tx = new TransactionLog();
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.FIRE, 50), 1, Collections.singletonList((AspectList) input), tx));
        assertThrows(TransactionLog.TransferRejected.class, tx::commit);
        assertEquals(
                "Rejected write-only aspect must be clamped to 0 to break livelock",
                0L,
                input.snapshotAmount(Aspect.FIRE));

        // Periodic fallback sync wakes up after Storage Bus jar refills without AE2 event
        FakeEssentiaNetwork silentRefill = new FakeEssentiaNetwork();
        MEHatchTile silentBus = createBus("me_aspect_input", silentRefill);
        AspectResourceType.NetworkInput silentInput =
                (AspectResourceType.NetworkInput) silentBus.findStorageHandler(AspectList.class);
        assertEquals(0L, silentInput.snapshotAmount(Aspect.FIRE));
        silentRefill.stored.put(Aspect.FIRE, 80L);
        for (int i = 0; i < MEAspectInputBehavior.FALLBACK_SYNC_INTERVAL_TICKS; i++) {
            silentBus.update();
        }
        assertEquals("Fallback sync must discover external jar refill", 80L, silentInput.snapshotAmount(Aspect.FIRE));
    }

    @Test
    public void rewiringSupplyKeyWithIdenticalBalancesAdvancesRevisionAndSilentUnloadDoesNotNotify() {
        FakeEssentiaNetwork net1 = new FakeEssentiaNetwork();
        FakeEssentiaNetwork net2 = new FakeEssentiaNetwork();
        net1.set(Aspect.FIRE, 100L);
        net2.set(Aspect.FIRE, 100L);

        MEHatchTile busA = createBus("me_aspect_input", net1);
        MEHatchTile busB = createBus("me_aspect_input", net2);
        AspectList hA = busA.findStorageHandler(AspectList.class);
        AspectList hB = busB.findStorageHandler(AspectList.class);

        RecipeInventory inv = new RecipeInventory.Builder(TYPES)
                .add(AspectResourceType.INSTANCE, HatchRole.INPUT, "", 0, hA)
                .add(AspectResourceType.INSTANCE, HatchRole.INPUT, "", 0, hB)
                .build();
        long v1 = inv.refresh();

        busA.behavior(MEGridNodeBehavior.class).connect(net2.bridge(), net2.endpoint());
        busA.update();
        long v2 = inv.refresh();
        assertTrue("Rewiring to a different supply key must advance inventory revision", v2 > v1);

        var ledger = AspectResourceType.INSTANCE.createLedgerView();
        AspectResourceType.INSTANCE.accumulateIntoLedger(hA, ledger);
        AspectResourceType.INSTANCE.accumulateIntoLedger(hB, ledger);
        assertEquals(100L, ledger.available(Aspect.FIRE));

        AtomicInteger notifications = new AtomicInteger();
        ((AspectResourceType.NetworkInput) hA).setChangeListener(notifications::incrementAndGet);
        busA.onChunkUnload();
        assertEquals(0L, ((AspectResourceType.NetworkInput) hA).snapshotAmount(Aspect.FIRE));
        assertEquals("Unload must not notify/dirty unloading chunk", 0, notifications.get());
    }

    @Test
    public void outputBuffer64BitTotalsOverflowClampMultiHatchSpillAndRollbackFallback() {
        // 1) 64-bit totalAmount + overflow-safe add()
        MEAspectOutputBehavior.Buffer buf = new MEAspectOutputBehavior.Buffer(() -> Integer.MAX_VALUE, () -> true);
        buf.add(Aspect.FIRE, Integer.MAX_VALUE);
        buf.add(Aspect.WATER, Integer.MAX_VALUE);
        assertEquals(2L * Integer.MAX_VALUE, buf.totalAmount());
        assertEquals(2L * Integer.MAX_VALUE, buf.amount());

        buf.add(Aspect.FIRE, 500);
        assertEquals(Integer.MAX_VALUE, buf.getAmount(Aspect.FIRE));
        NBTTagCompound tag = new NBTTagCompound();
        buf.writeBufferToNbt(tag);
        assertFalse("64-bit overflowed visSize must still serialize to NBT", tag.isEmpty());

        MEAspectOutputBehavior.Buffer restored = new MEAspectOutputBehavior.Buffer(() -> Integer.MAX_VALUE, () -> true);
        restored.readBufferFromNbt(tag);
        assertEquals(Integer.MAX_VALUE, restored.getAmount(Aspect.FIRE));
        assertEquals(Integer.MAX_VALUE, restored.getAmount(Aspect.WATER));

        // 2) Non-blocking first full output bus must spill to second output bus with room before voiding
        MEAspectOutputBehavior.Buffer out1 = new MEAspectOutputBehavior.Buffer(() -> 100, () -> false);
        MEAspectOutputBehavior.Buffer out2 = new MEAspectOutputBehavior.Buffer(() -> 100, () -> false);
        out1.add(Aspect.EARTH, 100);

        TransactionLog tx1 = new TransactionLog();
        assertTrue(AspectResourceType.INSTANCE.reserveOutput(
                new AspectResourceType.Cost(Aspect.FIRE, 50), 1, Arrays.asList(out1, out2), tx1));
        tx1.commit();
        assertEquals("Secondary output bus must receive 50 ignis", 50, out2.getAmount(Aspect.FIRE));
        assertEquals("Full primary bus must not swallow output while secondary has room", 100L, out1.totalAmount());

        TransactionLog tx2 = new TransactionLog();
        assertTrue(AspectResourceType.INSTANCE.reserveOutput(
                new AspectResourceType.Cost(Aspect.WATER, 80), 1, Arrays.asList(out1, out2), tx2));
        tx2.commit();
        assertEquals(50, out2.getAmount(Aspect.WATER));
        assertEquals(100L, out2.totalAmount());
        assertEquals(100L, out1.totalAmount());

        // 3) MEAspectOutputBehavior captures lastNetwork AFTER pushAll (DriveWatcher self-update does not cause extra
        // tick)
        FakeEssentiaNetwork selfNotifyNet = new FakeEssentiaNetwork();
        selfNotifyNet.totalStorageCap = 30L;
        MEEssentiaEndpoint notifyingEndpoint = new MEEssentiaEndpoint() {
            private final MEEssentiaEndpoint inner = selfNotifyNet.endpoint();

            @Override
            public void setChangeListener(@Nullable Runnable listener) {
                inner.setChangeListener(listener);
            }

            @Override
            public void readAvailableEssentia(BiConsumer<Aspect, Long> sink) {
                inner.readAvailableEssentia(sink);
            }

            @Override
            public long extractEssentia(Aspect aspect, long amount, boolean simulate) {
                return inner.extractEssentia(aspect, amount, simulate);
            }

            @Override
            public long injectEssentia(Aspect aspect, long amount, boolean simulate) {
                long moved = inner.injectEssentia(aspect, amount, simulate);
                if (!simulate && moved > 0L) {
                    selfNotifyNet.notifyStorageChanged();
                }
                return moved;
            }
        };
        MEHatchTile outBus = new MEHatchTile(HATCHES.getById("me_aspect_output"));
        outBus.onLoad();
        outBus.behavior(MEGridNodeBehavior.class).connect(selfNotifyNet.bridge(), notifyingEndpoint);
        outBus.findStorageHandler(AspectList.class).add(Aspect.FIRE, 100);
        outBus.update();
        int callsAfterFirstPush = selfNotifyNet.modulateInjectCalls;
        outBus.update();
        assertEquals(callsAfterFirstPush, selfNotifyNet.modulateInjectCalls);

        // 4) NetworkTransfer rollback falls back to second online participant if primary disconnected mid-commit
        FakeEssentiaNetwork shared = new FakeEssentiaNetwork();
        shared.set(Aspect.FIRE, 100L);
        shared.set(Aspect.WATER, 100L);
        MEHatchTile p1 = createBus("me_aspect_input", shared);
        MEHatchTile p2 = createBus("me_aspect_input", shared);
        TransactionLog rbTx = new TransactionLog();
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.FIRE, 40),
                1,
                Collections.singletonList(p1.findStorageHandler(AspectList.class)),
                rbTx));
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.WATER, 20),
                1,
                Collections.singletonList(p2.findStorageHandler(AspectList.class)),
                rbTx));
        rbTx.record(new TransactionLog.Action() {
            @Override
            public void commit() {
                p1.behavior(MEGridNodeBehavior.class).onPowerChanged(false);
                throw new TransactionLog.TransferRejected("downstream failed after p1 went offline");
            }

            @Override
            public void rollback() {}
        });
        assertThrows(TransactionLog.TransferRejected.class, rbTx::commit);
        assertEquals("Rollback must restore FIRE via online fallback participant p2", 100L, shared.get(Aspect.FIRE));
        assertEquals("Rollback must restore WATER via online fallback participant p2", 100L, shared.get(Aspect.WATER));
    }

    private static AspectList handler(MEHatchTile bus) {
        return bus.findStorageHandler(AspectList.class);
    }

    private static TransactionLog reserveFire(long amount, MEHatchTile... buses) {
        TransactionLog tx = new TransactionLog();
        List<AspectList> handlers = new ArrayList<>();
        for (MEHatchTile bus : buses) handlers.add(handler(bus));
        assertTrue(AspectResourceType.INSTANCE.reserveInput(
                new AspectResourceType.Cost(Aspect.FIRE, amount), 1, handlers, tx));
        return tx;
    }

    private static long availableFire(MEHatchTile... buses) {
        var ledger = AspectResourceType.INSTANCE.createLedgerView();
        for (MEHatchTile bus : buses) AspectResourceType.INSTANCE.accumulateIntoLedger(handler(bus), ledger);
        return ledger.available(Aspect.FIRE);
    }

    private static void failAfterDebit(TransactionLog tx, Runnable beforeFailure) {
        tx.record(new TransactionLog.Action() {
            @Override
            public void commit() {
                beforeFailure.run();
                throw new TransactionLog.TransferRejected("downstream failure");
            }

            @Override
            public void rollback() {}
        });
        assertThrows(TransactionLog.TransferRejected.class, tx::commit);
    }

    @Test
    public void failedRefundSurvivesDropAndIsSpentOnceBeforeNetworkStock() {
        FakeEssentiaNetwork first = new FakeEssentiaNetwork();
        first.set(Aspect.FIRE, 40);
        first.injectCapacityPerCall = 5;
        FakeEssentiaNetwork second = new FakeEssentiaNetwork();
        second.set(Aspect.FIRE, 100);
        second.maxModulateExtract = 10;
        MEHatchTile a = createBus("me_aspect_input", first);
        MEHatchTile b = createBus("me_aspect_input", second);
        assertFalse(a.hasDropNbtData());
        TransactionLog tx = reserveFire(70, a, b);
        assertThrows(TransactionLog.TransferRejected.class, tx::commit);
        assertEquals(5, first.get(Aspect.FIRE));
        assertEquals(100, second.get(Aspect.FIRE));
        assertTrue(a.hasDropNbtData());
        assertEquals(40, availableFire(a));
        ItemStack drop = new BlockHatch(a.spec()).createDropStack(a);
        assertTrue(drop.hasTagCompound());
        a.onChunkUnload();
        MEHatchTile restored = new MEHatchTile(HATCHES.getById("me_aspect_input"));
        restored.readDropNbt(drop.getTagCompound());
        restored.onLoad();
        restored.behavior(MEGridNodeBehavior.class).connect(first.bridge(), first.endpoint());
        restored.update();
        MEHatchTile peer = createBus("me_aspect_input", first);
        assertEquals(40, availableFire(peer, restored, restored));
        int debits = first.modulateExtractCalls;
        failAfterDebit(reserveFire(35, restored), () -> {});
        assertEquals(40, availableFire(restored));
        reserveFire(35, restored).commit();
        assertEquals(debits, first.modulateExtractCalls);
        assertFalse(restored.hasDropNbtData());
        reserveFire(5, restored).commit();
        assertEquals(0, availableFire(peer, restored));
        assertEquals(0, first.get(Aspect.FIRE));
    }

    @Test
    public void rollbackCannotSendRefundToRewiredNetworkEvenAfterAnotherTick() {
        FakeEssentiaNetwork original = new FakeEssentiaNetwork();
        FakeEssentiaNetwork replacement = new FakeEssentiaNetwork();
        original.set(Aspect.FIRE, 100);
        MEHatchTile bus = createBus("me_aspect_input", original);
        failAfterDebit(reserveFire(40, bus), () -> {
            bus.behavior(MEGridNodeBehavior.class).connect(replacement.bridge(), replacement.endpoint());
            bus.update();
        });
        for (int i = 0; i < 70; i++) bus.update();
        assertEquals(0, replacement.modulateInjectCalls);
        assertEquals(60, original.get(Aspect.FIRE));
        assertEquals(40, availableFire(bus));
        reserveFire(40, bus).commit();
        assertEquals(0, replacement.modulateExtractCalls);
    }

    @Test
    public void onlyContributingGridsAreValidatedAndSuccessfulDebitsDoNotRescan() {
        FakeEssentiaNetwork unused = new FakeEssentiaNetwork();
        unused.set(Aspect.WATER, 10);
        FakeEssentiaNetwork used = new FakeEssentiaNetwork();
        used.set(Aspect.FIRE, 200);
        MEHatchTile a = createBus("me_aspect_input", unused);
        MEHatchTile b = createBus("me_aspect_input", used);
        for (int i = 0; i < 100; i++) reserveFire(1, a, b).commit();
        assertEquals(1, unused.readCalls);
        assertEquals(1, used.readCalls);
        TransactionLog tx = reserveFire(10, a, b);
        a.behavior(MEGridNodeBehavior.class).onPowerChanged(false);
        tx.commit();
        assertEquals(90, used.get(Aspect.FIRE));
        assertEquals(90, availableFire(b));
    }

    @Test
    public void sharedSnapshotCoalescesPollsAndPublishesChangesToNonParticipants() {
        FakeEssentiaNetwork grid = new FakeEssentiaNetwork();
        grid.set(Aspect.FIRE, 100);
        List<MEHatchTile> buses = new ArrayList<>();
        for (int i = 0; i < 16; i++) buses.add(createBus("me_aspect_input", grid));
        assertEquals(1, grid.readCalls);
        grid.stored.put(Aspect.FIRE, 120L);
        for (int i = 0; i < MEAspectInputBehavior.FALLBACK_SYNC_INTERVAL_TICKS; i++) {
            for (MEHatchTile bus : buses) bus.update();
        }
        assertEquals(2, grid.readCalls);
        TransactionLog tx = new TransactionLog();
        for (MEHatchTile bus : buses) {
            assertTrue(AspectResourceType.INSTANCE.reserveInput(
                    new AspectResourceType.Cost(Aspect.FIRE, 1), 1, Collections.singletonList(handler(bus)), tx));
        }
        tx.commit();
        assertEquals(2, grid.readCalls);
        reserveFire(4, buses.get(0)).commit();
        for (MEHatchTile bus : buses) assertEquals(100, availableFire(bus));
        grid.set(Aspect.FIRE, 95L);
        for (MEHatchTile bus : buses) bus.update();
        assertEquals(3, grid.readCalls);
        for (MEHatchTile bus : buses) assertEquals(95, availableFire(bus));
        for (MEHatchTile bus : buses) bus.onChunkUnload();
        grid.stored.put(Aspect.FIRE, 50L);
        assertEquals(50, availableFire(createBus("me_aspect_input", grid)));
    }

    @Test
    public void multipleRejectedAspectsCannotStarveAnExtractableRecipe() {
        FakeEssentiaNetwork network = new FakeEssentiaNetwork();
        network.set(Aspect.FIRE, 100);
        network.set(Aspect.WATER, 100);
        network.set(Aspect.EARTH, 100);
        network.denied.add(Aspect.FIRE);
        network.denied.add(Aspect.WATER);
        MEHatchTile bus = createBus("me_aspect_input", network);
        RecipeInventory inv = new RecipeInventory.Builder(TYPES)
                .add(AspectResourceType.INSTANCE, HatchRole.INPUT, "", 0, handler(bus))
                .build();
        RecipeQuery query = new RecipeQuery(
                inv, 0, 0, new ModifierLedger(TYPES.size(), () -> {}).resolved(), 1, false, ConditionContext.EMPTY);
        List<CompiledRecipe> recipes = new ArrayList<>();
        for (String tag : Arrays.asList("aqua", "ignis", "terra")) {
            RecipePrimer primer = RecipeBuilder.newBuilder(tag, "mmceu:limited_access", 20);
            MagicPrimer.addEssentiaInput(primer, tag, 10);
            recipes.add(primer.definition().compile(TYPES));
        }
        CompiledRecipeBook book = new CompiledRecipeBook(TYPES, new ResourceLocation("mmceu:limited_access"), recipes);
        for (int i = 0; i < 3; i++) {
            bus.update();
            ParallelRecipeSolver.Match match = book.find(query, null);
            assertNotNull(match);
            assertEquals(i == 2, match.execution().start());
        }
        assertEquals(90, network.get(Aspect.EARTH));
        network.set(Aspect.EARTH, 120L);
        bus.update();
        assertEquals(0, availableFire(bus));
        for (int i = 0; i < 2 * MEAspectInputBehavior.FALLBACK_SYNC_INTERVAL_TICKS; i++) bus.update();
        assertEquals(0, availableFire(bus));
        assertEquals("terra", book.find(query, null).recipe.id.getPath());
        network.denied.clear();
        for (int i = 0; i < MEAspectInputBehavior.FALLBACK_SYNC_INTERVAL_TICKS; i++) bus.update();
        assertEquals(100, availableFire(bus));
        reserveFire(1, bus).commit();
    }

    @Test
    public void overflowNeverDisplacesReservedOutputsOrLimitsNonBlockingParallelism() {
        for (Aspect first : Arrays.asList(Aspect.FIRE, Aspect.WATER)) {
            Aspect second = first == Aspect.FIRE ? Aspect.WATER : Aspect.FIRE;
            MEAspectOutputBehavior.Buffer discard = new MEAspectOutputBehavior.Buffer(() -> 10, () -> false);
            MEAspectOutputBehavior.Buffer blocking = new MEAspectOutputBehavior.Buffer(() -> 10, () -> true);
            List<AspectList> handlers = Arrays.asList(discard, blocking);
            TransactionLog tx = new TransactionLog();
            assertTrue(
                    AspectResourceType.INSTANCE.reserveOutput(new AspectResourceType.Cost(first, 20), 1, handlers, tx));
            assertTrue(AspectResourceType.INSTANCE.reserveOutput(
                    new AspectResourceType.Cost(second, 10), 1, handlers, tx));
            tx.commit();
            assertEquals(10, discard.getAmount(first));
            assertEquals(10, blocking.getAmount(first));
            assertEquals(0, discard.getAmount(second));
            var huge = new AspectResourceType.Cost(first, 1_500_000_000L);
            assertEquals(2, AspectResourceType.INSTANCE.computeMaxOutputParallel(huge, 2, handlers));
            TransactionLog hugeTx = new TransactionLog();
            assertTrue(AspectResourceType.INSTANCE.reserveOutput(huge, 2, handlers, hugeTx));
            hugeTx.commit();
            assertEquals(10L, discard.totalAmount());
        }
        MEAspectOutputBehavior.Buffer full = new MEAspectOutputBehavior.Buffer(() -> Integer.MAX_VALUE, () -> false);
        full.add(Aspect.FIRE, Integer.MAX_VALUE);
        assertEquals(
                1,
                AspectResourceType.INSTANCE.computeMaxOutputParallel(
                        new AspectResourceType.Cost(Aspect.FIRE, 1), 1, Collections.singletonList(full)));
    }

    @Test
    public void outputFlushBatchesRevisionAndNotification() {
        FakeEssentiaNetwork network = new FakeEssentiaNetwork();
        MEHatchTile bus = createBus("me_aspect_output", network);
        MEAspectOutputBehavior.Buffer buffer = (MEAspectOutputBehavior.Buffer) handler(bus);
        buffer.add(Aspect.FIRE, 10).add(Aspect.WATER, 20).add(Aspect.EARTH, 30);
        long start = buffer.getRevision();
        AtomicInteger calls = new AtomicInteger();
        buffer.setChangeListener(calls::incrementAndGet);
        bus.update();
        assertEquals(start + 1, buffer.getRevision());
        assertEquals(1, calls.get());
        assertEquals(0L, buffer.totalAmount());
        assertEquals(60L, network.totalStored());
    }

    @Test
    public void failedSecondSliceRestoresFirstAndLongRefundSurvivesReload() {
        FakeEssentiaNetwork grid = new FakeEssentiaNetwork();
        long amount = 3_000_000_000L;
        grid.set(Aspect.FIRE, amount);
        MEHatchTile bus = createBus("me_aspect_input", grid);
        grid.throwOnExtractCall = 2;
        TransactionLog failed = reserveFire(amount, bus);
        assertThrows(IllegalStateException.class, failed::commit);
        assertEquals(amount, grid.get(Aspect.FIRE));
        assertEquals(amount, availableFire(bus));
        grid.injectCapacityPerCall = 0;
        failAfterDebit(reserveFire(amount, bus), () -> {});
        assertEquals(0, grid.get(Aspect.FIRE));
        NBTTagCompound saved = bus.writeToNBT(new NBTTagCompound());
        bus.onChunkUnload();
        MEHatchTile restored = new MEHatchTile(HATCHES.getById("me_aspect_input"));
        restored.readFromNBT(saved);
        restored.onLoad();
        restored.behavior(MEGridNodeBehavior.class).connect(grid.bridge(), grid.endpoint());
        restored.update();
        assertEquals(amount, availableFire(restored));
        TransactionLog stale = reserveFire(amount, restored);
        reserveFire(amount, restored).commit();
        assertThrows(TransactionLog.TransferRejected.class, stale::commit);
        assertEquals(0L, availableFire(restored));
        assertFalse(restored.hasDropNbtData());
    }

    @Test
    public void mixedRefundAndNetworkRollbackPreservesBothBalancesAndDeduplicatesPeers() {
        FakeEssentiaNetwork network = new FakeEssentiaNetwork();
        network.set(Aspect.FIRE, 100L);
        network.injectCapacityPerCall = 0L;
        MEHatchTile a = createBus("me_aspect_input", network);
        MEHatchTile b = createBus("me_aspect_input", network);
        failAfterDebit(reserveFire(30, b), () -> {});
        assertEquals(70L, network.get(Aspect.FIRE));
        failAfterDebit(reserveFire(50, a, b), () -> {});
        assertEquals(50L, network.get(Aspect.FIRE));
        assertEquals(100L, availableFire(a, b));
        int before = network.modulateExtractCalls;
        reserveFire(50, a, b).commit();
        assertEquals(before, network.modulateExtractCalls);
        assertEquals(50L, availableFire(a, b));
    }

    @Test
    public void outputRollbackRestoresTotalsAndDetectsRawAspectListWrites() {
        MEAspectOutputBehavior.Buffer buffer = new MEAspectOutputBehavior.Buffer(() -> 100, () -> false);
        buffer.aspects.put(Aspect.FIRE, 30);
        assertEquals(30L, buffer.totalAmount());
        TransactionLog tx = new TransactionLog();
        assertTrue(AspectResourceType.INSTANCE.reserveOutput(
                new AspectResourceType.Cost(Aspect.WATER, 80), 1, Collections.singletonList(buffer), tx));
        failAfterDebit(tx, () -> assertEquals(100L, buffer.totalAmount()));
        assertEquals(30L, buffer.totalAmount());
        assertEquals(0, buffer.getAmount(Aspect.WATER));
    }
}
