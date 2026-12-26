package com.shiver.mmceu.compat.top;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.compat.ae2.*;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.ae2.MEGridBridge;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.compat.mekanism.GasRequirementStack;
import com.shiver.mmceu.compat.top.section.EnergySection;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.resource.*;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class TopSectionChainTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private final TopSectionChain chain = TopSectionChain.defaults();
    private final TopContext normal = new TopContext(false, false, false);
    private final List<String> lines = new ArrayList<>();

    private String render(TileController tile, TopContext context) {
        lines.clear();
        chain.appendController(tile, context, lines::add);
        return String.join("\n", lines);
    }

    @Test
    public void probeOnlyRunsOnServerForFormedIdleMachinesAndShowsCachedProducts() throws Exception {
        for (int slots : new int[] {1, 2}) {
            try (ControllerFixture f = new ControllerFixture(1, slots, 6)) {
                var callbacks = new com.shiver.mmceu.api.recipe.RecipeCallbacks.Builder();
                var calls = new java.util.concurrent.atomic.AtomicInteger();
                callbacks.dynamicOutput(machine -> {
                    calls.incrementAndGet();
                    return java.util.Collections.singletonList(new ItemStack(Items.EMERALD, 4));
                });
                ResourceLocation id = f.definition.meta.id;
                var recipe = new com.shiver.mmceu.api.recipe.CompiledRecipe.Builder(id, ControllerFixture.RECIPE)
                        .duration(30)
                        .parallel(1)
                        .callbacks(callbacks.build())
                        .add(new com.shiver.mmceu.api.recipe.RecipeRequirement<>(
                                com.shiver.mmceu.hatch.resource.BuiltinResources.ITEM,
                                com.shiver.mmceu.api.hatch.HatchRole.INPUT,
                                new com.shiver.mmceu.hatch.resource.ItemRequirementStack(Items.COAL, 0, 1)))
                        .build(f.types::ordinalOf);
                var book = new com.shiver.mmceu.recipe.CompiledRecipeBook(
                        f.types, id, java.util.Collections.singletonList(recipe));
                var driver = new com.shiver.mmceu.recipe.CompiledRecipeDriver(book);
                TileController tile =
                        new TileController(f.definition, net.minecraft.util.EnumFacing.NORTH, f.types, driver);
                tile.attach(f.scheduler, f.index, f);
                assertFalse(render(tile, normal).contains("mmceu.probe."));
                f.form();
                assertFalse(render(tile, new TopContext(false, false, true)).contains("mmceu.probe."));
                tile.setDisabled(true);
                assertFalse(render(tile, normal).contains("mmceu.probe."));
                tile.setDisabled(false);
                assertTrue(render(tile, normal).contains("§c{*mmceu.probe.item*} · {*item.coal.name*}"));
                assertEquals(0, calls.get());
                f.hatches[0].storage.getItems().setStackInSlot(0, new ItemStack(Items.COAL));
                for (int i = 1; i <= 4; i++) {
                    f.scheduler.tick(i);
                    f.scheduler.awaitIdle();
                }
                String server = render(tile, normal);
                assertTrue(server, server.contains(new ItemStack(Items.EMERALD).getDisplayName() + " ×4"));
                assertFalse(server.contains("mmceu.probe."));
                List<ItemStack> icons = new ArrayList<>();
                chain.appendController(tile, normal, new TopLineSink() {
                    public void line(String text) {}

                    public void item(ItemStack stack, String amount) {
                        assertEquals("4", amount);
                        icons.add(stack);
                    }
                });
                assertEquals(1, icons.size());
                assertSame(Items.EMERALD, icons.get(0).getItem());
                assertEquals(1, icons.get(0).getCount());
                assertEquals(1, calls.get());
            }
        }
    }

    @Test
    public void ownerBlueprintAndFaultsStopBeforeRuntime() throws Exception {
        TileController unbound = new TileController();
        java.util.UUID owner = java.util.UUID.randomUUID();
        unbound.setOwner(owner, "Alice");
        assertEquals("§b{*top.machine.owner*}§cAlice\n§c{*top.machine.structure.none*}", render(unbound, normal));
        TopContext self = new TopContext(false, false, false, owner, false, false, id -> false);
        assertTrue(render(unbound, self).startsWith("§b{*top.machine.owner*}§a{*top.machine.owner.self*}"));
        unbound.setOwner(owner, null);
        assertTrue(render(unbound, normal).contains("§e{*top.machine.owner.unknown*}(UUID: " + owner + ")"));
        unbound.setBlueprintStack(new ItemStack(Items.PAPER));
        assertTrue(render(unbound, normal).endsWith("§c{*top.machine.structure.none*}"));
        TopContext dedicated = new TopContext(false, false, false, owner, false, true, id -> false);
        assertTrue(render(unbound, dedicated).endsWith("§c{*top.machine.structure.none*}"));
        assertEquals("§e{*top.machine.structure.requires_blueprint*}", render(new TileController(), dedicated));
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            TileController tile = f.attach(0, new ControllerFixture.Driver());
            assertEquals("§c{*top.machine.structure.none*}", render(tile, normal));
            f.form();
            f.validator.onChunkUnload(0, 0);
            StructureDiagnostic.Builder faults = new StructureDiagnostic.Builder();
            faults.add(-8, 72, 1, StructureDiagnostic.FaultKind.WRONG_STATE, "stone");
            tile.structure().onDiagnosticUpdated(faults.build());
            assertEquals(
                    "§e{*top.mmceu.structure.partial_unloaded*}\n§c{*mmce.world_preview.fault.WRONG_STATE*} (-8, 72, 1)",
                    render(tile, normal));
        }
    }

    private static void tick(ControllerFixture f, int first, int last) throws Exception {
        for (int i = first; i <= last; i++) {
            f.scheduler.tick(i);
            f.scheduler.awaitIdle();
        }
    }

    @Test
    public void singleAndFactoryUseLiveStatusAndProgress() throws Exception {
        for (int slots : new int[] {1, 2}) {
            try (ControllerFixture f = new ControllerFixture(1, slots, 6)) {
                ControllerFixture.Driver driver = new ControllerFixture.Driver();
                driver.automatic = true;
                driver.full = true;
                TileController tile = f.attach(0, driver);
                f.form();
                assertTrue(render(tile, normal).contains("§c{*gui.controller.status.no_recipe*}"));
                tick(f, 1, 4);
                String working = render(tile, normal);
                assertTrue(working, working.startsWith("§a{*top.machine.structure.found*}\n§a{*top.machine.working*}"));
                assertTrue(working, working.contains("{*top.recipe.progress*}:  40%"));
                assertEquals(slots > 1, working.contains("top.factory.thread.running"));
                assertTrue(render(tile, new TopContext(false, true, false)).contains("0.1 s / 0.3 s"));
                tile.setDisabled(true);
                assertTrue(render(tile, normal).contains("§c{*gui.controller.status.redstone_stopped*}"));
                tile.setDisabled(false);
                tick(f, 5, 12);
                assertTrue(render(tile, normal).contains("§c{*top.mmceu.state.output_blocked*}"));
                List<Boolean> colors = new ArrayList<>();
                chain.appendController(tile, normal, new TopLineSink() {
                    public void line(String text) {}

                    public void progress(long elapsed, long total, String label, boolean failed) {
                        colors.add(failed);
                    }
                });
                assertEquals(slots, colors.size());
                assertFalse(colors.contains(false));
            }
        }
    }

    @Test
    public void extensionOrderingAndDetailedTimings() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            ControllerFixture.Driver driver = new ControllerFixture.Driver();
            driver.automatic = true;
            driver.duration = 1200;
            TileController tile = f.attach(0, driver);
            f.form();
            chain.add(new ITopSectionProvider() {
                public int priority() {
                    return 15;
                }

                public void appendController(TileController t, TopContext ctx, TopLineSink sink) {
                    sink.line("pack");
                }
            });
            tile.metrics().recordActive(1000);
            tile.metrics().recordActive(9000);
            String result = render(tile, new TopContext(true, false, false));
            assertEquals("pack", lines.get(1));
            assertTrue(result, result.endsWith("§bCPU Usage: §a~5.00μs  §bP95: 9.00μs"));
            tick(f, 1, 3);
            assertTrue(render(tile, normal).contains("0.08%"));
            assertFalse(render(tile, normal).contains("P95"));
            var config = com.shiver.mmceu.core.config.MMCEUConfig.current.top;
            boolean before = config.showRecipeProgressBarDecimalPoints;
            try {
                config.showRecipeProgressBarDecimalPoints = false;
                assertTrue(render(tile, normal).contains(":  0%"));
            } finally {
                config.showRecipeProgressBarDecimalPoints = before;
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void builtinAndPackFormattersSeeAttachedHandlers() {
        ControllerFixture.Hatch hatch = new ControllerFixture.Hatch();
        hatch.storage.getItems().setStackInSlot(0, new ItemStack(Items.APPLE, 3));
        assertEquals(123, hatch.storage.getFluids().fill(new FluidStack(FluidRegistry.WATER, 123), true));
        hatch.storage.getEnergy().setEnergyLong(456);
        chain.appendHatch(hatch, normal, lines::add);
        assertTrue(lines.toString(), lines.isEmpty());
        long capacity = 5_000_000_000L;
        var big = new TileHatchStatic(HatchSpec.builder("large_energy")
                .resource(BuiltinResources.ENERGY)
                .behavior(StorageBehaviors.energy(capacity, capacity, capacity))
                .build());
        big.findStorageHandler(com.shiver.mmceu.hatch.storage.LongEnergyStorage.class)
                .setEnergyLong(3_456_789_123L);
        chain.appendHatch(big, normal, lines::add);
        assertEquals(Collections.singletonList("§b3,456,789,123 / 5,000,000,000 FE"), lines);
        ResourceType<String, String, FlatItemStorage> custom =
                (ResourceType<String, String, FlatItemStorage>) Proxy.newProxyInstance(
                        getClass().getClassLoader(), new Class<?>[] {ResourceType.class}, (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "id":
                                    return new ResourceLocation("pack:custom");
                                case "handlerClass":
                                    return FlatItemStorage.class;
                                case "topFormatter":
                                    return (ResourceTopFormatter<FlatItemStorage>)
                                            (h, sink) -> sink.accept("pack slots=" + h.getSlots());
                                default:
                                    throw new AssertionError(method);
                            }
                        });
        TileHatchStatic pack = new TileHatchStatic(HatchSpec.builder("custom")
                .resource(custom)
                .behavior(StorageBehaviors.custom(custom, () -> new FlatItemStorage(7), StorageBehaviors.ITEMS))
                .build());
        lines.clear();
        chain.appendHatch(pack, normal, lines::add);
        assertEquals(Collections.singletonList("pack slots=7"), lines);
    }

    @Test
    public void gasHatchEmitsOnlyOccupiedTanksWithLocalizedIcons() {
        var registry = new com.shiver.mmceu.hatch.HatchRegistry();
        com.shiver.mmceu.hatch.builtin.BuiltinHatches.registerAll(registry);
        new com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin().registerHatches(registry);
        var tile = new TileHatchStatic(registry.getById("fluid_input_normal"));
        var ctx = new TopContext(false, false, false, null, false, false, "mekanism"::equals);
        chain.appendHatch(tile, ctx, lines::add);
        assertTrue(lines.isEmpty());
        var gas = new mekanism.api.gas.Gas("test_hatch_gas", 0x123456);
        tile.findStorageHandler(com.shiver.mmceu.compat.mekanism.FlatGasStorage.class)
                .fill(gas, 250, true);
        chain.appendHatch(tile, ctx, new TopLineSink() {
            public void line(String value) {
                fail(value);
            }

            public void material(ResourceLocation icon, int tint, String name, String amount) {
                assertEquals(gas.getIcon(), icon);
                assertEquals(gas.getTint(), tint);
                assertEquals(TopLang.loc(gas.getTranslationKey()), name);
                lines.add(amount);
            }
        });
        assertEquals(Collections.singletonList("250/1000 mB"), lines);
    }

    @Test
    public void parallelHatchesAndGridStateUseOnlyTheAttachedBehaviors() {
        TileHatchStatic parallel = new TileHatchStatic(HatchSpec.builder("parallel")
                .role(HatchRole.CONTROL)
                .behavior(new ParallelBehavior(32))
                .build());
        parallel.behavior(ParallelBehavior.class).setParallel(7);
        var config = com.shiver.mmceu.core.config.MMCEUConfig.current.top;
        boolean previous = config.showParallelControllerInfo;
        try {
            config.showParallelControllerInfo = true;
            chain.appendHatch(parallel, normal, lines::add);
            assertTrue(lines.contains("§b{*top.parallelism*}§a7"));
            assertTrue(lines.contains("§6{*top.max_parallelism*}§e32"));
            config.showParallelControllerInfo = false;
            lines.clear();
            chain.appendHatch(parallel, normal, lines::add);
            assertTrue(lines.isEmpty());
        } finally {
            config.showParallelControllerInfo = previous;
        }

        var registry = new com.shiver.mmceu.hatch.HatchRegistry();
        new AE2CompatPlugin(true).registerHatches(registry);
        var bridge = new MEGridBridge() {
            public boolean powered() {
                return true;
            }

            public boolean hasChannels() {
                return false;
            }

            public void notifyPatternsChanged() {}
        };
        MENetworkTransferEndpoint endpoint = (MENetworkTransferEndpoint) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {MENetworkTransferEndpoint.class},
                (proxy, method, args) -> {
                    assertEquals("setChangeListener", method.getName());
                    return null;
                });
        TopContext ae = new TopContext(false, false, false, null, false, false, "appliedenergistics2"::equals);
        for (String id :
                "item_input item_output fluid_input fluid_output gas_input gas_output pattern_provider".split(" ")) {
            HatchSpec spec = registry.getById("me_" + id);
            TileHatch hatch = spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
            MEGridNodeBehavior node = hatch.behavior(MEGridNodeBehavior.class);
            lines.clear();
            chain.appendHatch(hatch, ae, lines::add);
            assertEquals(id, Collections.singletonList("§c{*top.mmceu.me.offline*}"), lines);
            node.connect(bridge, endpoint);
            lines.clear();
            chain.appendHatch(hatch, ae, lines::add);
            assertEquals(id, Collections.singletonList("§e{*top.mmceu.me.missing_channel*}"), lines);
            node.onChannelsChanged(true);
            lines.clear();
            chain.appendHatch(hatch, ae, lines::add);
            assertEquals(id, Collections.singletonList("§a{*top.mmceu.me.online*}"), lines);
            node.onPowerChanged(false);
            lines.clear();
            chain.appendHatch(hatch, ae, lines::add);
            assertEquals(id, Collections.singletonList("§c{*top.mmceu.me.offline*}"), lines);
        }
    }

    @Test
    public void factoryPreviewsMergeScaledProductsAcrossAllSlotsWithoutRolling() {
        try (ControllerFixture f = new ControllerFixture(1, 8, 6)) {
            var gas = new mekanism.api.gas.Gas("top_test", 0x125634);
            var gasType = com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin.GAS;
            f.types.register(gasType);
            var id = f.definition.meta.id;
            var meta = new com.shiver.mmceu.structure.spec.MachineMeta(
                    id,
                    "test",
                    "Test",
                    0,
                    Collections.emptyList(),
                    8,
                    false,
                    Collections.emptyList(),
                    Collections.singletonList("core.alpha"));
            var definition = new com.shiver.mmceu.structure.spec.MachineDefinition(
                    meta, f.definition.blueprint, f.definition.behavior, f.definition.visual);
            var spec = new ItemSpec(
                    null,
                    1,
                    3,
                    0,
                    1,
                    null,
                    Collections.singletonList((machine, stack) -> {
                        throw new AssertionError("preview rerolled a product");
                    }),
                    null,
                    false,
                    false);
            var tagged = new NBTTagCompound();
            tagged.setString("kind", "separate");
            var recipe = new CompiledRecipe.Builder(id, ControllerFixture.RECIPE)
                    .duration(2400)
                    .parallel(2)
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ENERGY,
                            HatchRole.INPUT,
                            new EnergyRequirementStack(1250, true),
                            true,
                            1,
                            "",
                            true,
                            false))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ENERGY,
                            HatchRole.OUTPUT,
                            new EnergyRequirementStack(100, true),
                            true,
                            1,
                            "",
                            true,
                            false))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.EMERALD, 0, 2)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM,
                            HatchRole.OUTPUT,
                            new ItemRequirementStack(Items.EMERALD, 0, 3).withSpec(spec)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM,
                            HatchRole.OUTPUT,
                            new ItemRequirementStack(Items.EMERALD, 0, tagged, 1)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.FLUID,
                            HatchRole.OUTPUT,
                            new FluidRequirementStack(FluidRegistry.WATER, 11)))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.FLUID,
                            HatchRole.OUTPUT,
                            new FluidRequirementStack(FluidRegistry.WATER, 3),
                            true,
                            1,
                            "",
                            true,
                            false))
                    .add(new RecipeRequirement<>(gasType, HatchRole.OUTPUT, new GasRequirementStack(gas, 7)))
                    .add(new RecipeRequirement<>(
                            gasType, HatchRole.OUTPUT, new GasRequirementStack(gas, 2), true, 1, "", true, false))
                    .build(f.types::ordinalOf);
            var book = new com.shiver.mmceu.recipe.CompiledRecipeBook(f.types, id, Collections.singletonList(recipe));
            var driver = new com.shiver.mmceu.recipe.CompiledRecipeDriver(book);
            TileController tile = new TileController(definition, net.minecraft.util.EnumFacing.NORTH, f.types, driver);
            NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
            var slots = saved.getTagList("Slots", 10);
            for (int i = 0; i < 8; i++) {
                var data = slots.getCompoundTagAt(i);
                data.setString("Recipe", ControllerFixture.RECIPE.toString());
                data.setString("State", "ACTIVE_TICK");
                data.setInteger("Parallel", 2);
                data.setLong("Elapsed", 123);
                data.setLong("Duration", 1200);
                data.setDouble("DurationMultiplier", 2);
                for (int b = 0; b < recipe.inputCount() + recipe.outputCount(); b++) {
                    data.setDouble("Multiplier" + b, b == 0 ? 1.25 : 1);
                }
                NBTTagList bonuses = new NBTTagList();
                var bonus = new ItemStack(Items.EMERALD).writeToNBT(new NBTTagCompound());
                bonus.setLong("Amount", 4);
                bonuses.appendTag(bonus);
                data.setTag("DynamicOutputs", bonuses);
            }
            tile.readFromNBT(saved);
            tile.attach(f.scheduler, f.index, f);
            f.form();
            TopContext mek = new TopContext(false, false, false, null, true, false, "mekanism"::equals);
            String text = render(tile, mek);
            assertTrue(text, text.contains("§b{*top.energy.input*}§c50k FE/t"));
            assertTrue(text, text.contains("§b{*top.energy.output*}§c3.2k FE/t"));
            assertTrue(text, text.contains("§a7§b {*top.factory.thread.running*}§r / §e8"));
            assertTrue(text, text.contains("{*top.parallelism*}§a16"));
            assertTrue(
                    text,
                    text.indexOf("§9{*core.alpha*}") >= 0
                            && text.indexOf("§9{*core.alpha*}") < text.indexOf("§b{*top.factory.thread*}1"));
            assertEquals(6, lines.stream().filter(l -> l.contains("10.25%")).count());
            assertTrue(text, text.contains("§b{*top.recipe.outputs*}"));
            assertTrue(text, text.contains(" ×80–112"));
            assertTrue(text, text.contains(" ×16\n"));
            assertTrue(text, text.contains(" ×176 mB\n") && text.contains(" ×48 mB/t"));
            assertTrue(text, text.contains(" ×112 mB\n") && text.contains(" ×32 mB/t"));
            assertFalse(render(tile, normal).contains(" ×32 mB/t"));
            String full = render(tile, new TopContext(false, true, false));
            assertTrue(full, full.contains("49,984 FE/t") && full.contains("6.2 s / 60.0 s"));
            assertEquals("12.5k", EnergySection.format(12500, false));
            assertEquals("1.2M", EnergySection.format(1200000, false));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> tile.slots().get(0).outputPreview().clear());
        }
    }

    @Test
    public void topFactoryCodecAndNativeProgressStyles() throws Exception {
        int previous = ElementOutputIcon.ID;
        try {
            var factory = new java.util.concurrent.atomic.AtomicReference<mcjty.theoneprobe.api.IElementFactory>();
            MMCEUTopProvider provider = new MMCEUTopProvider();
            provider.apply((mcjty.theoneprobe.api.ITheOneProbe) Proxy.newProxyInstance(
                    getClass().getClassLoader(),
                    new Class<?>[] {mcjty.theoneprobe.api.ITheOneProbe.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("registerElementFactory")) {
                            factory.set((mcjty.theoneprobe.api.IElementFactory) args[0]);
                            return 71;
                        }
                        assertSame(provider, args[0]);
                        return null;
                    }));
            var original = new ElementOutputIcon(new ResourceLocation("mmceu:blocks/test"), 0xFFA01234);
            var buf = io.netty.buffer.Unpooled.buffer();
            var copy = io.netty.buffer.Unpooled.buffer();
            try {
                original.toBytes(buf);
                var restored = factory.get().createElement(buf.duplicate());
                assertEquals(71, restored.getID());
                assertEquals(24, restored.getWidth());
                assertEquals(20, restored.getHeight());
                restored.toBytes(copy);
                assertEquals(buf, copy);
            } finally {
                buf.release();
                copy.release();
            }
        } finally {
            ElementOutputIcon.ID = previous;
        }
        List<mcjty.theoneprobe.api.IProgressStyle> styles = new ArrayList<>();
        mcjty.theoneprobe.api.IProbeInfo info = (mcjty.theoneprobe.api.IProbeInfo) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {mcjty.theoneprobe.api.IProbeInfo.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "defaultLayoutStyle":
                            return new mcjty.theoneprobe.apiimpl.styles.LayoutStyle();
                        case "defaultProgressStyle":
                            return new mcjty.theoneprobe.apiimpl.styles.ProgressStyle();
                        case "vertical":
                            assertEquals(
                                    Integer.valueOf(0x801E90FF),
                                    ((mcjty.theoneprobe.api.ILayoutStyle) args[0]).getBorderColor());
                            break;
                        case "progress":
                            styles.add((mcjty.theoneprobe.api.IProgressStyle) args[2]);
                            break;
                    }
                    return proxy;
                });
        TopLineSink box = new MMCEUTopProvider.Sink(info).box();
        box.progress(1, 2, "50%", false);
        box.progress(2, 2, "100%", true);
        assertEquals(0xCC54FF9F, styles.get(0).getFilledColor());
        assertEquals(0xCCFF6347, styles.get(1).getFilledColor());
        assertEquals(0xCCFF4500, styles.get(1).getAlternatefilledColor());
        assertEquals("100%", styles.get(1).getPrefix());
        assertEquals(mcjty.theoneprobe.api.NumberFormat.NONE, styles.get(1).getNumberFormat());
    }

    @Test
    public void commonSectionsAndServerCodecLinkWithoutOptionalRenderers() throws Exception {
        java.net.URL classes =
                java.nio.file.Paths.get("build/classes/java/main").toUri().toURL();
        String root = "com.shiver.mmceu.compat.top.";
        try (java.net.URLClassLoader loader =
                new java.net.URLClassLoader(
                        new java.net.URL[] {classes}, getClass().getClassLoader()) {
                    @Override
                    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                        if (name.startsWith("net.minecraft.client.")
                                || name.startsWith("mcjty.theoneprobe.rendering.")
                                || name.startsWith("mekanism.")
                                || name.startsWith("appeng.")
                                || name.startsWith("com.shiver.mmceu.compat.ae2.")
                                || name.startsWith("com.shiver.mmceu.compat.mekanism.")
                                || name.equals(root + "ElementOutputIcon$Client")) {
                            throw new AssertionError("Unexpected server link " + name);
                        }
                        if (!name.startsWith(root)) {
                            return super.loadClass(name, resolve);
                        }
                        Class<?> type = findLoadedClass(name);
                        if (type == null) {
                            type = findClass(name);
                        }
                        if (resolve) {
                            resolveClass(type);
                        }
                        return type;
                    }
                }) {
            Class.forName(root + "TopSectionChain", true, loader)
                    .getMethod("defaults")
                    .invoke(null);
            Class.forName(root + "MMCEUTopProvider", true, loader)
                    .getConstructor()
                    .newInstance();
            var icon = Class.forName(root + "ElementOutputIcon", true, loader);
            var buf = io.netty.buffer.Unpooled.buffer();
            try {
                var element = (mcjty.theoneprobe.api.IElement) icon.getConstructor(ResourceLocation.class, int.class)
                        .newInstance(new ResourceLocation("mmceu:blocks/test"), 0x112233);
                element.toBytes(buf);
                icon.getConstructor(io.netty.buffer.ByteBuf.class).newInstance(buf);
                assertEquals(0, buf.readableBytes());
            } finally {
                buf.release();
            }
        }
    }
}
