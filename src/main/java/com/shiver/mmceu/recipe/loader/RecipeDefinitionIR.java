package com.shiver.mmceu.recipe.loader;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.PreCheckHook;
import com.shiver.mmceu.api.recipe.RecipeCallbacks;
import com.shiver.mmceu.api.recipe.RecipeCommandContainer;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.SmartInterfaceRequirement;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import net.minecraft.util.ResourceLocation;

public final class RecipeDefinitionIR {
    public final float maintenanceMultiplier;
    public final java.util.Map<String, Integer> modeSelections;
    public final List<SmartInterfaceRequirement> smartInterfaces;
    public final String sourceLocation, jeiCategory, threadName;
    public final ResourceLocation id, machineId;
    public final int durationTicks, priority, recipeMaxParallelism, requiredModeMask;
    public final boolean parallelized;
    public final int multipleParallelism, maxParallelismModifier, maxThreads;
    public final List<RecipeRequirement<?, ?, ?>> requirements;
    public final List<RecipeCondition> conditions;
    public final List<PreCheckHook> preChecks;
    public final boolean recipeTick, factoryTick, visibleInJei;
    public final List<String> tooltips;
    public final RecipeCommandContainer commands;

    public final RecipeCallbacks callbacks;

    public RecipeDefinitionIR(
            String sourceLocation,
            String id,
            String machine,
            int durationTicks,
            int priority,
            int maxParallel,
            int requiredModeMask,
            List<RecipeRequirement<?, ?, ?>> requirements,
            List<RecipeCondition> conditions,
            List<PreCheckHook> preChecks,
            boolean recipeTick,
            boolean factoryTick,
            String jeiCategory) {
        this(
                sourceLocation,
                id,
                machine,
                durationTicks,
                priority,
                maxParallel,
                requiredModeMask,
                requirements,
                conditions,
                preChecks,
                recipeTick,
                factoryTick,
                jeiCategory,
                RecipeCallbacks.EMPTY);
    }

    public RecipeDefinitionIR(
            String sourceLocation,
            String id,
            String machine,
            int durationTicks,
            int priority,
            int maxParallel,
            int requiredModeMask,
            List<RecipeRequirement<?, ?, ?>> requirements,
            List<RecipeCondition> conditions,
            List<PreCheckHook> preChecks,
            boolean recipeTick,
            boolean factoryTick,
            String jeiCategory,
            RecipeCallbacks callbacks) {
        this(
                sourceLocation,
                id,
                machine,
                durationTicks,
                priority,
                maxParallel,
                requiredModeMask,
                requirements,
                conditions,
                preChecks,
                recipeTick,
                factoryTick,
                jeiCategory,
                callbacks,
                true,
                "",
                Collections.emptyList(),
                RecipeCommandContainer.EMPTY);
    }

    public RecipeDefinitionIR(
            String sourceLocation,
            String id,
            String machine,
            int durationTicks,
            int priority,
            int maxParallel,
            int requiredModeMask,
            List<RecipeRequirement<?, ?, ?>> requirements,
            List<RecipeCondition> conditions,
            List<PreCheckHook> preChecks,
            boolean recipeTick,
            boolean factoryTick,
            String jeiCategory,
            RecipeCallbacks callbacks,
            boolean visibleInJei,
            String threadName,
            List<String> tooltips,
            RecipeCommandContainer commands) {
        this(
                sourceLocation,
                id,
                machine,
                durationTicks,
                priority,
                true,
                1,
                0,
                maxParallel,
                Integer.MAX_VALUE,
                requiredModeMask,
                requirements,
                conditions,
                preChecks,
                recipeTick,
                factoryTick,
                jeiCategory,
                callbacks,
                visibleInJei,
                threadName,
                tooltips,
                commands);
    }

    public RecipeDefinitionIR(
            String sourceLocation,
            String id,
            String machine,
            int durationTicks,
            int priority,
            boolean parallelized,
            int multipleParallelism,
            int maxParallelismModifier,
            int recipeMaxParallelism,
            int maxThreads,
            int requiredModeMask,
            List<RecipeRequirement<?, ?, ?>> requirements,
            List<RecipeCondition> conditions,
            List<PreCheckHook> preChecks,
            boolean recipeTick,
            boolean factoryTick,
            String jeiCategory,
            RecipeCallbacks callbacks,
            boolean visibleInJei,
            String threadName,
            List<String> tooltips,
            RecipeCommandContainer commands) {
        this(
                sourceLocation,
                id,
                machine,
                durationTicks,
                priority,
                parallelized,
                multipleParallelism,
                maxParallelismModifier,
                recipeMaxParallelism,
                maxThreads,
                requiredModeMask,
                requirements,
                conditions,
                preChecks,
                recipeTick,
                factoryTick,
                jeiCategory,
                callbacks,
                visibleInJei,
                threadName,
                tooltips,
                commands,
                Collections.emptyMap(),
                Collections.emptyList());
    }

    public RecipeDefinitionIR(
            String sourceLocation,
            String id,
            String machine,
            int durationTicks,
            int priority,
            boolean parallelized,
            int multipleParallelism,
            int maxParallelismModifier,
            int recipeMaxParallelism,
            int maxThreads,
            int requiredModeMask,
            List<RecipeRequirement<?, ?, ?>> requirements,
            List<RecipeCondition> conditions,
            List<PreCheckHook> preChecks,
            boolean recipeTick,
            boolean factoryTick,
            String jeiCategory,
            RecipeCallbacks callbacks,
            boolean visibleInJei,
            String threadName,
            List<String> tooltips,
            RecipeCommandContainer commands,
            java.util.Map<String, Integer> modes,
            List<SmartInterfaceRequirement> interfaces) {
        this(
                sourceLocation,
                id,
                machine,
                durationTicks,
                priority,
                parallelized,
                multipleParallelism,
                maxParallelismModifier,
                recipeMaxParallelism,
                maxThreads,
                requiredModeMask,
                requirements,
                conditions,
                preChecks,
                recipeTick,
                factoryTick,
                jeiCategory,
                callbacks,
                visibleInJei,
                threadName,
                tooltips,
                commands,
                modes,
                interfaces,
                1f);
    }

    public RecipeDefinitionIR(
            String sourceLocation,
            String id,
            String machine,
            int durationTicks,
            int priority,
            boolean parallelized,
            int multipleParallelism,
            int maxParallelismModifier,
            int recipeMaxParallelism,
            int maxThreads,
            int requiredModeMask,
            List<RecipeRequirement<?, ?, ?>> requirements,
            List<RecipeCondition> conditions,
            List<PreCheckHook> preChecks,
            boolean recipeTick,
            boolean factoryTick,
            String jeiCategory,
            RecipeCallbacks callbacks,
            boolean visibleInJei,
            String threadName,
            List<String> tooltips,
            RecipeCommandContainer commands,
            java.util.Map<String, Integer> modes,
            List<SmartInterfaceRequirement> interfaces,
            float maintenanceMultiplier) {
        this.maintenanceMultiplier = maintenanceMultiplier;
        modeSelections = Collections.unmodifiableMap(new java.util.LinkedHashMap<>(modes));
        smartInterfaces = DefinitionIRBundle.freeze(interfaces);
        this.callbacks = Objects.requireNonNull(callbacks);
        this.sourceLocation = Objects.requireNonNull(sourceLocation);
        this.id = NamespaceAliases.parse(id);
        this.machineId = NamespaceAliases.parse(machine);
        this.durationTicks = durationTicks;
        this.priority = priority;
        this.parallelized = parallelized;
        this.multipleParallelism = Math.max(1, multipleParallelism);
        this.maxParallelismModifier = maxParallelismModifier;
        this.recipeMaxParallelism = recipeMaxParallelism == -1 ? Integer.MAX_VALUE : recipeMaxParallelism;
        this.maxThreads = maxThreads;
        this.requiredModeMask = requiredModeMask;
        this.requirements = DefinitionIRBundle.freeze(requirements);
        this.conditions = DefinitionIRBundle.freeze(conditions);
        this.preChecks = DefinitionIRBundle.freeze(preChecks);
        this.recipeTick = recipeTick;
        this.factoryTick = factoryTick;
        this.jeiCategory = Objects.requireNonNull(jeiCategory);
        this.visibleInJei = visibleInJei;
        this.threadName = threadName == null ? "" : threadName.trim();
        this.tooltips =
                tooltips == null || tooltips.isEmpty() ? Collections.emptyList() : DefinitionIRBundle.freeze(tooltips);
        this.commands = commands == null ? RecipeCommandContainer.EMPTY : commands;
    }

    // Mode resolution changes only the mask. All collections have already been frozen.
    private RecipeDefinitionIR(RecipeDefinitionIR source, int mask) {
        sourceLocation = source.sourceLocation;
        id = source.id;
        machineId = source.machineId;
        durationTicks = source.durationTicks;
        priority = source.priority;
        parallelized = source.parallelized;
        multipleParallelism = source.multipleParallelism;
        maxParallelismModifier = source.maxParallelismModifier;
        recipeMaxParallelism = source.recipeMaxParallelism;
        maxThreads = source.maxThreads;
        maintenanceMultiplier = source.maintenanceMultiplier;
        requiredModeMask = mask;
        requirements = source.requirements;
        conditions = source.conditions;
        preChecks = source.preChecks;
        recipeTick = source.recipeTick;
        factoryTick = source.factoryTick;
        jeiCategory = source.jeiCategory;
        callbacks = source.callbacks;
        visibleInJei = source.visibleInJei;
        threadName = source.threadName;
        tooltips = source.tooltips;
        commands = source.commands;
        modeSelections = source.modeSelections;
        smartInterfaces = source.smartInterfaces;
    }

    public RecipeDefinitionIR withModeMask(int mask) {
        return mask == requiredModeMask ? this : new RecipeDefinitionIR(this, mask);
    }

    public CompiledRecipe compile(ResourceTypeRegistry types) {
        CompiledRecipe.Builder builder = new CompiledRecipe.Builder(machineId, id)
                .duration(durationTicks)
                .priority(priority)
                .parallelism(parallelized, multipleParallelism, maxParallelismModifier, recipeMaxParallelism)
                .maxThreads(maxThreads)
                .maintenanceMultiplier(maintenanceMultiplier)
                .modes(requiredModeMask)
                .controls(modeSelections, smartInterfaces)
                .events(recipeTick, factoryTick)
                .jeiCategory(jeiCategory)
                .visibleInJei(visibleInJei)
                .threadName(threadName)
                .tooltips(tooltips)
                .commands(commands)
                .callbacks(callbacks);
        requirements.forEach(builder::add);
        conditions.forEach(builder::when);
        List<PreCheckHook> hooks = preChecks;
        if (!hooks.isEmpty()) {
            builder.preCheck(context -> {
                for (PreCheckHook hook : hooks) {
                    if (context.cancellation() != null) {
                        break;
                    }
                    hook.check(context);
                }
            });
        }
        return builder.build(types::ordinalOf);
    }
}
