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
        MachineBuilder.getBuilder(machineName).category(MachineJEICategory.create(key, null, null, 0));
    }

    @ZenMethod
    public static void addJEICategory(String machineName, String key, String displayName) {
        MachineBuilder.getBuilder(machineName).category(MachineJEICategory.create(key, displayName, null, 0));
    }

    @ZenMethod
    public static void addJEICategory(String machineName, String key, IItemStack icon) {
        MachineBuilder.getBuilder(machineName).category(MachineJEICategory.create(key, null, icon, 0));
    }

    @ZenMethod
    public static void addJEICategory(String machineName, String key, String displayName, IItemStack icon) {
        MachineBuilder.getBuilder(machineName).category(MachineJEICategory.create(key, displayName, icon, 0));
    }

    @ZenMethod
    public static void addJEICategory(String machineName, String key, String displayName, IItemStack icon, int priority) {
        MachineBuilder.getBuilder(machineName).category(MachineJEICategory.create(key, displayName, icon, priority));
    }

    @ZenMethod
    public static void addJEICategory(String machineName, MachineJEICategory category) {
        MachineBuilder.getBuilder(machineName).category(category);
    }

    @ZenMethod
    public static void addControllerMode(String machineName, ControllerMode mode) {
        MachineBuilder.getBuilder(machineName).mode(mode);
    }

    @ZenMethod
    public static void addSmartInterfaceType(String machineName, SmartInterfaceType type) {
        MachineBuilder.getBuilder(machineName).addSmartInterfaceType(type);
    }

    @ZenMethod
    public static void setMaxParallelism(String machineName, int maxParallelism) {
        MachineBuilder.getBuilder(machineName).setMaxParallelism(maxParallelism);
    }

    @ZenMethod
    public static void setInternalParallelism(String machineName, int parallelism) {
        MachineBuilder.getBuilder(machineName).setInternalParallelism(parallelism);
    }

    @ZenMethod
    public static void setMaxThreads(String machineName, int maxThreads) {
        MachineBuilder.getBuilder(machineName).setMaxThreads(maxThreads);
    }

    @ZenMethod
    public static void addCoreThread(String machineName, FactoryRecipeThread thread) {
        MachineBuilder.getBuilder(machineName).addCoreThread(thread);
    }

    @ZenMethod
    public static void setMachineGeoModel(String machineName, String modelName) {
        MachineBuilder.getBuilder(machineName).model = NamespaceAliases.parse(modelName);
    }

    @ZenMethod
    public static void setMachinePrefix(String machineName, String prefixName) {
        MachineBuilder.getBuilder(machineName).prefix = prefixName;
    }
}
