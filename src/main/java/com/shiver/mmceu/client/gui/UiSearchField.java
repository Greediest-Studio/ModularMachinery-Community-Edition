package com.shiver.mmceu.client.gui;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class UiSearchField extends UiWidget {
    private final Consumer<String> changed;
    private final Supplier<String> placeholder;
    private String text = "";
    private boolean focused;

    public UiSearchField(UiRect rect, Consumer<String> changed) {
        this(rect, () -> "...", changed);
    }

    public UiSearchField(UiRect rect, Supplier<String> placeholder, Consumer<String> changed) {
        super(rect);
        this.placeholder = placeholder;
        this.changed = changed;
    }
    @Override public void blur() { focused = false; }
    public String text() { return text; }
    public boolean matches(String name) { return name.toLowerCase(Locale.ROOT).contains(text.toLowerCase(Locale.ROOT)); }
    @Override public boolean click(int x, int y, int button) {
        focused = bounds.contains(x, y);
        if (focused && button == 1) set("");
        return focused;
    }
    public void set(String value) {
        text = value.substring(0, Math.min(64, value.length()));
        changed.accept(text);
    }
    @Override public boolean key(char ch, int code) {
        if (!focused) return false;
        if (code == 1 || code == 28) blur();
        else if (code == 14) { if (!text.isEmpty()) set(text.substring(0, text.length() - 1)); }
        else if (!Character.isISOControl(ch) && ch != '§') set(text + ch);
        return true;
    }
    @Override public void draw(PixelTheme.Canvas canvas, int x, int y) {
        canvas.bevel(bounds, true, 0xff323232);
        canvas.text(bounds, focused ? text + "_" : text.isEmpty() ? placeholder.get() : text, PixelTheme.LIGHT);
    }
}
