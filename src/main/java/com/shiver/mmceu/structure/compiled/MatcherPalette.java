package com.shiver.mmceu.structure.compiled;

import com.shiver.mmceu.api.structure.BlockMatcher;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MatcherPalette {
    private static final class Entry {
        final BlockMatcher matcher;

        Entry(BlockMatcher matcher) {
            this.matcher = matcher;
        }

        @Override
        public int hashCode() {
            return matcher.hashCode();
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof Entry && matcher.samePaletteEntry(((Entry) obj).matcher);
        }
    }

    private final List<BlockMatcher> values = new ArrayList<>();
    private final Map<Entry, Integer> indices = new HashMap<>();
    private BlockMatcher previous;
    private int previousIndex;

    public int index(BlockMatcher matcher) {
        if (matcher != null && matcher == previous) {
            return previousIndex;
        }
        Entry key = new Entry(java.util.Objects.requireNonNull(matcher));
        Integer id = indices.get(key);
        if (id == null) {
            id = values.size();
            values.add(matcher);
            indices.put(key, id);
        }
        previous = matcher;
        return previousIndex = id;
    }

    public BlockMatcher[] freeze() {
        return values.toArray(new BlockMatcher[0]);
    }
}
