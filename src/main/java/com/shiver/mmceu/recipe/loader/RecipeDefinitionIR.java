package com.shiver.mmceu.recipe.loader;

import com.shiver.mmceu.api.recipe.RecipeCallbacks;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.PreCheckHook;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import net.minecraft.util.ResourceLocation;

import java.util.List;
import java.util.Objects;

public final class RecipeDefinitionIR {
    public final String sourceLocation, jeiCategory;
    public final ResourceLocation id, machineId;
    public final int durationTicks, priority, maxParallel, requiredModeMask;
    public final List<RecipeRequirement<?, ?, ?>> requirements;
    public final List<RecipeCondition> conditions;
    public final List<PreCheckHook> preChecks;
    public final boolean recipeTick, factoryTick, hasRecipeOrFactoryTickEvent;

    public final RecipeCallbacks callbacks;

    public RecipeDefinitionIR(String sourceLocation, String id, String machine, int durationTicks, int priority,
                              int maxParallel, int requiredModeMask, List<RecipeRequirement<?, ?, ?>> requirements,
                              List<RecipeCondition> conditions, List<PreCheckHook> preChecks,
                              boolean recipeTick, boolean factoryTick, String jeiCategory) {
        this(sourceLocation, id, machine, durationTicks, priority, maxParallel, requiredModeMask, requirements,
                conditions, preChecks, recipeTick, factoryTick, jeiCategory, RecipeCallbacks.EMPTY);
    }

    public RecipeDefinitionIR(String sourceLocation, String id, String machine, int durationTicks, int priority,
                              int maxParallel, int requiredModeMask, List<RecipeRequirement<?, ?, ?>> requirements,
                              List<RecipeCondition> conditions, List<PreCheckHook> preChecks,
                              boolean recipeTick, boolean factoryTick, String jeiCategory, RecipeCallbacks callbacks) {
        this.callbacks = Objects.requireNonNull(callbacks);
        this.sourceLocation = Objects.requireNonNull(sourceLocation);
        this.id = NamespaceAliases.parse(id);
        this.machineId = NamespaceAliases.parse(machine);
        this.durationTicks = durationTicks;
        this.priority = priority;
        this.maxParallel = maxParallel;
        this.requiredModeMask = requiredModeMask;
        this.requirements = DefinitionIRBundle.freeze(requirements);
        this.conditions = DefinitionIRBundle.freeze(conditions);
        this.preChecks = DefinitionIRBundle.freeze(preChecks);
        this.recipeTick = recipeTick;
        this.factoryTick = factoryTick;
        this.hasRecipeOrFactoryTickEvent = recipeTick || factoryTick;
        this.jeiCategory = Objects.requireNonNull(jeiCategory);
    }

    public CompiledRecipe compile(ResourceTypeRegistry types) {
        CompiledRecipe.Builder builder = new CompiledRecipe.Builder(machineId, id).duration(durationTicks)
                .priority(priority).parallel(maxParallel).modes(requiredModeMask).events(recipeTick, factoryTick)
                .jeiCategory(jeiCategory).callbacks(callbacks);
        requirements.forEach(builder::add);
        conditions.forEach(builder::when);
        List<PreCheckHook> hooks = preChecks;
        if (!hooks.isEmpty()) builder.preCheck(context -> {
            for (PreCheckHook hook : hooks) {
                if (context.cancellation() != null) break;
                hook.check(context);
            }
        });
        return builder.build(types::ordinalOf);
    }
}
