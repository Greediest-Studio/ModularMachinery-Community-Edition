package com.shiver.mmceu.api.structure;

import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;

public final class FunctionalSlot {
    public final int rx, ry, rz, matcherPaletteIndex;
    public final FunctionalSlotKind kind;

    @Nullable
    public final String selectorTag;

    @Nullable
    public final Integer groupId;

    private final NBTTagCompound metadata;

    public FunctionalSlot(
            int rx,
            int ry,
            int rz,
            FunctionalSlotKind kind,
            int matcherPaletteIndex,
            @Nullable String selectorTag,
            @Nullable Integer groupId,
            @Nullable NBTTagCompound metadata) {
        if (matcherPaletteIndex < 0) {
            throw new IllegalArgumentException("Negative palette index");
        }
        this.rx = rx;
        this.ry = ry;
        this.rz = rz;
        this.kind = Objects.requireNonNull(kind);
        this.matcherPaletteIndex = matcherPaletteIndex;
        this.selectorTag = selectorTag;
        this.groupId = groupId;
        this.metadata = metadata == null ? null : metadata.copy();
    }

    @Nullable
    public NBTTagCompound metadata() {
        return metadata == null ? null : metadata.copy();
    }
}
