package com.shiver.mmceu.structure;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import net.minecraft.util.ResourceLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class MachineMeta {
    public final ResourceLocation id;
    public final String translationKey, displayName;
    public final int color, maxExecutionSlots;
    public final List<String> modes;
    public final boolean requiresBlueprint;

    public MachineMeta(ResourceLocation id, String translationKey, String displayName, int color,
                       List<String> modes, int maxExecutionSlots, boolean requiresBlueprint) {
        if ((color & 0xff000000) != 0 || maxExecutionSlots < 1) throw new IllegalArgumentException("Invalid RGB or slots");
        this.id = NamespaceAliases.normalize(id);
        this.translationKey = Objects.requireNonNull(translationKey);
        this.displayName = Objects.requireNonNull(displayName);
        this.color = color;
        this.modes = immutableStrings(modes);
        this.maxExecutionSlots = maxExecutionSlots;
        this.requiresBlueprint = requiresBlueprint;
    }

    static List<String> immutableStrings(List<String> values) {
        List<String> copy = new ArrayList<>(values);
        for (String value : copy) Objects.requireNonNull(value);
        return Collections.unmodifiableList(copy);
    }
}
