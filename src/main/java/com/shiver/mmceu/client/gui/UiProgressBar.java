package com.shiver.mmceu.client.gui;

public final class UiProgressBar extends UiWidget {
    private final int index;
    private final UiSlotWidget.Input input;
    private double fraction;
    private String label = "";
    public UiProgressBar(UiRect rect) { this(rect, 0, null); }
    public UiProgressBar(UiRect rect, int index, UiSlotWidget.Input input) {
        super(rect);
        this.index = index;
        this.input = input;
    }
    @Override public boolean wheel(int x, int y, int delta, boolean shift) {
        return input != null && bounds.contains(x, y) && input.adjust(index, delta, shift);
    }
    public String label() { return label; }
    public void update(long amount, long capacity, String label) {
        fraction = capacity <= 0 ? 0 : Math.max(0, Math.min(1, amount / (double) capacity));
        this.label = label;
    }
    @Override public void draw(PixelTheme.Canvas canvas, int x, int y) {
        canvas.bevel(bounds, true, PixelTheme.WELL);
        canvas.fill(new UiRect(bounds.x + 1, bounds.y + 1, (int) ((bounds.width - 2) * fraction),
                bounds.height - 2), PixelTheme.ACCENT);
        canvas.text(bounds, label, PixelTheme.INK);
    }
}
