package com.shiver.mmceu.core.registry;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.adapter.RecipeAdapterEngine;
import com.shiver.mmceu.recipe.loader.*;
import com.shiver.mmceu.structure.MachineDefinition;
import net.minecraft.util.ResourceLocation;

import java.util.*;
import java.util.concurrent.*;

/** Each invocation owns its source cache and workers. Only completed values enter the snapshot. */
public final class RegistrySnapshotCompiler {
    private final ResourceTypeRegistry types;
    private final AdapterRegistry adapters;
    private final int workers;

    public RegistrySnapshotCompiler(ResourceTypeRegistry types, AdapterRegistry adapters, int workers) {
        if (workers < 1) throw new IllegalArgumentException("Invalid worker count");
        this.types = types;
        this.adapters = adapters;
        this.workers = workers;
    }

    private static final class Plan {
        final MachineDefinitionIR machine;
        final List<RecipeDefinitionIR> recipes = new ArrayList<>();
        final List<AdapterBindingIR> bindings = new ArrayList<>();
        final LoadReport.Builder report = new LoadReport.Builder();
        CompletableFuture<MachineDefinition> structure;
        CompletableFuture<CompiledRecipeBook> book;
        Plan(MachineDefinitionIR ir) { machine = ir; }
    }

    public RegistrySnapshot compile(DefinitionIRBundle bundle) {
        long start = System.nanoTime();
        LoadReport.Builder report = new LoadReport.Builder();
        report.add(bundle.report);
        Map<ResourceLocation, Plan> plans = validate(bundle, report);
        // Resolve factories first. Some introduce an additional resource type when first used.
        Map<ResourceLocation, String> failures = new HashMap<>();
        for (AdapterBindingIR b : bundle.adapters) {
            if (!plans.containsKey(b.machineId) || !adapters.ids().contains(b.sourceId) || failures.containsKey(b.sourceId)) continue;
            try { adapters.get(b.sourceId); }
            catch (RuntimeException | LinkageError e) { failures.put(b.sourceId, e.toString()); }
        }
        ResourceTypeRegistry frozen = types.frozenCopy();
        if (frozen.size() > 32) report.error("resources", "$", "Resource mask capacity exceeded");
        RecipeAdapterEngine engine = new RecipeAdapterEngine(frozen, adapters);
        // Freeze optional mod sources before parallel mapping. A failing source is read only once.
        for (AdapterBindingIR b : bundle.adapters) {
            Plan plan = plans.get(b.machineId);
            if (plan == null || !adapters.ids().contains(b.sourceId)) continue;
            if (!failures.containsKey(b.sourceId)) {
                try { engine.prototypes(b.sourceId); }
                catch (RuntimeException | LinkageError e) { failures.put(b.sourceId, e.toString()); }
            }
            if (failures.containsKey(b.sourceId)) report.error(b.sourceLocation, "$.adapter", failures.get(b.sourceId));
            else plan.bindings.add(b);
        }

        Map<ResourceLocation, MachineDefinition> machines = new LinkedHashMap<>();
        Map<ResourceLocation, CompiledRecipeBook> books = new LinkedHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        try {
            for (Plan plan : plans.values()) {
                MachineDefinitionIR m = plan.machine;
                plan.structure = MachineDefinition.compileAsync(m.meta, m.blueprint, m.behavior, m.visual, pool);
                plan.book = CompletableFuture.supplyAsync(() -> compileBook(plan, engine, frozen), pool);
            }
            for (Plan plan : plans.values()) {
                MachineDefinitionIR m = plan.machine;
                try { machines.put(m.meta.id, plan.structure.join()); }
                catch (CompletionException e) { report.error(m.sourceLocation, "$.parts", e.getCause().toString()); }
                try { books.put(m.meta.id, plan.book.join()); }
                catch (CompletionException e) { report.error(m.sourceLocation, "$", e.getCause().toString()); }
                report.add(plan.report.build());
            }
        } finally { pool.shutdown(); }
        return new RegistrySnapshot(machines, books, report.build(), System.nanoTime() - start);
    }

    private Map<ResourceLocation, Plan> validate(DefinitionIRBundle bundle, LoadReport.Builder report) {
        Map<ResourceLocation, Plan> plans = new LinkedHashMap<>();
        for (MachineDefinitionIR m : bundle.machines) {
            if (m.meta.modes.size() > 32 || new HashSet<>(m.meta.modes).size() != m.meta.modes.size())
                report.error(m.sourceLocation, "$.modes", "Invalid mode list");
            Plan previous = plans.putIfAbsent(m.meta.id, new Plan(m));
            if (previous != null) report.error(m.sourceLocation, "$.registryname",
                    "Duplicate machine " + m.meta.id + " first defined in " + previous.machine.sourceLocation);
        }
        Map<ResourceLocation, String> ids = new HashMap<>();
        for (RecipeDefinitionIR r : bundle.recipes) {
            Plan plan = plans.get(r.machineId);
            String first = ids.putIfAbsent(r.id, r.sourceLocation);
            if (first != null) report.error(r.sourceLocation, "$.registryName", "Duplicate recipe " + r.id + " first defined in " + first);
            if (plan == null) report.error(r.sourceLocation, "$.machine", "Unknown machine " + r.machineId);
            if (r.durationTicks < 1) report.error(r.sourceLocation, "$.recipeTime", "Expected positive duration");
            if (r.maxParallel < 1) report.error(r.sourceLocation, "$.maxParallel", "Expected positive parallel limit");
            if (r.requiredModeMask == 0) report.error(r.sourceLocation, "$.modes", "No permitted mode");
            if (plan != null && first == null && r.durationTicks > 0 && r.maxParallel > 0 && r.requiredModeMask != 0)
                plan.recipes.add(r);
        }
        for (AdapterBindingIR b : bundle.adapters) {
            if (!plans.containsKey(b.machineId)) report.error(b.sourceLocation, "$.machine", "Unknown machine " + b.machineId);
            if (!adapters.ids().contains(b.sourceId)) report.error(b.sourceLocation, "$.adapter", "Unknown adapter " + b.sourceId);
        }
        return plans;
    }

    private static CompiledRecipeBook compileBook(Plan plan, RecipeAdapterEngine engine, ResourceTypeRegistry types) {
        Map<ResourceLocation, CompiledRecipe> all = new LinkedHashMap<>();
        for (RecipeDefinitionIR recipe : plan.recipes) {
            try { all.put(recipe.id, recipe.compile(types)); }
            catch (RuntimeException e) { plan.report.error(recipe.sourceLocation, "$.requirements", e.toString()); }
        }
        for (AdapterBindingIR b : plan.bindings) {
            try {
                for (CompiledRecipe recipe : engine.adapt(b.binding)) {
                    if (all.putIfAbsent(recipe.id, recipe) != null)
                        plan.report.error(b.sourceLocation, "$.adapter", "Duplicate adapted recipe " + recipe.id);
                }
            } catch (RuntimeException | LinkageError e) { plan.report.error(b.sourceLocation, "$.adapter", e.toString()); }
        }
        return new CompiledRecipeBook(types, plan.machine.meta.id, all.values());
    }
}
