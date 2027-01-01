package com.shiver.mmceu.client.gui.controller;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.client.gui.container.ControllerDiagnosticModel;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;

public class GuiFactoryControllerTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void redstoneGridSelectsOffThroughFifteenAndIgnoresGaps() {
        for (int level = 0; level < 16; level++) {
            int x = (level % 4) * 32;
            int y = (level / 4) * 18;
            assertEquals(level, GuiControllerModeSelector.redstoneLevelAt(x + 16, y + 9));
            assertEquals(-1, GuiControllerModeSelector.redstoneLevelAt(x + 31, y + 9));
            assertEquals(-1, GuiControllerModeSelector.redstoneLevelAt(x + 16, y + 17));
        }
        assertEquals(-1, GuiControllerModeSelector.redstoneLevelAt(-1, 0));
        assertEquals(-1, GuiControllerModeSelector.redstoneLevelAt(0, -1));
        assertEquals(-1, GuiControllerModeSelector.redstoneLevelAt(128, 0));
        assertEquals(-1, GuiControllerModeSelector.redstoneLevelAt(0, 72));
    }

    @Test
    public void hidesIdleOrdinarySlotsAndKeepsCoreAndActiveSlotsOrdered() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 8, 6)) {
            TileController idleOnly = f.attach(0, new ControllerFixture.Driver());
            f.form();
            ControllerDiagnosticModel idleDiag = ControllerDiagnosticModel.capture(idleOnly);
            assertEquals(8, idleDiag.ordinarySlots);
            assertTrue(idleDiag.slotEntries.isEmpty());
            List<ControllerDiagnosticModel.SlotEntry> idleCards = GuiFactoryController.visibleCards(idleDiag);
            assertTrue(idleCards.isEmpty());
            assertEquals(0, GuiFactoryController.maxScrollFor(idleCards));
        }

        try (ControllerFixture f = new ControllerFixture(1, 8, 6)) {
            MachineMeta meta = new MachineMeta(
                    f.definition.meta.id,
                    "",
                    "Factory",
                    0,
                    Collections.singletonList("first"),
                    8,
                    Collections.emptyList(),
                    Arrays.asList("core.a", "core.b"));
            MachineBehaviorSpec spec = new MachineBehaviorSpec(
                    true, 4, 16, MachineBehaviorSpec.FailurePolicy.STILL, Collections.emptyList(), false, false);
            ControllerFixture.Driver driver = new ControllerFixture.Driver();
            driver.automatic = true;
            TileController tile = new TileController(
                    new MachineDefinition(meta, f.definition.blueprint, spec, f.definition.visual),
                    EnumFacing.NORTH,
                    f.types,
                    driver);
            tile.attach(f.scheduler, f.index, f);
            f.form();

            ControllerDiagnosticModel beforeStart = ControllerDiagnosticModel.capture(tile);
            assertEquals(8, beforeStart.ordinarySlots);
            assertEquals(2, beforeStart.slotEntries.size());
            List<ControllerDiagnosticModel.SlotEntry> coreOnly = GuiFactoryController.visibleCards(beforeStart);
            assertEquals(2, coreOnly.size());
            assertEquals("core.a", coreOnly.get(0).threadName);
            assertEquals("core.b", coreOnly.get(1).threadName);
            assertFalse(GuiFactoryController.showsProgress(coreOnly.get(0)));
            assertEquals(0, GuiFactoryController.maxScrollFor(coreOnly));

            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            ControllerDiagnosticModel running = ControllerDiagnosticModel.capture(tile);
            List<ControllerDiagnosticModel.SlotEntry> cards = GuiFactoryController.visibleCards(running);
            long expectedVisible = running.slotEntries.stream()
                    .filter(s -> !s.threadName.isEmpty() || s.active)
                    .count();
            assertEquals(expectedVisible, cards.size());
            assertTrue(cards.size() >= 2);
            assertEquals("core.a", cards.get(0).threadName);
            assertEquals("core.b", cards.get(1).threadName);
            for (int i = 2; i < cards.size(); i++) {
                assertTrue(cards.get(i).threadName.isEmpty());
                assertTrue(cards.get(i).active);
                assertTrue(GuiFactoryController.showsProgress(cards.get(i)));
            }
            assertEquals(Math.max(0, cards.size() - 6), GuiFactoryController.maxScrollFor(cards));
        }
    }

    @Test
    public void progressShownOnlyForActiveSlotsWithPositiveDuration() {
        ControllerDiagnosticModel.SlotEntry idle = new ControllerDiagnosticModel.SlotEntry(
                0, ExecutionSlotPool.SlotState.IDLE, false, 0, 0, 0, null, "core.a");
        ControllerDiagnosticModel.SlotEntry activeZeroDuration = new ControllerDiagnosticModel.SlotEntry(
                1, ExecutionSlotPool.SlotState.ACTIVE_TICK, true, 1, 0, 0, new ResourceLocation("test:r"), "");
        ControllerDiagnosticModel.SlotEntry active = new ControllerDiagnosticModel.SlotEntry(
                2, ExecutionSlotPool.SlotState.ACTIVE_TICK, true, 1, 3, 10, new ResourceLocation("test:r"), "");
        ControllerDiagnosticModel.SlotEntry blocked = new ControllerDiagnosticModel.SlotEntry(
                3, ExecutionSlotPool.SlotState.OUTPUT_BLOCKED, true, 1, 10, 10, new ResourceLocation("test:r"), "");

        assertFalse(GuiFactoryController.showsProgress(idle));
        assertFalse(GuiFactoryController.showsProgress(activeZeroDuration));
        assertTrue(GuiFactoryController.showsProgress(active));
        assertTrue(GuiFactoryController.showsProgress(blocked));
    }

    @Test
    public void nullDiagnosticProducesEmptyCardsAndZeroScroll() {
        assertTrue(GuiFactoryController.visibleCards(null).isEmpty());
        assertEquals(0, GuiFactoryController.maxScrollFor(Collections.emptyList()));
    }

    @Test
    public void statusPanelMatchesBaselineStructureAndDoesNotReportCraftingWhenAllSlotsIdle() throws Exception {
        ControllerDiagnosticModel.Translator tr =
                (key, args) -> args.length == 0 ? key : key + ":" + Arrays.toString(args);

        // Machine with MachineTickEvent (ACTIVE_TICK) but 0 active slots must NOT display crafting.
        try (ControllerFixture f = new ControllerFixture(1, 8, 6)) {
            ControllerFixture.Driver driver = new ControllerFixture.Driver();
            driver.machineEvent = true;
            TileController tile = f.attach(0, driver);
            f.form();
            assertEquals(MachineState.ACTIVE_TICK, tile.state());

            ControllerDiagnosticModel diag = ControllerDiagnosticModel.capture(tile);
            List<String> items =
                    recordPanel(true, "ELYSIA", Arrays.asList("extra-1", "extra-2"), tile.state(), diag, tr);
            assertEquals(
                    Arrays.asList(
                            "gui.controller.structure:[]",
                            "ELYSIA",
                            "<PARA>",
                            "extra-1",
                            "extra-2",
                            "<PARA>",
                            "gui.controller.status",
                            "gui.controller.status.no_recipe",
                            "<PARA>",
                            "gui.factory.threads:[0, 8]",
                            "<PARA>",
                            "gui.diagnostic.timing_short:[0.0, 0.0]"),
                    items);

            // When probe/metrics reports a recipe failure while idle, keep the red diagnostic message.
            tile.metrics().recipeFailure("mmceu.probe.item");
            ControllerDiagnosticModel probeDiag = ControllerDiagnosticModel.capture(tile);
            List<String> probeItems = recordPanel(true, "ELYSIA", Collections.emptyList(), tile.state(), probeDiag, tr);
            assertEquals("§cmmceu.probe.item", probeItems.get(4));
        }

        // Factory with all ordinary slots busy hides the status section like baseline.
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            ControllerFixture.Driver driver = new ControllerFixture.Driver();
            driver.automatic = true;
            TileController tile = f.attach(0, driver);
            f.form();
            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);

            ControllerDiagnosticModel busy = ControllerDiagnosticModel.capture(tile);
            List<String> factoryItems =
                    recordPanel(true, "BusyFactory", Collections.emptyList(), tile.state(), busy, tr);
            assertFalse(factoryItems.contains("gui.controller.status"));
            assertTrue(factoryItems.contains("gui.factory.threads:[1, 1]"));

            // Stalled active recipe forces the status section to show the red bottleneck even with no idle threads.
            tile.metrics().update(MachineState.ACTIVE_TICK, BlockingReason.ENERGY_INSUFFICIENT);
            ControllerDiagnosticModel stalled = ControllerDiagnosticModel.capture(tile);
            assertEquals(
                    "§cgui.diagnostic.bottleneck.energy_insufficient",
                    GuiFactoryController.resolveStatusText(true, stalled.state, stalled, tr));
            List<String> stalledItems =
                    recordPanel(true, "BusyFactory", Collections.emptyList(), tile.state(), stalled, tr);
            assertTrue(stalledItems.contains("gui.controller.status"));
            assertTrue(stalledItems.contains("§cgui.diagnostic.bottleneck.energy_insufficient"));
            assertTrue(stalledItems.contains("gui.factory.threads:[1, 1]"));
        }
    }

    private static List<String> recordPanel(
            boolean formed,
            String name,
            List<String> extra,
            MachineState fallback,
            ControllerDiagnosticModel diag,
            ControllerDiagnosticModel.Translator tr) {
        List<String> recorded = new ArrayList<>();
        GuiFactoryController.StatusSink sink = new GuiFactoryController.StatusSink() {
            @Override
            public void addLine(String text) {
                recorded.add(text);
            }

            @Override
            public void addParagraphSpacing() {
                recorded.add("<PARA>");
            }
        };
        GuiFactoryController.populatePanel(sink, formed, name, extra, fallback, diag, tr);
        return recorded;
    }
}
