package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class TopSectionChainTest {
    @BeforeClass public static void init() { Bootstrap.register(); }
    private final TopSectionChain chain = TopSectionChain.defaults();
    private final TopContext normal = new TopContext(false, false, false);
    private final List<String> lines = new ArrayList<>();

    private String render(TileController tile, TopContext context) {
        lines.clear();
        chain.appendController(tile, context, lines::add);
        return String.join("\n", lines);
    }

    @Test public void probeOnlyRunsOnServerForFormedIdleMachinesAndShowsCachedProducts() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            var callbacks = new com.shiver.mmceu.api.recipe.RecipeCallbacks.Builder();
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            callbacks.dynamicOutput(machine -> {
                calls.incrementAndGet();
                return java.util.Collections.singletonList(new ItemStack(Items.EMERALD, 4));
            });
            ResourceLocation id = f.definition.meta.id;
            var recipe = new com.shiver.mmceu.api.recipe.CompiledRecipe.Builder(id, ControllerFixture.RECIPE)
                    .duration(30).parallel(1).callbacks(callbacks.build())
                    .add(new com.shiver.mmceu.api.recipe.RecipeRequirement<>(
                            com.shiver.mmceu.hatch.resource.BuiltinResources.ITEM, com.shiver.mmceu.api.hatch.HatchRole.INPUT,
                            new com.shiver.mmceu.hatch.resource.ItemRequirementStack(Items.COAL, 0, 1))).build(f.types::ordinalOf);
            var book = new com.shiver.mmceu.recipe.CompiledRecipeBook(f.types, id, java.util.Collections.singletonList(recipe));
            var driver = new com.shiver.mmceu.recipe.CompiledRecipeDriver(book);
            TileController tile = new TileController(f.definition, net.minecraft.util.EnumFacing.NORTH, f.types, driver);
            tile.attach(f.scheduler, f.index, f);
            assertFalse(render(tile, normal).contains("mmceu.probe."));
            f.form();
            assertFalse(render(tile, new TopContext(false, false, true)).contains("mmceu.probe."));
            tile.setDisabled(true);
            assertFalse(render(tile, normal).contains("mmceu.probe."));
            tile.setDisabled(false);
            assertTrue(render(tile, normal).contains("{*mmceu.probe.item*} · minecraft:coal"));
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
                public void item(ItemStack stack) { icons.add(stack); }
            });
            assertEquals(1, icons.size());
            assertSame(Items.EMERALD, icons.get(0).getItem());
            assertEquals(4, icons.get(0).getCount());
            assertEquals(1, calls.get());
        }
    }

    @Test public void faultsProgressSpeedAndBottlenecksUseLiveController() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            ControllerFixture.Driver driver = new ControllerFixture.Driver();
            driver.automatic = true;
            TileController tile = f.attach(0, driver);
            assertTrue(render(tile, normal).contains("{*top.mmceu.state.unformed*}"));
            f.form();
            assertTrue(render(tile, normal).contains("{*top.mmceu.state.sleep*}"));
            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            String server = render(tile, normal);
            assertTrue(server, server.contains("{*top.mmceu.state.timed_wait*}") && server.contains("{*top.mmceu.active_recipes*} 1/1"));
            assertTrue(server, server.contains("{*top.mmceu.side.server*} #1") && server.contains("0.0%")
                    && server.contains("{*top.mmceu.remaining*} 5 {*top.mmceu.ticks*}"));
            assertTrue(lines.contains("0/5"));
            assertTrue(server.contains("{*top.mmceu.parallel*} 1/1") && server.contains("×1.00"));
            assertFalse(server.contains("top.mmceu.perf.avg"));
            assertTrue(render(tile, new TopContext(false, false, true)).contains("{*top.mmceu.side.client*} #1"));
            f.scheduler.tick(4);
            assertTrue(render(tile, normal).contains("40.0%"));
            assertTrue(lines.contains("2/5"));
            f.validator.onChunkUnload(0, 0);
            assertTrue(render(tile, normal).contains("{*top.mmceu.state.partial_unloaded*}"));
            tile.metrics().update(MachineState.OUTPUT_BLOCKED, BlockingReason.OUTPUT_FULL);
            StructureDiagnostic.Builder faults = new StructureDiagnostic.Builder();
            faults.add(-8, 72, 1, StructureDiagnostic.FaultKind.WRONG_STATE, "stone");
            tile.structure().onDiagnosticUpdated(faults.build());
            String blocked = render(tile, normal);
            assertTrue(blocked, blocked.contains("{*gui.diagnostic.bottleneck.output_full*}") && blocked.contains("{*top.mmceu.faults*} 1"));
            assertTrue(blocked, blocked.contains("{*mmce.world_preview.fault.WRONG_STATE*} (-8, 72, 1) stone"));
        }
    }

    @Test public void extensionOrderingAndDetailedTimings() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            TileController tile = f.attach(0, new ControllerFixture.Driver());
            chain.add(new ITopSectionProvider() {
                public int priority() { return 15; }
                public void appendController(TileController t, TopContext ctx, TopLineSink sink) { sink.line("pack"); }
            });
            tile.metrics().recordActive(1000);
            tile.metrics().recordActive(9000);
            for (TopContext ctx : new TopContext[]{new TopContext(true, false, false), new TopContext(false, true, false)}) {
                String result = render(tile, ctx);
                assertEquals("pack", lines.get(1));
                assertTrue(result, result.endsWith("{*top.mmceu.perf.avg*} 5.00 µs  {*top.mmceu.perf.p95*} 9.00 µs"));
            }
        }
    }

    @Test @SuppressWarnings("unchecked") public void builtinAndPackFormattersSeeAttachedHandlers() {
        ControllerFixture.Hatch hatch = new ControllerFixture.Hatch();
        hatch.storage.getItems().setStackInSlot(0, new ItemStack(Items.APPLE, 3));
        assertEquals(123, hatch.storage.getFluids().fill(new FluidStack(FluidRegistry.WATER, 123), true));
        hatch.storage.getEnergy().setEnergyLong(456);
        chain.appendHatch(hatch, normal, lines::add);
        assertEquals("{*tile.mmceu.runtime_test.name*} ({*top.mmceu.role.hybrid*})", lines.get(0));
        assertTrue(lines.toString(), lines.contains("minecraft:apple:0 ×3"));
        assertTrue(lines.toString(), lines.contains("water 123/100000 mB"));
        assertTrue(lines.toString(), lines.contains("456/200000 FE"));
        ResourceType<String, String, FlatItemStorage> custom = (ResourceType<String, String, FlatItemStorage>)
                Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ResourceType.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "id": return new ResourceLocation("pack:custom");
                        case "handlerClass": return FlatItemStorage.class;
                        case "topFormatter": return (ResourceTopFormatter<FlatItemStorage>)
                                (h, sink) -> sink.accept("pack slots=" + h.getSlots());
                        default: throw new AssertionError(method);
                    }
                });
        TileHatchStatic pack = new TileHatchStatic(HatchSpec.builder("custom").resource(custom)
                .behavior(StorageBehaviors.custom(custom, () -> new FlatItemStorage(7), StorageBehaviors.ITEMS)).build());
        lines.clear();
        chain.appendHatch(pack, normal, lines::add);
        assertEquals("pack slots=7", lines.get(1));
    }
}
