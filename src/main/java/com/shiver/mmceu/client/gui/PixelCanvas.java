package com.shiver.mmceu.client.gui;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;

/** Screen-space adapter. Text is fitted to the same logical box used for interaction. */
public final class PixelCanvas implements PixelTheme.Canvas {
    private final FontRenderer font;
    private final int left, top;

    public PixelCanvas(FontRenderer font, int left, int top) {
        this.font = font;
        this.left = left;
        this.top = top;
    }
    @Override public void fill(UiRect r, int color) {
        if (r.width != 0 && r.height != 0) Gui.drawRect(left + r.x, top + r.y, left + r.right(), top + r.bottom(), color);
    }
    @Override public void text(UiRect r, String label, int color) {
        if (r.height < font.FONT_HEIGHT || r.width < 5) return;
        String shown = font.trimStringToWidth(label, r.width - 4);
        font.drawString(shown, left + r.x + 2, top + r.y + (r.height - font.FONT_HEIGHT) / 2, color);
    }
}
