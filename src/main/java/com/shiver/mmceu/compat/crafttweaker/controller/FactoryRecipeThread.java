package com.shiver.mmceu.compat.crafttweaker.controller;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot;
import crafttweaker.annotations.ZenRegister;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.util.ResourceLocation;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.FactoryRecipeThread")
public final class FactoryRecipeThread extends RecipeThread {
    private final String name;
    private final Set<ResourceLocation> recipes = new LinkedHashSet<>();

    public FactoryRecipeThread(Slot slot, String name) {
        super(slot);
        this.name = name;
    }

    @ZenMethod
    public static FactoryRecipeThread createCoreThread(String threadName) {
        return new FactoryRecipeThread(null, threadName);
    }

    @ZenGetter("isWorking")
    public boolean isWorking() {
        return getActiveRecipe() != null;
    }

    @ZenGetter("isIdle")
    public boolean isIdle() {
        return !isWorking();
    }

    @ZenGetter("isCoreThread")
    public boolean isCoreThread() {
        return name != null;
    }

    @ZenGetter("threadName")
    public String getThreadName() {
        return name;
    }

    @ZenMethod
    public FactoryRecipeThread addRecipe(String recipeName) {
        recipes.add(NamespaceAliases.parse(recipeName));
        return this;
    }

    public Set<ResourceLocation> recipes() {
        return Collections.unmodifiableSet(recipes);
    }
}
