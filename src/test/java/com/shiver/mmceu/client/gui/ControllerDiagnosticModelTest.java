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
            PanelSnapshot packet = new PanelSnapshot(new PanelContainer(tile));
            ByteBuf buf = Unpooled.buffer();
            PanelSnapshot decoded = new PanelSnapshot();
            try {
                packet.toBytes(buf);
                decoded.fromBytes(buf);
                assertEquals(0, buf.readableBytes());
            } finally { buf.release(); }
            ControllerDiagnosticModel data = decoded.diagnostic;
            assertEquals(50.5, data.avgMicros, .001);
            assertEquals(95, data.p95Micros, .001);
            assertEquals(99, data.p99Micros, .001);
            assertEquals(3, data.modifiers.size());
            for (ModifierLedger.Layer layer : ModifierLedger.Layer.values())
                assertTrue(data.modifiers.stream().anyMatch(s -> s.contains(layer.name()) && s.contains("#42")));
            assertEquals(4, data.slots.size());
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
            BlockingReason[] reasons = { BlockingReason.MISSING_INPUT, BlockingReason.OUTPUT_FULL,
                    BlockingReason.ENERGY_INSUFFICIENT, BlockingReason.PARALLEL_CAPPED };
            String[] labels = { "输入", "输出", "能量", "并行上限" };
            for (int i = 0; i < reasons.length; i++) {
                tile.metrics().update(MachineState.ACTIVE_TICK, reasons[i]);
                assertTrue(ControllerDiagnosticModel.capture(tile).bottleneck().contains(labels[i]));
            }
        }
    }
}
