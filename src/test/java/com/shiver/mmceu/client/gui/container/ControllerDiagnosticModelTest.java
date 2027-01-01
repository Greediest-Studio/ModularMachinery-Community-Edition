package com.shiver.mmceu.client.gui.container;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.machine.mode.ModeState;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.EnumFacing;
import org.junit.BeforeClass;
import org.junit.Test;

public class ControllerDiagnosticModelTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void sharedPanelClassesRemainFreeOfClientAndJeiLinkage() throws Exception {
        for (Class<?> type : new Class<?>[] {
            ControllerDiagnosticModel.class,
            ControllerDiagnosticModel.SlotEntry.class,
            MachineBehaviorSpec.SmartInfo.class,
            MachineMeta.ModeButton.class,
            PanelSnapshot.class,
            ControllerContainer.class,
            HatchContainer.class,
            PanelContainer.class,
            ModeState.class
        }) {
            String path = type.getName().replace('.', '/') + ".class";
            String bytes = new String(
                    java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("build/classes/java/main", path)),
                    java.nio.charset.StandardCharsets.ISO_8859_1);
            for (String forbidden : Arrays.asList(
                    "net/minecraft/client/",
                    "mezz/jei/",
                    "com/shiver/mmceu/client/jei/",
                    "com/shiver/mmceu/client/gui/controller/",
                    "com/shiver/mmceu/client/gui/hatch/",
                    "com/shiver/mmceu/client/gui/me/",
                    "appeng/",
                    "mekanism/api/",
                    "software/bernie/",
                    "crafttweaker/api/")) {
                assertFalse(path + " references " + forbidden, bytes.contains(forbidden));
            }
        }
    }

    @Test
    public void interleavedGroupsRetainGlobalOptionIndicesAndDoNotExposeMutableLists() {
        ModeState modes = new ModeState(Arrays.asList("heat=2", "slow", "power=8", "heat=7", "fast"), () -> {});
        assertEquals("heat", modes.groupName(0));
        assertEquals("", modes.groupName(1));
        assertEquals("power", modes.groupName(2));
        assertEquals(Arrays.asList(0, 3), modes.groupOptions(0));
        assertEquals(Arrays.asList(1, 4), modes.groupOptions(1));
        assertThrows(
                UnsupportedOperationException.class, () -> modes.groupOptions(0).clear());
        assertTrue(modes.select(modes.groupOptions(0).get(1)));
        assertArrayEquals(new int[] {3, 1, 2}, modes.indices());
    }

    @Test
    public void idleCoreAndAllSelectionsSurvivePanelSnapshot() {
        try (ControllerFixture f = new ControllerFixture(1, 2, 6)) {
            MachineMeta meta = new MachineMeta(
                    f.definition.meta.id,
                    "",
                    "Test",
                    0,
                    Arrays.asList("heat=1", "power=2", "heat=3"),
                    2,
                    Collections.emptyList(),
                    Collections.singletonList("core.smelter"));
            assertTrue(meta.modeButton("heat").visible);
            assertEquals("gui.controller.mode.switch", meta.modeButton("heat").tooltip);
            assertEquals("gui.controller.mode.current", meta.modeButton("heat").currentModeTooltip);
            MachineBehaviorSpec spec = new MachineBehaviorSpec(
                    true, 7, 16, MachineBehaviorSpec.FailurePolicy.STILL, Collections.emptyList(), false, false);
            TileController tile = new TileController(
                    new MachineDefinition(meta, f.definition.blueprint, spec, f.definition.visual),
                    EnumFacing.NORTH,
                    f.types,
                    new ControllerFixture.Driver());
            tile.attach(f.scheduler, f.index, f);
            f.form();
            assertTrue(tile.selectMode(2));
            PanelSnapshot decoded = new PanelSnapshot();
            ByteBuf buf = Unpooled.buffer();
            try {
                new PanelSnapshot(new PanelContainer(tile)).toBytes(buf);
                decoded.fromBytes(buf);
                assertEquals(0, buf.readableBytes());
            } finally {
                buf.release();
            }
            assertEquals(Arrays.asList("heat=3", "power=2"), decoded.diagnostic.selectedModes);
            assertEquals(7, decoded.diagnostic.maxParallelism);
            assertEquals("core.smelter", decoded.diagnostic.slotEntries.get(0).threadName);
            assertEquals(2, decoded.diagnostic.ordinarySlots);
            assertEquals(1, decoded.diagnostic.slotEntries.size());
            assertFalse(decoded.diagnostic.slotEntries.get(0).active);
            assertEquals(ControllerDiagnosticModel.capture(tile).slotEntries, decoded.diagnostic.slotEntries);
        }
    }

    @Test
    public void realControllerTimingSourcesAndProjectionSurviveWireRoundTrip() {
        try (ControllerFixture fixture = new ControllerFixture(1, 4, 6)) {
            TileController tile = fixture.attach(0, new ControllerFixture.Driver());
            AtomicInteger clicks = new AtomicInteger();
            ControllerDiagnosticModel initial = ControllerDiagnosticModel.capture(tile);
            assertEquals(MachineState.UNFORMED, initial.state);
            assertTrue(initial.highlight((p, id, facing, faults) -> clicks.incrementAndGet()));
            fixture.form();
            assertEquals(MachineState.SLEEP, tile.state());
            assertFalse(ControllerDiagnosticModel.capture(tile).highlight((p, id, facing, faults) -> fail()));
            for (int i = 1; i <= 100; i++) {
                tile.metrics().recordActive(i * 1000L);
            }
            for (ModifierLedger.Layer layer : ModifierLedger.Layer.values()) {
                tile.modifiers()
                        .set(
                                layer,
                                42,
                                layer == ModifierLedger.Layer.OVERCLOCK
                                        ? ModifierLedger.Factor.overclock(.5, 4)
                                        : new ModifierLedger.Factor(0, .5, 2, 1));
            }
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
            } finally {
                buf.release();
            }
            ControllerDiagnosticModel data = decoded.diagnostic;
            assertEquals("wrong heat", data.bottleneckKey());
            assertEquals("wrong heat", data.bottleneck((key, args) -> {
                throw new AssertionError(key);
            }));
            assertEquals(
                    "能量不足 50%",
                    com.shiver.mmceu.recipe.DiagnosticText.resolve(
                            "能量不足 50%",
                            key -> {
                                throw new AssertionError(key);
                            }));
            assertEquals(50.5, data.avgMicros, .001);
            assertEquals(95, data.p95Micros, .001);
            assertEquals(99, data.p99Micros, .001);
            assertEquals(4, data.modifierEntries.size());
            assertEquals(4, data.modifierEntries.get(3).tickEnergy, 0);
            for (ModifierLedger.Layer layer : ModifierLedger.Layer.values()) {
                assertTrue(data.modifierEntries.stream().anyMatch(e -> e.layer == layer && e.sourceKey == 42L));
            }
            assertEquals(4, data.ordinarySlots);
            assertTrue(data.slotEntries.isEmpty());
            assertEquals(Collections.singletonList("first"), data.selectedModes);
            ControllerDiagnosticModel.Translator echo =
                    (k, a) -> a.length == 0 ? k : k + ":" + java.util.Arrays.toString(a);
            assertFalse(data.rows(0, echo).isEmpty());
            assertTrue(data.rows(1, echo).stream()
                    .anyMatch(s -> s.contains("gui.diagnostic.modifier.overclock") && s.contains("4.0")));
            assertTrue(data.rows(1, echo).stream().anyMatch(s -> s.contains("gui.diagnostic.modifier.entry")));
            assertFalse(data.rows(2, echo).stream().anyMatch(s -> s.contains("gui.diagnostic.slot.idle")));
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
                } finally {
                    activeBuf.release();
                }
                assertTrue(activeDecoded.diagnostic.slotEntries.stream()
                        .anyMatch(s -> s.active && s.durationTicks == 5 && s.recipeId != null));
                assertTrue(activeDecoded.diagnostic.rows(2, echo).stream()
                        .anyMatch(s -> s.contains("gui.diagnostic.slot.active")));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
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

    @Test
    public void compiledPreviewIncludesFixedAndMinimumDynamicCells() {
        try (ControllerFixture fixture = new ControllerFixture(1, 1, 6)) {
            com.shiver.mmceu.client.preview.data.PreviewPattern preview =
                    new com.shiver.mmceu.client.preview.data.PreviewPattern(
                            fixture.definition.compiled.get(net.minecraft.util.EnumFacing.NORTH), 0);
            AtomicInteger cells = new AtomicInteger();
            assertTrue(preview.visit((x, y, z, palette) -> cells.incrementAndGet(), () -> false));
            assertEquals(4, cells.get());
            assertNotNull(preview.at(4, 0, 0));
            assertNull(preview.at(5, 0, 0));
        }
    }

    @Test
    public void allStatesAndExplicitBottlenecksHaveDistinctMessages() {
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
                assertTrue(
                        "Expected gui.diagnostic.bottleneck.* key, got: " + key,
                        key.startsWith("gui.diagnostic.bottleneck."));
                assertTrue("Duplicate bottleneck key for " + r + ": " + key, seenKeys.add(key));
            }
            assertEquals(reasons.length, seenKeys.size());
        }
    }

    @Test
    public void sparseHighSlotAndLargeActiveListRoundTripWithoutTruncation() {
        try (var f = new ControllerFixture(1, 1, 6)) {
            var tile = new TileController(f.definition, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            var saved = tile.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            saved.setInteger("BaseSlots", 10000);
            var entries = new net.minecraft.nbt.NBTTagList();
            saved.setTag("Slots", entries);
            var job = new net.minecraft.nbt.NBTTagCompound();
            job.setString("Recipe", ControllerFixture.RECIPE.toString());
            job.setString("State", "ACTIVE_TICK");
            job.setInteger("Parallel", 2);
            job.setLong("Duration", 200);
            job.setLong("Elapsed", 3);
            job.setInteger("Index", 8191);
            entries.appendTag(job);
            tile.readFromNBT(saved);
            assertEquals(8191, tile.nextActiveSlot(0));
            assertEquals(8192, tile.slots().size());
            var sparse = tile.writeToNBT(new net.minecraft.nbt.NBTTagCompound()).getTagList("Slots", 10);
            assertEquals(1, sparse.tagCount());
            assertEquals(8191, sparse.getCompoundTagAt(0).getInteger("Index"));
            var decoded = roundTrip(tile);
            assertEquals(10000, decoded.ordinarySlots);
            assertEquals(1, decoded.slotEntries.size());
            assertEquals(8191, decoded.slotEntries.get(0).slotIndex);
            for (int i = 0; i < 4096; i++) {
                var extra = job.copy();
                extra.setInteger("Index", i);
                entries.appendTag(extra);
            }
            tile.readFromNBT(saved);
            decoded = roundTrip(tile);
            assertEquals(4097, decoded.slotEntries.size());
            assertEquals(8191, decoded.slotEntries.get(4096).slotIndex);
            assertEquals(ControllerFixture.RECIPE, decoded.slotEntries.get(4096).recipeId);
            assertEquals(4097, tile.activeSlotCount());
            tile.slots().get(8191).abort();
            assertEquals(4096, tile.activeSlotCount());
            assertEquals(-1, tile.nextActiveSlot(4096));
        }
    }

    private ControllerDiagnosticModel roundTrip(TileController tile) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            new PanelSnapshot(new PanelContainer(tile)).toBytes(buffer);
            var packet = new PanelSnapshot();
            packet.fromBytes(buffer);
            assertEquals(0, buffer.readableBytes());
            return packet.diagnostic;
        } finally {
            buffer.release();
        }
    }
}
