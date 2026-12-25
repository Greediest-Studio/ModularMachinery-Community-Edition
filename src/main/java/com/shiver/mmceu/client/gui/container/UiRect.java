package com.shiver.mmceu.client.gui.container;

public final class UiRect {
    public final int x, y, width, height;

    public UiRect(int x, int y, int width, int height) {
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("Negative extent");
        }
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    public int right() {
        return x + width;
    }

    public int bottom() {
        return y + height;
    }

    public boolean contains(int px, int py) {
        return px >= x && px < right() && py >= y && py < bottom();
    }

    public boolean contains(UiRect r) {
        return x <= r.x && y <= r.y && r.right() <= right() && r.bottom() <= bottom();
    }

    public boolean overlaps(UiRect r) {
        return Math.max(x, r.x) < Math.min(right(), r.right()) && Math.max(y, r.y) < Math.min(bottom(), r.bottom());
    }

    public UiRect clip(UiRect r) {
        int left = Math.max(x, r.x), top = Math.max(y, r.y);
        return new UiRect(
                left,
                top,
                Math.max(0, Math.min(right(), r.right()) - left),
                Math.max(0, Math.min(bottom(), r.bottom()) - top));
    }

    public UiRect offset(int dx, int dy) {
        return new UiRect(x + dx, y + dy, width, height);
    }
}
