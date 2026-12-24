package com.shiver.mmceu.client.gui;

import java.util.Collections;
import java.util.List;

public final class UiScrollList extends UiWidget {
    private static final int ROW = 12;
    private List<String> rows = Collections.emptyList();
    private int first;

    public UiScrollList(UiRect rect) { super(rect); }
    private int capacity() { return (bounds.height - 4) / ROW; }
    public void rows(List<String> rows) { this.rows = rows; scrollTo(first); }
    public void scrollTo(int row) { first = Math.max(0, Math.min(row, rows.size() - capacity())); }
    public String rowAt(int x, int y) {
        if (!bounds.contains(x, y) || y < bounds.y + 2) return "";
        int i = (y - bounds.y - 2) / ROW;
        return i < capacity() && first + i < rows.size() ? rows.get(first + i) : "";
    }
    @Override public boolean wheel(int x, int y, int delta, boolean shift) {
        if (!bounds.contains(x, y) || delta == 0) return false;
        scrollTo(first - Integer.signum(delta) * (shift ? capacity() : 1));
        return true;
    }
    @Override public void draw(PixelTheme.Canvas canvas, int x, int y) {
        canvas.bevel(bounds, true, 0xffe0e0e0);
        for (int i = 0; i < capacity() && first + i < rows.size(); i++) {
            UiRect line = new UiRect(bounds.x + 2, bounds.y + 2 + i * ROW, bounds.width - 7, ROW);
            if (line.contains(x, y)) canvas.fill(line, 0xffcae0e6);
            canvas.text(line, rows.get(first + i), PixelTheme.INK);
        }
        if (rows.size() > capacity()) {
            int h = Math.max(3, (bounds.height - 4) * capacity() / rows.size());
            int offset = (bounds.height - 4 - h) * first / (rows.size() - capacity());
            canvas.fill(new UiRect(bounds.right() - 4, bounds.y + 2 + offset, 2, h), PixelTheme.SHADOW);
        }
    }
}
