package com.shiver.mmceu.client.gui;

import java.util.function.Supplier;

public final class UiButton extends UiWidget {
    private final Supplier<String> label;
    private final Runnable action;
    public boolean enabled = true;

    public UiButton(UiRect rect, Supplier<String> label, Runnable action) {
        super(rect);
        this.label = label;
        this.action = action;
    }
    @Override public boolean click(int x, int y, int button) {
        if (!enabled || button != 0 || !bounds.contains(x, y)) return false;
        action.run();
        return true;
    }
    @Override public void draw(PixelTheme.Canvas canvas, int x, int y) {
        canvas.bevel(bounds, false, enabled && bounds.contains(x, y) ? PixelTheme.ACCENT : PixelTheme.PANEL);
        canvas.text(bounds, label.get(), enabled ? PixelTheme.INK : PixelTheme.WELL);
    }
}
