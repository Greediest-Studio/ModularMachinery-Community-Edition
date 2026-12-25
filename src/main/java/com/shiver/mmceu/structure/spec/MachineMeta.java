package com.shiver.mmceu.structure.spec;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.translation.I18n;

public final class MachineMeta {
    public static final class JeiCategorySpec {
        public final String key;
        public final String displayName;
        public final ItemStack icon;
        public final int priority;

        public JeiCategorySpec(String key, String displayName, ItemStack icon, int priority) {
            this.key = Objects.requireNonNull(key);
            this.displayName = displayName == null ? "" : displayName;
            this.icon = icon == null || icon.isEmpty() ? ItemStack.EMPTY : icon.copy();
            this.priority = priority;
        }
    }

    public final ResourceLocation id;
    public final String translationKey, displayName;
    public final int color, maxExecutionSlots;
    public final List<String> modes;
    public final java.util.Map<String, String> modeLabels;
    public final java.util.Map<String, ModeButton> modeButtons;

    public static final class ModeButton {
        public static final ModeButton DEFAULT =
                new ModeButton(true, "gui.controller.mode.switch", "gui.controller.mode.current");
        public final boolean visible;
        public final String tooltip, currentModeTooltip;

        public ModeButton(boolean visible, String tooltip, String currentModeTooltip) {
            this.visible = visible;
            this.tooltip = tooltip;
            this.currentModeTooltip = currentModeTooltip;
        }
    }

    public ModeButton modeButton(String group) {
        return modeButtons.getOrDefault(group, ModeButton.DEFAULT);
    }

    public final boolean requiresBlueprint, hasFactory, factoryOnly;
    public final List<JeiCategorySpec> jeiCategories;
    public final List<String> coreThreads;

    public MachineMeta(
            ResourceLocation id,
            String translationKey,
            String displayName,
            int color,
            List<String> modes,
            int maxExecutionSlots,
            boolean requiresBlueprint) {
        this(
                id,
                translationKey,
                displayName,
                color,
                modes,
                maxExecutionSlots,
                requiresBlueprint,
                Collections.emptyList(),
                Collections.emptyList());
    }

    public MachineMeta(
            ResourceLocation id,
            String translationKey,
            String displayName,
            int color,
            List<String> modes,
            int maxExecutionSlots,
            boolean requiresBlueprint,
            List<JeiCategorySpec> jeiCategories) {
        this(
                id,
                translationKey,
                displayName,
                color,
                modes,
                maxExecutionSlots,
                requiresBlueprint,
                jeiCategories,
                Collections.emptyList());
    }

    public MachineMeta(
            ResourceLocation id,
            String translationKey,
            String displayName,
            int color,
            List<String> modes,
            int maxExecutionSlots,
            boolean requiresBlueprint,
            List<JeiCategorySpec> jeiCategories,
            List<String> coreThreads) {
        this(
                id,
                translationKey,
                displayName,
                color,
                modes,
                maxExecutionSlots,
                requiresBlueprint,
                jeiCategories,
                coreThreads,
                Collections.emptyMap());
    }

    public MachineMeta(
            ResourceLocation id,
            String translationKey,
            String displayName,
            int color,
            List<String> modes,
            int maxExecutionSlots,
            boolean requiresBlueprint,
            List<JeiCategorySpec> jeiCategories,
            List<String> coreThreads,
            java.util.Map<String, String> modeLabels) {
        this(
                id,
                translationKey,
                displayName,
                color,
                modes,
                maxExecutionSlots,
                requiresBlueprint,
                jeiCategories,
                coreThreads,
                modeLabels,
                maxExecutionSlots > 1,
                false);
    }

    public MachineMeta(
            ResourceLocation id,
            String translationKey,
            String displayName,
            int color,
            List<String> modes,
            int maxExecutionSlots,
            boolean requiresBlueprint,
            List<JeiCategorySpec> jeiCategories,
            List<String> coreThreads,
            java.util.Map<String, String> modeLabels,
            boolean hasFactory,
            boolean factoryOnly) {
        this(
                id,
                translationKey,
                displayName,
                color,
                modes,
                maxExecutionSlots,
                requiresBlueprint,
                jeiCategories,
                coreThreads,
                modeLabels,
                hasFactory,
                factoryOnly,
                Collections.emptyMap());
    }

    public MachineMeta(
            ResourceLocation id,
            String translationKey,
            String displayName,
            int color,
            List<String> modes,
            int maxExecutionSlots,
            boolean requiresBlueprint,
            List<JeiCategorySpec> jeiCategories,
            List<String> coreThreads,
            java.util.Map<String, String> modeLabels,
            boolean hasFactory,
            boolean factoryOnly,
            java.util.Map<String, ModeButton> modeButtons) {
        this.modeButtons = Collections.unmodifiableMap(new java.util.LinkedHashMap<>(modeButtons));
        this.hasFactory = hasFactory;
        this.factoryOnly = factoryOnly;
        this.modeLabels = Collections.unmodifiableMap(new java.util.LinkedHashMap<>(modeLabels));
        if ((color & 0xff000000) != 0 || maxExecutionSlots < 1) {
            throw new IllegalArgumentException("Invalid RGB or slots");
        }
        this.id = NamespaceAliases.normalize(id);
        this.translationKey = Objects.requireNonNull(translationKey);
        this.displayName = Objects.requireNonNull(displayName);
        this.color = color;
        this.modes = immutableStrings(modes);
        this.maxExecutionSlots = maxExecutionSlots;
        this.requiresBlueprint = requiresBlueprint;
        List<JeiCategorySpec> cats = new ArrayList<>();
        if (jeiCategories != null) {
            for (JeiCategorySpec cat : jeiCategories) {
                cats.add(Objects.requireNonNull(cat));
            }
        }
        this.jeiCategories = Collections.unmodifiableList(cats);
        this.coreThreads = coreThreads == null ? Collections.emptyList() : immutableStrings(coreThreads);
    }

    public String localizedName() {
        return localizedName(id, translationKey, displayName);
    }

    @SuppressWarnings("deprecation")
    public static String localizedName(ResourceLocation id, String key, String fallback) {
        if (!key.isEmpty() && I18n.canTranslate(key)) {
            return I18n.translateToLocal(key);
        }
        String legacy = "modularmachinery." + id.getPath();
        if (I18n.canTranslate(legacy)) {
            return I18n.translateToLocal(legacy);
        }
        String current = "mmceu." + id.getPath();
        if (I18n.canTranslate(current)) {
            return I18n.translateToLocal(current);
        }
        return I18n.canTranslate(fallback) ? I18n.translateToLocal(fallback) : fallback;
    }

    public boolean acceptsGeneric(boolean factory) {
        return !requiresBlueprint && (factory ? hasFactory || factoryOnly : !factoryOnly);
    }

    static List<String> immutableStrings(List<String> values) {
        List<String> copy = new ArrayList<>(values);
        for (String value : copy) {
            Objects.requireNonNull(value);
        }
        return Collections.unmodifiableList(copy);
    }
}
