package com.shiver.mmceu.client.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class UiPanel extends UiWidget {
    private final List<UiWidget> children = new ArrayList<>();
    public UiPanel(UiRect bounds) { super(bounds); }

    public <W extends UiWidget> W add(W child) {
        if (!bounds.contains(child.bounds)) throw new IllegalArgumentException("Outside panel");
        for (UiWidget other : children) {
            if (other.bounds.overlaps(child.bounds)) throw new IllegalArgumentException("Overlapping controls");
        }
        children.add(child);
        return child;
    }

    public List<UiWidget> children() { return Collections.unmodifiableList(children); }
    @Override public void draw(PixelTheme.Canvas canvas, int x, int y) {
        canvas.bevel(bounds, false, PixelTheme.PANEL);
        for (UiWidget widget : children) widget.draw(canvas, x, y);
    }
    @Override public void blur() { for (UiWidget widget : children) widget.blur(); }
    @Override public boolean click(int x, int y, int button) {
        blur();
        for (UiWidget widget : children) if (widget.bounds.contains(x, y)) return widget.click(x, y, button);
        return false;
    }
    @Override public boolean wheel(int x, int y, int delta, boolean shift) {
        if (delta == 0) return false;
        for (UiWidget widget : children) if (widget.bounds.contains(x, y)) return widget.wheel(x, y, delta, shift);
        return false;
    }
    @Override public boolean key(char ch, int code) {
        for (UiWidget widget : children) if (widget.key(ch, code)) return true;
        return false;
    }
}
