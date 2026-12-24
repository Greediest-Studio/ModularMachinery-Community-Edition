package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The server and client share logical indices. Oversized grids use real pages, never duplicate slots. */
public final class HatchGuiLayout {
    public final UiRect panel, search, io, title, previous, next, pageLabel;
    public final List<UiRect> slots, inventory, controls, groupItems, groupTanks;
    public final int page, pages, first, capacity;
    public final HatchGuiSchema.Kind kind;
    public final boolean bar;

    public List<UiRect> filterSlots() { return groupItems.isEmpty() ? slots : groupItems; }
    public HatchGuiLayout(HatchSpec spec) { this(spec.guiSchema(), 0); }
    public HatchGuiLayout(HatchGuiSchema schema, int page) {
        kind = schema.kind();
        bar = kind == HatchGuiSchema.Kind.ENERGY_BAR || kind == HatchGuiSchema.Kind.HEADER_BAR
                || kind == HatchGuiSchema.Kind.PARALLEL || kind == HatchGuiSchema.Kind.GROUP
                || kind == HatchGuiSchema.Kind.SMART;
        int cols = Math.max(1, Math.min(9, schema.columns()));
        capacity = cols * 6;
        pages = Math.max(1, 1 + (schema.count() - 1) / capacity);
        if (page < 0 || page >= pages) throw new IllegalArgumentException("Unknown hatch page");
        this.page = page;
        first = page * capacity;
        int count = Math.min(capacity, schema.count() - first);
        int rows = Math.max(1, (Math.min(capacity, schema.count()) + cols - 1) / cols);
        int start = 42;
        boolean group = kind == HatchGuiSchema.Kind.GROUP;
        int playerY = start + rows * 18 + 6 + (group ? 40 : 0);
        panel = new UiRect(0, 0, 184, playerY + 82);
        title = new UiRect(6, 5, 110, 13);
        search = new UiRect(6, 21, 116, 17);
        io = new UiRect(126, 21, 52, 17);
        previous = new UiRect(118, 5, 14, 13);
        pageLabel = new UiRect(132, 5, 32, 13);
        next = new UiRect(164, 5, 14, 13);
        List<UiRect> fields = new ArrayList<>();
        Collections.addAll(fields, title, search, io, previous, next, pageLabel);
        List<UiRect> cells = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int w = bar || (kind == HatchGuiSchema.Kind.FLUID_TANKS && count == 1) ? 162 : 18;
            cells.add(new UiRect(w == 162 ? 11 : (184 - cols * 18) / 2 + i % cols * 18,
                    start + i / cols * 18, w, 18));
        }
        slots = Collections.unmodifiableList(cells);
        List<UiRect> items = new ArrayList<>(), tanks = new ArrayList<>();
        if (group) {
            for (int i = 0; i < schema.filterCount(); i++) items.add(new UiRect(11 + 18 * i, start + 20, 18, 18));
            for (int i = 0; i < schema.groupTankCount(); i++) tanks.add(new UiRect(11 + 82 * i, start + 40, 80, 18));
        }
        groupItems = Collections.unmodifiableList(items);
        groupTanks = Collections.unmodifiableList(tanks);
        fields.addAll(groupItems);
        fields.addAll(groupTanks);
        List<UiRect> player = new ArrayList<>();
        for (int i = 0; i < 36; i++) {
            player.add(new UiRect(11 + i % 9 * 18, playerY + i / 9 * 18 + (i >= 27 ? 4 : 0), 18, 18));
        }
        inventory = Collections.unmodifiableList(player);
        fields.addAll(slots);
        fields.addAll(inventory);
        controls = Collections.unmodifiableList(fields);
    }
}
