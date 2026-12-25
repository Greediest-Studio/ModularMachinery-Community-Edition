package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.client.gui.UiRect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The badge strip belongs to its cell. Input and output indices are local to their own side. */
public final class FlowRecipeLayout {
    public static final int WIDTH = 170, HEIGHT = 166;
    public static final int CELL = 18, ROW = 23;
    public final UiRect canvas, header, conditions, arrow, previous, next, number, preview, project;
    public final UiRect energyIn, energyOut, details;
    public final int pages;
    private final int inputs, outputs, left, right, rows;

    public FlowRecipeLayout(int inputs, int outputs) { this(WIDTH, HEIGHT, inputs, outputs); }

    public FlowRecipeLayout(int width, int height, int inputs, int outputs) {
        this(width, height, inputs, outputs, false, false);
    }

    FlowRecipeLayout(int width, int height, int inputs, int outputs, boolean inBar, boolean outBar) {
        if (width < 138 || height < 74 || inputs < 0 || outputs < 0) throw new IllegalArgumentException("Invalid canvas");
        this.inputs = inputs;
        this.outputs = outputs;
        canvas = new UiRect(0, 0, width, height);
        header = new UiRect(3, 2, width - 6, 11);
        conditions = new UiRect(3, height - 30, width - 6, 11);
        rows = Math.max(1, (height - 51) / ROW);
        int start = inBar ? 19 : 1, end = width - (outBar ? 19 : 1);
        int total = (end - start - 22) / CELL;
        int mid = 14 + rows * ROW / 2;
        energyIn = inBar ? new UiRect(0, mid - 27, 18, 54) : null;
        energyOut = outBar ? new UiRect(width - 18, mid - 27, 18, 54) : null;
        int best = Integer.MAX_VALUE, split = 1;
        for (int n = 1; n < total; n++) {
            int count = Math.max(1 + (inputs - 1) / (n * rows), 1 + (outputs - 1) / ((total - n) * rows));
            if (count < best || count == best && Math.abs(2 * n - total) < Math.abs(2 * split - total)) {
                best = count;
                split = n;
            }
        }
        left = split;
        right = total - split;
        pages = best;
        arrow = new UiRect(start + left * CELL + (end - start - total * CELL - 22) / 2, mid - 7, 22, 15);
        details = new UiRect(2, height - 18, 64, 15);
        previous = new UiRect(3, height - 18, 14, 15);
        next = new UiRect(51, height - 18, 14, 15);
        number = new UiRect(17, height - 18, 34, 15);
        int w = (width - 72) / 2;
        preview = new UiRect(68, height - 18, w, 15);
        project = new UiRect(70 + w, height - 18, w, 15);
    }

    public static final class Cell {
        public final boolean input;
        public final int index;
        public final UiRect bounds;
        private Cell(boolean input, int index, UiRect bounds) {
            this.input = input;
            this.index = index;
            this.bounds = bounds;
        }
    }

    public List<Cell> page(int page) {
        if (page < 0 || page >= pages) throw new IllegalArgumentException("Unknown page");
        List<Cell> cells = new ArrayList<>();
        side(cells, page * left * rows, inputs, true);
        side(cells, page * right * rows, outputs, false);
        return Collections.unmodifiableList(cells);
    }

    private void side(List<Cell> cells, int start, int total, boolean input) {
        int columns = input ? left : right;
        int n = Math.min(columns * rows, total - start);
        if (n <= 0) return;
        int used = 1 + (n - 1) / columns;
        int top = 14 + (rows - used) * ROW / 2;
        int center = input ? arrow.x - columns * CELL / 2 : arrow.right() + columns * CELL / 2;
        for (int i = 0; i < n; i++) {
            int rowWidth = Math.min(columns, n - (i / columns) * columns);
            int x = center - rowWidth * CELL / 2 + i % columns * CELL;
            cells.add(new Cell(input, start + i, new UiRect(x, top + i / columns * ROW, CELL, ROW)));
        }
    }
}
