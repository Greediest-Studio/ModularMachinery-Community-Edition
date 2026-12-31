package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.compat.crafttweaker.controller.FactoryRecipeThread;
import com.shiver.mmceu.compat.crafttweaker.value.ControllerMode;
import com.shiver.mmceu.compat.crafttweaker.value.SmartInterfaceType;
import com.shiver.mmceu.recipe.loader.MachinePatchIR;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineMeta;
import java.util.*;
import net.minecraft.util.ResourceLocation;

final class MachineEdits {
    final List<FactoryRecipeThread> threads = new ArrayList<>();
    final Map<String, SmartInterfaceType> interfaces = new LinkedHashMap<>();
    final Map<String, ControllerMode> modes = new LinkedHashMap<>();
    final Map<String, MachineJEICategory> categories = new LinkedHashMap<>();
    Integer limit, internal, maxSlots;
    Boolean maintenance, muffler;

    void internal(int value) {
        internal = value;
        if (limit != null && value > limit) limit = value;
    }

    ResourceLocation model;
    String prefix;

    void category(MachineJEICategory category) {
        categories.put(category.getKey(), category);
    }

    void mode(ControllerMode mode) {
        if (!mode.getModes().containsKey(mode.getDefaultValue())) {
            throw new IllegalArgumentException("Missing default mode");
        }
        modes.put(mode.getName(), mode);
    }

    private List<String> modeIds() {
        List<String> result = new ArrayList<>();
        for (ControllerMode mode : modes.values()) {
            result.add(mode.getName() + "=" + mode.getDefaultValue());
            for (int value : mode.getModes().keySet()) {
                if (value != mode.getDefaultValue()) {
                    result.add(mode.getName() + "=" + value);
                }
            }
        }
        return result;
    }

    MachinePatchIR freeze(ResourceLocation id) {
        List<MachineMeta.JeiCategorySpec> jeiSpecs = new ArrayList<>(categories.size());
        for (MachineJEICategory cat : categories.values()) {
            jeiSpecs.add(new MachineMeta.JeiCategorySpec(
                    cat.getKey(), cat.getDisplayName(), cat.getIcon(), cat.getPriority()));
        }
        List<String> coreThreadNames = new ArrayList<>(threads.size());
        for (FactoryRecipeThread t : threads) {
            coreThreadNames.add(t.getThreadName() == null ? "" : t.getThreadName());
        }
        Map<String, String> modeLabels = new LinkedHashMap<>();
        Map<String, MachineMeta.ModeButton> buttons = new LinkedHashMap<>();
        modes.forEach((group, mode) -> {
            mode.getModes().forEach((value, label) -> modeLabels.put(group + "=" + value, label));
            buttons.put(
                    group,
                    new MachineMeta.ModeButton(
                            mode.isControllerButtonVisible(),
                            mode.getControllerButtonTooltip(),
                            mode.getControllerButtonCurrentModeTooltip()));
        });
        Map<String, MachineBehaviorSpec.SmartInfo> smartInfo = new LinkedHashMap<>();
        Map<String, String> messages = new LinkedHashMap<>();
        interfaces.forEach((key, type) -> {
            smartInfo.put(
                    key,
                    new MachineBehaviorSpec.SmartInfo(
                            type.getHeaderInfo(),
                            type.getValueInfo(),
                            type.getFooterInfo(),
                            type.getDefaultValue(),
                            type.getPriority(),
                            type.getJeiTooltip(),
                            type.getJeiTooltipArgsCount()));
            if (!type.getNotEqualMessage().isEmpty()) {
                messages.put(key, type.getNotEqualMessage());
            }
        });
        return new MachinePatchIR(
                id,
                modeIds(),
                modeLabels,
                jeiSpecs,
                coreThreadNames,
                maxSlots,
                limit,
                internal,
                new ArrayList<>(interfaces.keySet()),
                messages,
                model,
                prefix,
                buttons,
                smartInfo,
                maintenance,
                muffler);
    }
}
