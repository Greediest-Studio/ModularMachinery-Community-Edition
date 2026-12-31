package com.shiver.mmceu.core.registry;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.adapter.RecipeAdapterEngine;
import com.shiver.mmceu.recipe.adapter.SharedRecipePrototype;
import com.shiver.mmceu.recipe.loader.*;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.util.ResourceLocation;

public final class RegistrySnapshotCompiler {
    private final ResourceTypeRegistry types;
    private final AdapterRegistry adapters;
    private final int workers;

    public RegistrySnapshotCompiler(ResourceTypeRegistry types, AdapterRegistry adapters, int workers) {
        if (workers < 1) {
            throw new IllegalArgumentException("Invalid worker count");
        }
        this.types = types;
        this.adapters = adapters;
        this.workers = workers;
    }

    private static final class Plan {
        final MachineDefinitionIR machine;
        final List<RecipeDefinitionIR> recipes = new ArrayList<>();
        final List<AdapterBindingIR> externalBindings = new ArrayList<>();
        final List<Integer> copyIndices = new ArrayList<>();
        final List<AdapterBindingIR> machineBindings = new ArrayList<>();
        final LoadReport.Builder report = new LoadReport.Builder();
        CompletableFuture<MachineDefinition> structure;
        final Map<String, Integer> modeMasks = new HashMap<>();

        Plan(MachineDefinitionIR ir) {
            machine = ir;
            List<String> modes = ir.meta.modes;
            boolean singleGroup = modes.stream()
                            .map(id -> id.substring(0, Math.max(0, id.lastIndexOf('='))))
                            .distinct()
                            .limit(2)
                            .count()
                    == 1;
            for (int i = 0; i < modes.size(); i++) {
                modeMasks.put(modes.get(i), singleGroup && i < 32 ? 1 << i : ~0);
            }
        }

        boolean validateModes(Map<String, Integer> selections, String source, String path, LoadReport.Builder report) {
            boolean valid = true;
            for (Map.Entry<String, Integer> selection : selections.entrySet()) {
                String key = selection.getKey() + "=" + selection.getValue();
                if (!modeMasks.containsKey(key)) {
                    report.error(source, path, "Unknown mode " + key + " for " + machine.meta.id);
                    valid = false;
                }
            }
            return valid;
        }

        void addRecipe(RecipeDefinitionIR recipe, LoadReport.Builder report) {
            if (!validateModes(recipe.modeSelections, recipe.sourceLocation, "$.modes", report)) {
                return;
            }
            int mask = recipe.requiredModeMask;
            for (Map.Entry<String, Integer> selection : recipe.modeSelections.entrySet()) {
                String key = selection.getKey() + "=" + selection.getValue();
                mask = modeMasks.get(key);
            }
            recipes.add(recipe.withModeMask(mask));
        }
    }

    boolean hasAdapter(ResourceLocation id) {
        return adapters.ids().contains(id);
    }

    public RegistrySnapshot compile(DefinitionIRBundle bundle) {
        long start = System.nanoTime();
        LoadReport.Builder report = new LoadReport.Builder();
        report.add(bundle.report);
        Map<ResourceLocation, Plan> plans = validate(bundle, report);
        Map<ResourceLocation, String> failures = new HashMap<>();
        for (AdapterBindingIR b : bundle.adapters) {
            if (!plans.containsKey(b.machineId)
                    || !adapters.ids().contains(b.sourceId)
                    || failures.containsKey(b.sourceId)) {
                continue;
            }
            try {
                adapters.get(b.sourceId);
            } catch (RuntimeException | LinkageError e) {
                failures.put(b.sourceId, e.toString());
            }
        }
        ResourceTypeRegistry frozen = types.frozenCopy();
        if (frozen.size() > 32) {
            report.error("resources", "$", "Resource mask capacity exceeded");
        }
        RecipeAdapterEngine engine = new RecipeAdapterEngine(frozen, adapters);
        Map<ResourceLocation, Integer> copyBatches = new HashMap<>();
        for (AdapterBindingIR b : bundle.adapters) {
            Plan plan = plans.get(b.machineId);
            if (plan == null) {
                continue;
            }
            if (adapters.ids().contains(b.sourceId)) {
                if (!failures.containsKey(b.sourceId)) {
                    try {
                        engine.prototypes(b.sourceId);
                    } catch (RuntimeException | LinkageError e) {
                        failures.put(b.sourceId, e.toString());
                    }
                }
                if (failures.containsKey(b.sourceId)) {
                    report.error(b.sourceLocation, "$.adapter", failures.get(b.sourceId));
                } else {
                    plan.externalBindings.add(b);
                }
            } else if (plans.containsKey(b.sourceId)) {
                if (b.machineId.equals(b.sourceId)) {
                    report.error(
                            b.sourceLocation,
                            "$.adapter",
                            "Cyclic machine adapter: " + b.machineId + " -> " + b.sourceId);
                } else {
                    plan.machineBindings.add(b);
                    plan.copyIndices.add(copyBatches.merge(b.sourceId, 1, Integer::sum) - 1);
                }
            }
        }

        Map<ResourceLocation, Set<ResourceLocation>> deps = new LinkedHashMap<>();
        Map<ResourceLocation, List<ResourceLocation>> dependents = new HashMap<>();
        for (Plan plan : plans.values()) {
            ResourceLocation target = plan.machine.meta.id;
            Set<ResourceLocation> targetDeps = new LinkedHashSet<>();
            for (AdapterBindingIR b : plan.machineBindings) {
                if (targetDeps.add(b.sourceId)) {
                    dependents
                            .computeIfAbsent(b.sourceId, k -> new ArrayList<>())
                            .add(target);
                }
            }
            deps.put(target, targetDeps);
        }
        Map<ResourceLocation, Integer> inDegree = new LinkedHashMap<>();
        List<ResourceLocation> wave = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Set<ResourceLocation>> entry : deps.entrySet()) {
            int deg = entry.getValue().size();
            inDegree.put(entry.getKey(), deg);
            if (deg == 0) {
                wave.add(entry.getKey());
            }
        }

        Map<ResourceLocation, MachineDefinition> machines = new LinkedHashMap<>();
        Map<ResourceLocation, CompiledRecipeBook> books = new LinkedHashMap<>();
        Map<ResourceLocation, List<SharedRecipePrototype>> machinePrototypes = new ConcurrentHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        try {
            for (Plan plan : plans.values()) {
                MachineDefinitionIR m = plan.machine;
                try {
                    plan.structure = MachineDefinition.compileAsync(
                            m.meta, m.blueprint.resolveModifiers(frozen), m.behavior, m.visual, pool);
                } catch (IllegalArgumentException e) {
                    plan.structure = new CompletableFuture<>();
                    plan.structure.completeExceptionally(e);
                }
            }

            Set<ResourceLocation> compiledBooks = new HashSet<>();
            while (!wave.isEmpty()) {
                Map<ResourceLocation, CompletableFuture<Collection<CompiledRecipe>>> futures = new LinkedHashMap<>();
                for (ResourceLocation id : wave) {
                    Plan plan = plans.get(id);
                    futures.put(
                            id,
                            CompletableFuture.supplyAsync(
                                    () -> compileRecipes(plan, engine, frozen, machinePrototypes, true), pool));
                }
                List<ResourceLocation> nextWave = new ArrayList<>();
                for (Map.Entry<ResourceLocation, CompletableFuture<Collection<CompiledRecipe>>> entry :
                        futures.entrySet()) {
                    ResourceLocation id = entry.getKey();
                    Plan plan = plans.get(id);
                    compiledBooks.add(id);
                    try {
                        // Compile and adapt recipes in parallel. Resolve Forge ore memberships and
                        // build the searchable index on the registry thread before publication.
                        CompiledRecipeBook book = new CompiledRecipeBook(
                                frozen, id, entry.getValue().join());
                        books.put(id, book);
                        if (dependents.containsKey(id)) {
                            machinePrototypes.put(id, engine.prototypesFromMachine(id, book));
                        }
                    } catch (RuntimeException | LinkageError e) {
                        Throwable cause = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
                        report.error(plan.machine.sourceLocation, "$", cause.toString());
                    }
                    for (ResourceLocation downstream : dependents.getOrDefault(id, Collections.emptyList())) {
                        int remaining = inDegree.get(downstream) - 1;
                        inDegree.put(downstream, remaining);
                        if (remaining == 0) {
                            nextWave.add(downstream);
                        }
                    }
                }
                wave = nextWave;
            }

            if (compiledBooks.size() < plans.size()) {
                for (Plan plan : plans.values()) {
                    ResourceLocation id = plan.machine.meta.id;
                    if (compiledBooks.contains(id)) {
                        continue;
                    }
                    for (AdapterBindingIR b : plan.machineBindings) {
                        if (!compiledBooks.contains(b.sourceId)) {
                            report.error(
                                    b.sourceLocation,
                                    "$.adapter",
                                    "Cyclic machine adapter dependency: " + b.machineId + " -> " + b.sourceId);
                        }
                    }
                    try {
                        books.put(
                                id,
                                new CompiledRecipeBook(
                                        frozen, id, compileRecipes(plan, engine, frozen, machinePrototypes, false)));
                    } catch (RuntimeException e) {
                        report.error(plan.machine.sourceLocation, "$", e.toString());
                    }
                }
            }

            for (Plan plan : plans.values()) {
                MachineDefinitionIR m = plan.machine;
                try {
                    machines.put(m.meta.id, plan.structure.join());
                } catch (CompletionException e) {
                    report.error(m.sourceLocation, "$.parts", e.getCause().toString());
                }
                report.add(plan.report.build());
            }
        } finally {
            pool.shutdown();
        }
        return new RegistrySnapshot(machines, books, report.build(), System.nanoTime() - start);
    }

    private Map<ResourceLocation, Plan> validate(DefinitionIRBundle bundle, LoadReport.Builder report) {
        Map<ResourceLocation, Plan> plans = new LinkedHashMap<>();
        Map<ResourceLocation, MachineDefinitionIR> definitions = new LinkedHashMap<>();
        for (MachineDefinitionIR m : bundle.machines) {
            MachineDefinitionIR previous = definitions.putIfAbsent(m.meta.id, m);
            if (previous != null) {
                report.error(
                        m.sourceLocation,
                        "$.registryname",
                        "Duplicate machine " + m.meta.id + " first defined in " + previous.sourceLocation);
            }
        }
        for (MachinePatchIR patch : bundle.machinePatches) {
            MachineDefinitionIR target = definitions.get(patch.id);
            if (target == null) {
                report.warning("CT " + patch.id, "$.machine", "Unknown machine " + patch.id);
                continue;
            }
            try {
                definitions.put(patch.id, patch.apply(target, 1));
            } catch (RuntimeException e) {
                report.error("CT " + patch.id, "$.machine", e.toString());
            }
        }
        for (MachineDefinitionIR m : definitions.values()) {
            if (m.meta.modes.size() > 32 && m.meta.modes.stream().anyMatch(id -> !id.contains("="))
                    || new HashSet<>(m.meta.modes).size() != m.meta.modes.size()) {
                report.error(m.sourceLocation, "$.modes", "Invalid mode list");
            }
            plans.put(m.meta.id, new Plan(m));
        }
        Map<ResourceLocation, String> ids = new HashMap<>();
        for (RecipeDefinitionIR r : bundle.recipes) {
            Plan plan = plans.get(r.machineId);
            String first = ids.putIfAbsent(r.id, r.sourceLocation);
            if (first != null) {
                report.error(
                        r.sourceLocation, "$.registryName", "Duplicate recipe " + r.id + " first defined in " + first);
            }
            if (plan == null) {
                report.error(r.sourceLocation, "$.machine", "Unknown machine " + r.machineId);
            }
            if (r.durationTicks < 1) {
                report.error(r.sourceLocation, "$.recipeTime", "Expected positive duration");
            }
            if (r.recipeMaxParallelism < 1) {
                report.error(r.sourceLocation, "$.maxParallel", "Expected positive parallel limit");
            }
            if (r.requiredModeMask == 0) {
                report.error(r.sourceLocation, "$.modes", "No permitted mode");
            }
            if (plan != null
                    && first == null
                    && r.durationTicks > 0
                    && r.recipeMaxParallelism > 0
                    && r.requiredModeMask != 0) {
                plan.addRecipe(r, report);
            }
        }
        for (AdapterBindingIR b : bundle.adapters) {
            Plan target = plans.get(b.machineId);
            if (target == null) {
                report.error(b.sourceLocation, "$.machine", "Unknown machine " + b.machineId);
            } else {
                target.validateModes(b.binding.global.modeSelections, b.sourceLocation, "$.global.modes", report);
                for (int i = 0; i < b.binding.rules.size(); i++) {
                    target.validateModes(
                            b.binding.rules.get(i).modeSelections,
                            b.sourceLocation,
                            "$.rules[" + i + "].modes",
                            report);
                }
            }
            if (!adapters.ids().contains(b.sourceId) && !plans.containsKey(b.sourceId)) {
                report.error(b.sourceLocation, "$.adapter", "Unknown adapter " + b.sourceId);
            }
        }
        return plans;
    }

    private static Collection<CompiledRecipe> compileRecipes(
            Plan plan,
            RecipeAdapterEngine engine,
            ResourceTypeRegistry types,
            Map<ResourceLocation, List<SharedRecipePrototype>> machinePrototypes,
            boolean includeMachineBindings) {
        Map<ResourceLocation, CompiledRecipe> all = new LinkedHashMap<>();
        for (RecipeDefinitionIR recipe : plan.recipes) {
            try {
                all.put(recipe.id, recipe.compile(types));
            } catch (RuntimeException e) {
                plan.report.error(recipe.sourceLocation, "$.requirements", e.toString());
            }
        }
        for (AdapterBindingIR b : plan.externalBindings) {
            try {
                for (CompiledRecipe recipe : engine.adapt(b.binding)) {
                    if (all.putIfAbsent(recipe.id, recipe) != null) {
                        plan.report.error(b.sourceLocation, "$.adapter", "Duplicate adapted recipe " + recipe.id);
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                plan.report.error(b.sourceLocation, "$.adapter", e.toString());
            }
        }
        if (includeMachineBindings) {
            for (int batch = 0; batch < plan.machineBindings.size(); batch++) {
                AdapterBindingIR b = plan.machineBindings.get(batch);
                List<SharedRecipePrototype> rows = machinePrototypes.get(b.sourceId);
                if (rows == null) {
                    continue;
                }
                try {
                    for (CompiledRecipe recipe : engine.adapt(b.binding, rows, plan.copyIndices.get(batch))) {
                        if (all.putIfAbsent(recipe.id, recipe) != null) {
                            plan.report.error(b.sourceLocation, "$.adapter", "Duplicate adapted recipe " + recipe.id);
                        }
                    }
                } catch (RuntimeException | LinkageError e) {
                    plan.report.error(b.sourceLocation, "$.adapter", e.toString());
                }
            }
        }
        return all.values();
    }
}
