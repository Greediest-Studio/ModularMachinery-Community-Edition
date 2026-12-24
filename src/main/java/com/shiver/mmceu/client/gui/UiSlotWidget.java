package com.shiver.mmceu.client.gui;

public final class UiSlotWidget extends UiWidget {
    public interface Input {
        boolean adjust(int index, int direction, boolean shift);
        boolean click(int index, int button);
    }
    public final int index;
    private final Input input;
    public boolean highlighted;

    public UiSlotWidget(UiRect rect, int index, Input input) {
        super(rect);
        this.index = index;
        this.input = input;
    }
    @Override public void draw(PixelTheme.Canvas canvas, int x, int y) {
        canvas.bevel(bounds, true, highlighted ? 0xffb1db90 : bounds.contains(x, y) ? PixelTheme.ACCENT : PixelTheme.WELL);
    }
    @Override public boolean click(int x, int y, int button) {
        return bounds.contains(x, y) && input.click(index, button);
    }
    @Override public boolean wheel(int x, int y, int delta, boolean shift) {
        return bounds.contains(x, y) && delta != 0 && input.adjust(index, Integer.signum(delta), shift);
    }
}
