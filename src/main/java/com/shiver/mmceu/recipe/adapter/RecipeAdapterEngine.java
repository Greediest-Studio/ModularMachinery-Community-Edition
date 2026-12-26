package com.shiver.mmceu.recipe.adapter;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.ResourceLocation;

public final class RecipeAdapterEngine {
    private final ResourceTypeRegistry types;
    private final AdapterRegistry sources;
    private final Map<RecipeSource<?>, List<SharedRecipePrototype>> cache = new IdentityHashMap<>();

    public RecipeAdapterEngine(ResourceTypeRegistry types, AdapterRegistry sources) {
        this.types = types;
        this.sources = sources;
    }

    public synchronized void beginReload() {
        cache.clear();
        copyBatches.clear();
    }

    private final java.util.concurrent.ConcurrentMap<ResourceLocation, java.util.concurrent.atomic.AtomicInteger>
            copyBatches = new java.util.concurrent.ConcurrentHashMap<>();

    public synchronized List<SharedRecipePrototype> prototypes(ResourceLocation id) {
        RecipeSource<?> source = sources.get(id);
        return cache.computeIfAbsent(source, RecipeAdapterEngine::extract);
    }

    private static <R> List<SharedRecipePrototype> extract(RecipeSource<R> source) {
        List<SharedRecipePrototype> result = new ArrayList<>();
        ResourceLocation id = NamespaceAliases.normalize(source.id());
        int row = 0;
        for (R raw : source.rawRecipes()) {
            SharedRecipePrototype.Builder out = new SharedRecipePrototype.Builder(id, row);
            source.extract(raw, out);
            SharedRecipePrototype p = out.freeze();
            if (p != null) {
                result.add(p);
                row++;
            }
        }
        return Collections.unmodifiableList(result);
    }

    public List<SharedRecipePrototype> prototypesFromMachine(
            ResourceLocation sourceMachineId, CompiledRecipeBook sourceBook) {
        ResourceLocation normalized = NamespaceAliases.normalize(sourceMachineId);
        List<SharedRecipePrototype> result = new ArrayList<>(sourceBook.size());
        for (int row = 0; row < sourceBook.size(); row++) {
            CompiledRecipe recipe = sourceBook.at(row);
            SharedRecipePrototype.Builder out = new SharedRecipePrototype.Builder(normalized, row)
                    .sourceRecipe(recipe)
                    .recipeId(recipe.id)
                    .sourceMod(normalized.getNamespace())
                    .duration(recipe.durationTicks);
            SharedRecipePrototype p = out.freeze();
            if (p != null) {
                result.add(p);
            }
        }
        return Collections.unmodifiableList(result);
    }

    public List<CompiledRecipe> adapt(AdapterBinding binding) {
        return adapt(binding, prototypes(binding.source));
    }

    public List<CompiledRecipe> adapt(AdapterBinding binding, List<SharedRecipePrototype> rows) {
        int copyIndex = rows.isEmpty() || rows.get(0).sourceRecipe == null
                ? 0
                : copyBatches
                        .computeIfAbsent(binding.source, ignored -> new java.util.concurrent.atomic.AtomicInteger())
                        .getAndIncrement();
        return adapt(binding, rows, copyIndex);
    }

    public List<CompiledRecipe> adapt(AdapterBinding binding, List<SharedRecipePrototype> rows, int copyIndex) {
        CompiledRulePipeline pipeline = new CompiledRulePipeline(binding, types);
        List<CompiledRecipe> result = new ArrayList<>(rows.size());
        for (SharedRecipePrototype p : rows) {
            CompiledRecipe recipe = pipeline.apply(p, copyIndex);
            if (recipe != null) {
                result.add(recipe);
            }
        }
        return result;
    }

    public synchronized Map<ResourceLocation, CompiledRecipeBook> compile(
            Collection<AdapterBinding> bindings, Collection<CompiledRecipe> existing) {
        Map<ResourceLocation, List<CompiledRecipe>> recipes = new LinkedHashMap<>();
        for (CompiledRecipe recipe : existing) {
            recipes.computeIfAbsent(recipe.machineId, k -> new ArrayList<>()).add(recipe);
        }
        for (AdapterBinding b : bindings) {
            recipes.computeIfAbsent(b.machine, k -> new ArrayList<>()).addAll(adapt(b));
        }
        Map<ResourceLocation, CompiledRecipeBook> books = new LinkedHashMap<>();
        recipes.forEach((id, list) -> books.put(id, new CompiledRecipeBook(types, id, list)));
        return Collections.unmodifiableMap(books);
    }
}
