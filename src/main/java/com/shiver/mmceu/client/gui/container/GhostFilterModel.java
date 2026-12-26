package com.shiver.mmceu.client.gui.container;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class GhostFilterModel<T> {
    public enum Mode {
        INPUT,
        OUTPUT
    }

    private final List<T> templates;
    private final int[] counts;
    private final String[] labels;
    private final int max, step;
    private Mode mode;

    public GhostFilterModel(int size, int max, int step, Mode mode) {
        if (max < 1 || step < 1) {
            throw new IllegalArgumentException("Invalid amount range");
        }
        this.mode = mode;
        this.max = max;
        this.step = step;
        templates = new ArrayList<>(size);
        counts = new int[size];
        labels = new String[size];
        for (int i = 0; i < size; i++) {
            templates.add(null);
        }
    }

    public Mode mode() {
        return mode;
    }

    public void toggle() {
        mode = mode == Mode.INPUT ? Mode.OUTPUT : Mode.INPUT;
    }

    public T template(int index) {
        return templates.get(index);
    }

    public int count(int index) {
        return counts[index];
    }

    public void drop(int index, T value, String label, int count) {
        templates.set(index, value);
        counts[index] = value == null ? 0 : Math.max(1, Math.min(max, count));
        labels[index] = value == null ? "" : label.toLowerCase(Locale.ROOT);
    }

    public boolean adjust(int index, int delta, boolean shift) {
        if (template(index) == null || delta == 0) {
            return false;
        }
        long next = counts[index] + (long) Integer.signum(delta) * (shift ? step : 1);
        counts[index] = (int) Math.min(max, Math.max(1, next));
        return true;
    }

    public static int adjustMarkedItems(int current, int delta, boolean shift, boolean ctrl) {
        if (delta == 0) {
            return current;
        }
        long next = shift && ctrl
                ? (delta > 0 ? current * 2L : current / 2L)
                : current + Integer.signum(delta) * (ctrl ? 100L : shift ? 10L : 1L);
        return (int) Math.min((long) Integer.MAX_VALUE, Math.max(1L, next));
    }

    static int adjustMillibuckets(int current, int delta, boolean shift) {
        if (current <= 0 || delta == 0) {
            return current;
        }
        long next = current + Integer.signum(delta) * (shift ? 10000L : 1000L);
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1000L, next));
    }

    public boolean matches(int index, String query) {
        return query.isEmpty() || labels[index] != null && labels[index].contains(query.toLowerCase(Locale.ROOT));
    }
}
