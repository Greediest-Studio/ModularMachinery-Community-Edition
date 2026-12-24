package com.shiver.mmceu.client.gui;

public final class PixelTheme {
    public static final int PANEL = 0xffc6c6c6, LIGHT = 0xffffffff, SHADOW = 0xff555555;
    public static final int WELL = 0xff8b8b8b, INK = 0xff303030, ACCENT = 0xff80b6c6;
    private PixelTheme() {}

    public interface Canvas {
        void fill(UiRect rect, int color);
        void text(UiRect rect, String label, int color);
        default void bevel(UiRect rect, boolean inset, int color) {
            fill(rect, inset ? LIGHT : SHADOW);
            fill(new UiRect(rect.x, rect.y, rect.width - 1, rect.height - 1), inset ? SHADOW : LIGHT);
            fill(new UiRect(rect.x + 1, rect.y + 1, rect.width - 2, rect.height - 2), color);
        }
    }
}
