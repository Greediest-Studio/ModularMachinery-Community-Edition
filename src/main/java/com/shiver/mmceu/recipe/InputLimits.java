package com.shiver.mmceu.recipe;

import com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers;
import java.util.Arrays;

/** Built by a single search worker, read only by its commit. Sparse pages follow the candidate bitmap. */
final class InputLimits {
    private final int[][][] pages;
    private final int words, cap;
    final int ceiling;
    private final long revision;
    private final Object inventoryKey;
    private final ResolvedModifiers modifiers;

    InputLimits(
            int groups,
            int recipes,
            int cap,
            int ceiling,
            long revision,
            ResolvedModifiers modifiers,
            Object inventoryKey) {
        pages = new int[groups][][];
        words = (recipes + 63) >>> 6;
        this.cap = cap;
        this.ceiling = ceiling;
        this.revision = revision;
        this.inventoryKey = inventoryKey;
        this.modifiers = modifiers;
    }

    boolean valid(RecipeQuery query) {
        return query.inventory.identity == inventoryKey
                && query.cap == cap
                && query.machineLimit == ceiling
                && query.modifiers == modifiers
                && query.inventory.revision() == revision
                && query.inventory.scopes.length == pages.length;
    }

    void put(int group, int word, int bit, int limit) {
        if (pages[group] == null) pages[group] = new int[words][];
        int[] page = pages[group][word];
        if (page == null) {
            pages[group][word] = page = new int[64];
            Arrays.fill(page, -1);
        }
        page[bit] = limit;
    }

    int get(int group, int word, long bit) {
        int[][] row = pages[group];
        return row == null || row[word] == null ? -1 : row[word][Long.numberOfTrailingZeros(bit)];
    }
}
