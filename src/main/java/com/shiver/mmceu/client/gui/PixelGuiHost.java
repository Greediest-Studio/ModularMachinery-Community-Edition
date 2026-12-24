package com.shiver.mmceu.client.gui;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Container;
import org.lwjgl.input.Mouse;

import java.io.IOException;

public abstract class PixelGuiHost extends GuiContainer {
    protected UiPanel panel;

    protected PixelGuiHost(Container container, UiRect bounds) {
        super(container);
        xSize = bounds.width;
        ySize = bounds.height;
        panel = new UiPanel(bounds);
    }

    @Override protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        panel.draw(new PixelCanvas(fontRenderer, guiLeft, guiTop), x - guiLeft, y - guiTop);
    }
    @Override public void drawScreen(int x, int y, float partialTicks) {
        drawDefaultBackground();
        super.drawScreen(x, y, partialTicks);
        renderHoveredToolTip(x, y);
    }
    @Override protected void mouseClicked(int x, int y, int button) throws IOException {
        if (!panel.click(x - guiLeft, y - guiTop, button)) super.mouseClicked(x, y, button);
    }
    @Override protected void keyTyped(char character, int code) throws IOException {
        if (!panel.key(character, code)) super.keyTyped(character, code);
    }
    @Override public void handleMouseInput() throws IOException {
        int delta = Mouse.getEventDWheel();
        int x = Mouse.getEventX() * width / mc.displayWidth;
        int y = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        if (!panel.wheel(x - guiLeft, y - guiTop, delta, isShiftKeyDown())) super.handleMouseInput();
    }
}
