package com.shiver.mmceu.client.gui;

public abstract class UiWidget {
    public final UiRect bounds;
    protected UiWidget(UiRect bounds) { this.bounds = bounds; }
    public abstract void draw(PixelTheme.Canvas canvas, int x, int y);
    public boolean click(int x, int y, int button) { return false; }
    public boolean wheel(int x, int y, int delta, boolean shift) { return false; }
    public boolean key(char character, int code) { return false; }
    public void blur() {}
}
