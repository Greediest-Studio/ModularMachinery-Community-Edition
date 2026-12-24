package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.client.gui.UiRect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The badge strip belongs to its cell. Input and output indices are local to their own side. */
public final class FlowRecipeLayout {
    public static final int WIDTH = 170, HEIGHT = 134;
    public static final int CELL = 24;
    public final UiRect canvas, header, conditions, arrow, previous, next, number, preview, project;
    public final int pages, capacity;
    private final int inputs, outputs, columns, rows;

    public FlowRecipeLayout(int inputs, int outputs) { this(WIDTH, HEIGHT, inputs, outputs); }

    public FlowRecipeLayout(int width, int height, int inputs, int outputs) {
        if (width < 138 || height < 74 || inputs < 0 || outputs < 0) throw new IllegalArgumentException("Invalid canvas");
        this.inputs = inputs;
        this.outputs = outputs;
        canvas = new UiRect(0, 0, width, height);
        header = new UiRect(3, 2, width - 6, 11);
        conditions = new UiRect(3, 13, width - 6, 11);
        columns = (width - 26) / (2 * CELL);
        rows = (height - 46) / CELL;
        capacity = columns * rows;
        pages = Math.max(1, 1 + (Math.max(inputs, outputs) - 1) / capacity);
        arrow = new UiRect(width / 2 - 10, 26 + (height - 46 - 12) / 2, 20, 12);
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
        side(cells, page * capacity, inputs, true);
        side(cells, page * capacity, outputs, false);
        return Collections.unmodifiableList(cells);
    }

    private void side(List<Cell> cells, int start, int total, boolean input) {
        int n = Math.min(capacity, total - start);
        if (n <= 0) return;
        int used = 1 + (n - 1) / columns;
        int top = 26 + (canvas.height - 46 - used * CELL) / 2;
        int center = input ? arrow.x / 2 : (canvas.width + arrow.right()) / 2;
        for (int i = 0; i < n; i++) {
            int rowWidth = Math.min(columns, n - (i / columns) * columns);
            int x = center - rowWidth * CELL / 2 + i % columns * CELL;
            cells.add(new Cell(input, start + i, new UiRect(x, top + i / columns * CELL, CELL, CELL)));
        }
    }
}
