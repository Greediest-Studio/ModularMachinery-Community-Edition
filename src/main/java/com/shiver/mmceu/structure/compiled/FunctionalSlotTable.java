package com.shiver.mmceu.structure.compiled;

import com.shiver.mmceu.api.structure.FunctionalSlot;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nullable;

public final class FunctionalSlotTable {
    private final FunctionalSlot[] slots;
    private final Long2IntOpenHashMap lookup;

    FunctionalSlotTable(List<FunctionalSlot> source, HorizontalRotation rotation, int[] palette) {
        slots = new FunctionalSlot[source.size()];
        for (int i = 0; i < slots.length; i++) {
            FunctionalSlot src = source.get(i);
            slots[i] = new FunctionalSlot(
                    rotation.x(src.rx, src.rz),
                    src.ry,
                    rotation.z(src.rx, src.rz),
                    src.kind,
                    palette[src.matcherPaletteIndex],
                    src.selectorTag,
                    src.groupId,
                    src.metadata());
        }
        Arrays.sort(
                slots,
                Comparator.comparingInt((FunctionalSlot s) -> s.rx)
                        .thenComparingInt(s -> s.ry)
                        .thenComparingInt(s -> s.rz));
        lookup = new Long2IntOpenHashMap(slots.length);
        lookup.defaultReturnValue(-1);
        for (int i = 0; i < slots.length; i++) {
            FunctionalSlot s = slots[i];
            lookup.put(key(s.rx, s.ry, s.rz), i);
        }
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 65535) << 32) | ((long) (y & 65535) << 16) | (z & 65535);
    }

    public int size() {
        return slots.length;
    }

    public FunctionalSlot get(int i) {
        return slots[i];
    }

    @Nullable
    public FunctionalSlot at(int x, int y, int z) {
        if (x != (short) x || y != (short) y || z != (short) z) {
            return null;
        }
        int index = lookup.get(key(x, y, z));
        return index < 0 ? null : slots[index];
    }
}
