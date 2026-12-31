package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.compat.crafttweaker.controller.FactoryRecipeThread;
import com.shiver.mmceu.compat.crafttweaker.value.ControllerMode;
import com.shiver.mmceu.compat.crafttweaker.value.SmartInterfaceType;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.item.IItemStack;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineModifier")
public class MachineModifier {
    @ZenMethod
    public static void addJEICategory(String machineName, String key) {
        ScriptBuilders.current().edits(machineName).category(MachineJEICategory.create(key, null, null, 0));
    }

    @ZenMethod
    public static void addJEICategory(String machineName, String key, String displayName) {
        ScriptBuilders.current().edits(machineName).category(MachineJEICategory.create(key, displayName, null, 0));
    }

    @ZenMethod
    public static void addJEICategory(String machineName, String key, IItemStack icon) {
        ScriptBuilders.current().edits(machineName).category(MachineJEICategory.create(key, null, icon, 0));
    }

    @ZenMethod
    public static void addJEICategory(String machineName, String key, String displayName, IItemStack icon) {
        ScriptBuilders.current().edits(machineName).category(MachineJEICategory.create(key, displayName, icon, 0));
    }

    @ZenMethod
    public static void addJEICategory(
            String machineName, String key, String displayName, IItemStack icon, int priority) {
        ScriptBuilders.current()
                .edits(machineName)
                .category(MachineJEICategory.create(key, displayName, icon, priority));
    }

    @ZenMethod
    public static void addJEICategory(String machineName, MachineJEICategory category) {
        ScriptBuilders.current().edits(machineName).category(category);
    }

    @ZenMethod
    public static void addControllerMode(String machineName, ControllerMode mode) {
        ScriptBuilders.current().edits(machineName).mode(mode);
    }

    @ZenMethod
    public static void addSmartInterfaceType(String machineName, SmartInterfaceType type) {
        ScriptBuilders.current().edits(machineName).interfaces.put(type.getType(), type);
    }

    @ZenMethod
    public static void setMaintenance(String machineName, boolean enabled) {
        ScriptBuilders.current().edits(machineName).maintenance = enabled;
    }

    @ZenMethod
    public static void setMuffler(String machineName, boolean enabled) {
        ScriptBuilders.current().edits(machineName).muffler = enabled;
    }

    @ZenMethod
    public static void setMaxParallelism(String machineName, int maxParallelism) {
        ScriptBuilders.current().edits(machineName).limit = maxParallelism;
    }

    @ZenMethod
    public static void setInternalParallelism(String machineName, int parallelism) {
        ScriptBuilders.current().edits(machineName).internal(parallelism);
    }

    @ZenMethod
    public static void setMaxThreads(String machineName, int maxThreads) {
        ScriptBuilders.current().edits(machineName).maxSlots = maxThreads;
    }

    @ZenMethod
    public static void addCoreThread(String machineName, FactoryRecipeThread thread) {
        ScriptBuilders.current().edits(machineName).threads.add(thread);
    }

    @ZenMethod
    public static void setMachineGeoModel(String machineName, String modelName) {
        ScriptBuilders.current().edits(machineName).model = NamespaceAliases.parse(modelName);
    }

    @ZenMethod
    public static void setMachinePrefix(String machineName, String prefixName) {
        ScriptBuilders.current().edits(machineName).prefix = prefixName;
    }
}
