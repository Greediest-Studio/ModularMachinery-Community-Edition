package com.shiver.mmceu.structure.compiled;

import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.structure.spec.StructureOffset;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nullable;

public final class FunctionalSlotTable {
    private final FunctionalSlot[] slots;
    private final Int2IntOpenHashMap lookup;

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
        lookup = new Int2IntOpenHashMap(slots.length);
        lookup.defaultReturnValue(-1);
        for (int i = 0; i < slots.length; i++) {
            FunctionalSlot s = slots[i];
            lookup.put(StructureOffset.pack(s.rx, s.ry, s.rz), i);
        }
    }

    public int size() {
        return slots.length;
    }

    public FunctionalSlot get(int i) {
        return slots[i];
    }

    @Nullable
    public FunctionalSlot at(int x, int y, int z) {
        if (!StructureOffset.contains(x, y, z)) {
            return null;
        }
        int index = lookup.get(StructureOffset.pack(x, y, z));
        return index < 0 ? null : slots[index];
    }
}
