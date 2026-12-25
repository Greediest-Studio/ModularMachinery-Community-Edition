package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ModifierLedger;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.init.Bootstrap;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class ControllerDiagnosticModelTest {
    @BeforeClass public static void init() { Bootstrap.register(); }

    @Test public void realControllerTimingSourcesAndProjectionSurviveWireRoundTrip() {
        try (ControllerFixture fixture = new ControllerFixture(1, 4, 6)) {
            TileController tile = fixture.attach(0, new ControllerFixture.Driver());
            AtomicInteger clicks = new AtomicInteger();
            ControllerDiagnosticModel initial = ControllerDiagnosticModel.capture(tile);
            assertEquals(MachineState.UNFORMED, initial.state);
            assertTrue(initial.highlight((p, id, facing, faults) -> clicks.incrementAndGet()));
            fixture.form();
            assertEquals(MachineState.SLEEP, tile.state());
            assertFalse(ControllerDiagnosticModel.capture(tile).highlight((p, id, facing, faults) -> fail()));
            for (int i = 1; i <= 100; i++) tile.metrics().recordActive(i * 1000L);
            for (ModifierLedger.Layer layer : ModifierLedger.Layer.values())
                tile.modifiers().set(layer, 42, new ModifierLedger.Factor(0, .5, 2, 1));
            StructureDiagnostic.Builder faults = new StructureDiagnostic.Builder();
            faults.add(-17, 77, 403, StructureDiagnostic.FaultKind.WRONG_STATE, "stone");
            tile.structure().onDiagnosticUpdated(faults.build());
            tile.metrics().recipeFailure("wrong heat");
            PanelSnapshot packet = new PanelSnapshot(new PanelContainer(tile));
            ByteBuf buf = Unpooled.buffer();
            PanelSnapshot decoded = new PanelSnapshot();
            try {
                packet.toBytes(buf);
                decoded.fromBytes(buf);
                assertEquals(0, buf.readableBytes());
            } finally { buf.release(); }
            ControllerDiagnosticModel data = decoded.diagnostic;
            assertEquals("wrong heat", data.bottleneckKey());
            assertEquals("wrong heat", data.bottleneck((key, args) -> { throw new AssertionError(key); }));
            assertEquals("能量不足 50%", com.shiver.mmceu.recipe.DiagnosticText.resolve("能量不足 50%",
                    key -> { throw new AssertionError(key); }));
            assertEquals(50.5, data.avgMicros, .001);
            assertEquals(95, data.p95Micros, .001);
            assertEquals(99, data.p99Micros, .001);
            assertEquals(3, data.modifierEntries.size());
            for (ModifierLedger.Layer layer : ModifierLedger.Layer.values())
                assertTrue(data.modifierEntries.stream().anyMatch(e -> e.layer == layer && e.sourceKey == 42L));
            assertEquals(4, data.slotEntries.size());
            // Verify client-side translator formats all tabs cleanly without server-side hardcoded language
            ControllerDiagnosticModel.Translator echo = (k, a) -> a.length == 0 ? k : k + ":" + java.util.Arrays.toString(a);
            assertFalse(data.rows(0, echo).isEmpty());
            assertTrue(data.rows(1, echo).stream().anyMatch(s -> s.contains("gui.diagnostic.modifier.entry")));
            assertTrue(data.rows(2, echo).stream().anyMatch(s -> s.contains("gui.diagnostic.slot.idle")));
            // Verify active slot entry survives PanelSnapshot wire round-trip
            ControllerFixture.Driver autoDriver = new ControllerFixture.Driver();
            autoDriver.automatic = true;
            try (ControllerFixture activeFix = new ControllerFixture(1, 2, 6)) {
                TileController activeTile = activeFix.attach(0, autoDriver);
                activeFix.form();
                activeFix.scheduler.tick(1);
                activeFix.scheduler.awaitIdle();
                activeFix.scheduler.tick(2);
                PanelSnapshot activePkt = new PanelSnapshot(new PanelContainer(activeTile));
                ByteBuf activeBuf = Unpooled.buffer();
                PanelSnapshot activeDecoded = new PanelSnapshot();
                try {
                    activePkt.toBytes(activeBuf);
                    activeDecoded.fromBytes(activeBuf);
                    assertEquals(0, activeBuf.readableBytes());
                } finally { activeBuf.release(); }
                assertTrue(activeDecoded.diagnostic.slotEntries.stream().anyMatch(s -> s.active && s.durationTicks == 5 && s.recipeId != null));
                assertTrue(activeDecoded.diagnostic.rows(2, echo).stream().anyMatch(s -> s.contains("gui.diagnostic.slot.active")));
            } catch (Exception e) { throw new AssertionError(e); }
            assertTrue(data.highlight((pos, id, facing, report) -> {
                assertEquals(tile.getPos(), pos);
                assertEquals(tile.machineId(), id);
                assertEquals(tile.facing(), facing);
                assertEquals(faults.build(), report);
                clicks.incrementAndGet();
            }));
            assertEquals(2, clicks.get());
            tile.setDisabled(true);
            assertEquals(MachineState.REDSTONE_DISABLED, ControllerDiagnosticModel.capture(tile).state);
            assertEquals(MachineState.SLEEP, data.state);
        }
    }

    @Test public void compiledPreviewIncludesFixedAndMinimumDynamicCells() {
        try (ControllerFixture fixture = new ControllerFixture(1, 1, 6)) {
            com.shiver.mmceu.client.preview.data.PreviewPattern preview = new com.shiver.mmceu.client.preview.data.PreviewPattern(
                    fixture.definition.compiled.get(net.minecraft.util.EnumFacing.NORTH), 0);
            AtomicInteger cells = new AtomicInteger();
            assertTrue(preview.visit((x, y, z, palette) -> cells.incrementAndGet(), () -> false));
            assertEquals(4, cells.get());
            assertNotNull(preview.at(4, 0, 0));
            assertNull(preview.at(5, 0, 0));
        }
    }

    @Test public void allStatesAndExplicitBottlenecksHaveDistinctMessages() {
        try (ControllerFixture fixture = new ControllerFixture(1, 1, 6)) {
            TileController tile = fixture.attach(0, new ControllerFixture.Driver());
            for (MachineState state : MachineState.values()) {
                tile.metrics().update(state, BlockingReason.NONE);
                assertEquals(state, ControllerDiagnosticModel.capture(tile).state);
            }
            BlockingReason[] reasons = BlockingReason.values();
            java.util.Set<String> seenKeys = new java.util.HashSet<>();
            for (BlockingReason r : reasons) {
                tile.metrics().update(MachineState.ACTIVE_TICK, r);
                String key = ControllerDiagnosticModel.capture(tile).bottleneckKey();
                assertTrue("Expected gui.diagnostic.bottleneck.* key, got: " + key,
                        key.startsWith("gui.diagnostic.bottleneck."));
                assertTrue("Duplicate bottleneck key for " + r + ": " + key, seenKeys.add(key));
            }
            assertEquals(reasons.length, seenKeys.size());
        }
    }
}
