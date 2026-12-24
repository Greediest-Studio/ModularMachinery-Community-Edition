package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.structure.MachineDefinition;

import com.shiver.mmceu.client.preview.world.WorldPreviewManager;

public final class ControllerDiagnosticGui extends PixelGuiHost {
    private final PanelContainer container;
    private final UiTabBar tabs;
    private final UiScrollList list;
    private final UiButton highlight;
    private ControllerDiagnosticModel shown;

    public ControllerDiagnosticGui(PanelContainer container) {
        super(container, new UiRect(0, 0, 254, 175));
        this.container = container;
        list = panel.add(new UiScrollList(new UiRect(6, 28, 242, 112)));
        tabs = panel.add(new UiTabBar(new UiRect(6, 6, 242, 19), this::select, "概览", "诊断与修饰器", "槽位与并行"));
        highlight = panel.add(new UiButton(new UiRect(6, 145, 112, 22), () -> "在世界高亮故障格", this::project));
        highlight.enabled = false;
        panel.add(new UiButton(new UiRect(120, 145, 40, 22), () -> "刷新", () -> action(-1)));
        panel.add(new UiButton(new UiRect(162, 145, 40, 22), () -> "模型", () -> action(-2)));
        panel.add(new UiButton(new UiRect(204, 145, 44, 22), () -> "模式", () -> {
            com.shiver.mmceu.machine.TileController tile = (com.shiver.mmceu.machine.TileController) container.tile;
            if (tile.structure().definition == null) return;
            int count = tile.structure().definition.meta.modes.size();
            if (count > 1) action((tile.mode() + 1) % count);
        }));
    }

    private void action(int value) {
        com.shiver.mmceu.core.network.MMCEUNetwork.CHANNEL.sendToServer(
                new com.shiver.mmceu.core.network.PktControllerAction(container.tile.getPos(), value));
    }

    private void select(int tab) {
        list.scrollTo(0);
        if (shown != null) list.rows(shown.rows(tab));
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
            list.rows(shown.rows(tabs.selected()));
            highlight.enabled = shown.canHighlight();
        }
        super.drawScreen(x, y, ticks);
        String row = list.rowAt(x - guiLeft, y - guiTop);
        if (fontRenderer.getStringWidth(row) > list.bounds.width - 10) drawHoveringText(row, x, y);
    }
}
