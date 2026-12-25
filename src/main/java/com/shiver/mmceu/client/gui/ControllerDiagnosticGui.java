package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.structure.MachineDefinition;

import com.shiver.mmceu.client.preview.world.WorldPreviewManager;
import net.minecraft.client.resources.I18n;

public final class ControllerDiagnosticGui extends PixelGuiHost {
    private final PanelContainer container;
    private final UiTabBar tabs;
    private final UiScrollList list;
    private final UiButton highlight;
    private int modeGroup;
    private ControllerDiagnosticModel shown;

    public ControllerDiagnosticGui(PanelContainer container) {
        super(container, new UiRect(0, 0, 254, 175));
        this.container = container;
        list = panel.add(new UiScrollList(new UiRect(6, 28, 242, 112)));
        tabs = panel.add(new UiTabBar(new UiRect(6, 6, 242, 19), this::select,
                I18n.format("gui.diagnostic.tab.overview"),
                I18n.format("gui.diagnostic.tab.faults"),
                I18n.format("gui.diagnostic.tab.slots")));
        highlight = panel.add(new UiButton(new UiRect(6, 145, 112, 22), () -> I18n.format("gui.diagnostic.button.highlight"), this::project));
        highlight.enabled = false;
        panel.add(new UiButton(new UiRect(120, 145, 40, 22), () -> I18n.format("gui.diagnostic.button.refresh"), () -> action(-1)));
        panel.add(new UiButton(new UiRect(162, 145, 40, 22), () -> I18n.format("gui.diagnostic.button.model"), () -> action(-2)));
        panel.add(new UiButton(new UiRect(204, 145, 44, 22), () -> I18n.format("gui.diagnostic.button.mode"), () -> {
            com.shiver.mmceu.machine.TileController tile = (com.shiver.mmceu.machine.TileController) container.tile;
            if (tile.structure().definition == null) return;
            if (isShiftKeyDown()) modeGroup = (modeGroup + 1) % tile.modes().groupCount();
            else if (tile.modes().size() > 1) action(tile.modes().next(modeGroup));
        }));
    }

    private void action(int value) {
        com.shiver.mmceu.core.network.MMCEUNetwork.CHANNEL.sendToServer(
                new com.shiver.mmceu.core.network.PktControllerAction(container.tile.getPos(), value));
    }

    private void select(int tab) {
        list.scrollTo(0);
        if (shown != null) list.rows(shown.rows(tab, I18n::format));
    }
    private void project() {
        if (shown == null) return;
        shown.highlight((pos, machine, facing, faults) -> {
            if (faults.totalFaults > 0) {
                WorldPreviewManager.INSTANCE.applyServerDiagnostic(pos, machine, facing, faults);
            } else {
                MachineDefinition definition = PreviewMachineBridge.resolve(machine);
                if (definition == null) return;
                WorldPreviewManager.INSTANCE.projectOrSnapToController(definition, pos, facing);
            }
            mc.player.closeScreen();
        });
    }
    @Override public void drawScreen(int x, int y, float ticks) {
        if (shown != container.diagnostic && container.diagnostic != null) {
            shown = container.diagnostic;
            list.rows(shown.rows(tabs.selected(), I18n::format));
            highlight.enabled = shown.canHighlight();
        }
        super.drawScreen(x, y, ticks);
        if (x - guiLeft >= 204 && x - guiLeft < 248 && y - guiTop >= 145 && y - guiTop < 167) {
            com.shiver.mmceu.machine.TileController tile = (com.shiver.mmceu.machine.TileController) container.tile;
            if (tile.structure() != null && tile.modes().groupCount() > 1)
                drawHoveringText(java.util.Arrays.asList(tile.modes().current(modeGroup).id,
                        I18n.format("gui.controller.mode.group")), x, y);
        }
        String row = list.rowAt(x - guiLeft, y - guiTop);
        if (fontRenderer.getStringWidth(row) > list.bounds.width - 10) drawHoveringText(row, x, y);
    }
}
