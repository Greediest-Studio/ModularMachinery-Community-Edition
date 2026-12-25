package com.shiver.mmceu.compat.crafttweaker.builder;

import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipeBuilder")
public class RecipeBuilder {
    @ZenMethod
    public static RecipePrimer newBuilder(
            String recipeRegistryName, String associatedMachineRegistryName, int processingTickTime) {
        return new RecipePrimer(recipeRegistryName, associatedMachineRegistryName, processingTickTime, 0, false);
    }

    @ZenMethod
    public static RecipePrimer newBuilder(
            String recipeRegistryName,
            String associatedMachineRegistryName,
            int processingTickTime,
            int sortingPriority) {
        return new RecipePrimer(
                recipeRegistryName, associatedMachineRegistryName, processingTickTime, sortingPriority, false);
    }

    @ZenMethod
    public static RecipePrimer newBuilder(
            String recipeRegistryName,
            String associatedMachineRegistryName,
            int processingTickTime,
            int sortingPriority,
            boolean cancelIfPerTickFails) {
        return new RecipePrimer(
                recipeRegistryName,
                associatedMachineRegistryName,
                processingTickTime,
                sortingPriority,
                cancelIfPerTickFails);
    }
}
