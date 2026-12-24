package com.shiver.mmceu.recipe.adapter;

import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import net.minecraft.util.ResourceLocation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/** One lazy entry per source ID. Registration never touches the raw recipe table. */
public final class AdapterRegistry {
    private final Map<ResourceLocation, Entry> entries = new LinkedHashMap<>();

    public void register(RecipeSource<?> source) { register(source.id(), () -> source); }

    public void register(ResourceLocation id, Supplier<? extends RecipeSource<?>> factory) {
        ResourceLocation key = NamespaceAliases.normalize(id);
        if (entries.putIfAbsent(key, new Entry(key, Objects.requireNonNull(factory))) != null)
            throw new IllegalArgumentException("Duplicate adapter " + id);
    }

    private Entry entry(ResourceLocation id) {
        Entry result = entries.get(NamespaceAliases.normalize(id));
        if (result == null) throw new IllegalArgumentException("Unknown adapter " + id);
        return result;
    }

    public Set<ResourceLocation> ids() { return Collections.unmodifiableSet(entries.keySet()); }
    public RecipeSource<?> get(String id) { return get(NamespaceAliases.parse(id)); }
    public RecipeSource<?> get(ResourceLocation id) { return entry(id).get(); }

    private static final class Entry {
        final ResourceLocation id;
        private final Supplier<? extends RecipeSource<?>> factory;
        private RecipeSource<?> source;

        Entry(ResourceLocation id, Supplier<? extends RecipeSource<?>> factory) {
            this.id = id;
            this.factory = factory;
        }
        synchronized RecipeSource<?> get() {
            if (source == null) {
                RecipeSource<?> created = factory.get();
                if (!id.equals(NamespaceAliases.normalize(created.id())))
                    throw new IllegalStateException("Adapter id mismatch for " + id);
                source = created;
            }
            return source;
        }
    }
}
