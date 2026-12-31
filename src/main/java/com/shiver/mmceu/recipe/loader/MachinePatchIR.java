package com.shiver.mmceu.recipe.loader;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import java.util.*;
import net.minecraft.util.ResourceLocation;

public final class MachinePatchIR {
    public final ResourceLocation id;
    private final List<String> modes, threads, presets;
    private final Map<String, String> labels, messages;
    private final List<MachineMeta.JeiCategorySpec> categories;
    private final Integer slots, limit, internal;
    private final Boolean maintenance, muffler;
    private final Map<String, MachineMeta.ModeButton> buttons;
    private final Map<String, MachineBehaviorSpec.SmartInfo> smartInfo;
    private final ResourceLocation model;
    private final String prefix;

    public MachinePatchIR(
            ResourceLocation id,
            List<String> modes,
            Map<String, String> labels,
            List<MachineMeta.JeiCategorySpec> categories,
            List<String> threads,
            Integer slots,
            Integer limit,
            Integer internal,
            List<String> presets,
            Map<String, String> messages,
            ResourceLocation model,
            String prefix,
            Map<String, MachineMeta.ModeButton> buttons,
            Map<String, MachineBehaviorSpec.SmartInfo> smartInfo,
            Boolean maintenance,
            Boolean muffler) {
        this.maintenance = maintenance;
        this.muffler = muffler;
        this.buttons = new LinkedHashMap<>(buttons);
        this.smartInfo = new LinkedHashMap<>(smartInfo);
        this.id = NamespaceAliases.normalize(id);
        this.modes = DefinitionIRBundle.freeze(modes);
        this.labels = new LinkedHashMap<>(labels);
        this.categories = new ArrayList<>();
        for (MachineMeta.JeiCategorySpec c : categories) {
            this.categories.add(copy(c));
        }
        this.threads = DefinitionIRBundle.freeze(threads);
        this.slots = slots;
        this.limit = limit;
        this.internal = internal;
        this.presets = DefinitionIRBundle.freeze(presets);
        this.messages = new LinkedHashMap<>(messages);
        this.model = model;
        this.prefix = prefix;
    }

    private static MachineMeta.JeiCategorySpec copy(MachineMeta.JeiCategorySpec c) {
        return new MachineMeta.JeiCategorySpec(c.key, c.displayName, c.icon, c.priority);
    }

    public MachineDefinitionIR apply(MachineDefinitionIR base, int minimumSlots) {
        MachineMeta m = base.meta;
        if (!m.id.equals(id)) {
            throw new IllegalArgumentException("Wrong patch target " + id);
        }
        Set<String> mergedModes = new LinkedHashSet<>(m.modes);
        mergedModes.addAll(modes);
        Map<String, String> mergedLabels = new LinkedHashMap<>(m.modeLabels);
        mergedLabels.putAll(labels);
        Map<String, MachineMeta.ModeButton> mergedButtons = new LinkedHashMap<>(m.modeButtons);
        mergedButtons.putAll(buttons);
        Map<String, MachineMeta.JeiCategorySpec> byKey = new LinkedHashMap<>();
        for (MachineMeta.JeiCategorySpec c : m.jeiCategories) {
            byKey.put(c.key, c);
        }
        for (MachineMeta.JeiCategorySpec c : categories) {
            byKey.put(c.key, copy(c));
        }
        List<MachineMeta.JeiCategorySpec> ordered = new ArrayList<>(byKey.values());
        ordered.sort(Comparator.comparingInt(c -> c.priority));
        List<String> core = new ArrayList<>(m.coreThreads);
        core.addAll(threads);
        int count = slots == null ? Math.max(minimumSlots, m.maxExecutionSlots) : slots;
        MachineMeta meta = new MachineMeta(
                id,
                prefix == null ? m.translationKey : prefix + id.getPath(),
                m.displayName,
                m.color,
                new ArrayList<>(mergedModes),
                count,
                ordered,
                core,
                mergedLabels,
                m.hasFactory,
                m.factoryOnly,
                mergedButtons);

        MachineBehaviorSpec b = base.behavior;
        List<String> smart = new ArrayList<>(b.registeredPresets());
        smart.addAll(presets);
        Map<String, String> failures = new LinkedHashMap<>(b.smartFailures);
        failures.putAll(messages);
        Map<String, MachineBehaviorSpec.SmartInfo> mergedInfo = new LinkedHashMap<>(b.smartInfo);
        mergedInfo.putAll(smartInfo);
        MachineBehaviorSpec behavior = new MachineBehaviorSpec(
                b.parallelizable,
                internal == null ? b.internalParallelism : internal,
                limit == null ? Math.max(b.maxParallelism, internal == null ? 0 : internal) : limit,
                b.failurePolicy,
                smart,
                b.ignoreOutputOverflow,
                b.evenParallelismDistribution,
                failures,
                mergedInfo,
                maintenance == null ? b.maintenance : maintenance,
                muffler == null ? b.muffler : muffler);
        MachineVisualSpec v = base.visual;
        MachineVisualSpec visual = model == null
                ? v
                : new MachineVisualSpec(
                        model,
                        v.hideStructure,
                        v.controllerBounds,
                        v.displayColor,
                        v.controllerGuiBackground,
                        v.factoryGuiBackground);
        return new MachineDefinitionIR(base.sourceLocation, meta, base.blueprint, behavior, visual);
    }
}
