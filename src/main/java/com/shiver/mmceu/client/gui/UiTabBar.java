package com.shiver.mmceu.client.gui;

import java.util.function.IntConsumer;

public final class UiTabBar extends UiWidget {
    private final String[] tabs;
    private final IntConsumer select;
    private int selected;

    public UiTabBar(UiRect rect, IntConsumer select, String... tabs) {
        super(rect);
        if (tabs.length == 0 || rect.width < 2 * tabs.length) throw new IllegalArgumentException("Invalid tabs");
        this.tabs = tabs.clone();
        this.select = select;
    }
    public UiRect tab(int index) {
        int left = index * bounds.width / tabs.length;
        int right = (index + 1) * bounds.width / tabs.length;
        return new UiRect(bounds.x + left, bounds.y, right - left, bounds.height);
    }
    public int selected() { return selected; }
    @Override public boolean click(int x, int y, int button) {
        if (button != 0 || !bounds.contains(x, y)) return false;
        for (int i = 0; i < tabs.length; i++) if (tab(i).contains(x, y)) {
            selected = i;
            select.accept(i);
            return true;
        }
        return false;
    }
    @Override public void draw(PixelTheme.Canvas canvas, int x, int y) {
        for (int i = 0; i < tabs.length; i++) {
            UiRect tab = tab(i);
            canvas.bevel(tab, selected == i, selected == i ? PixelTheme.ACCENT : PixelTheme.PANEL);
            canvas.text(tab, tabs[i], PixelTheme.INK);
        }
    }
}
