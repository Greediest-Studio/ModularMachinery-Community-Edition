package com.shiver.mmceu.api.recipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Script-specific classes are only opaque keys. Dispatch stays on the owning controller thread. */
public final class RecipeCallbacks {
    public static final RecipeCallbacks EMPTY = new RecipeCallbacks(Collections.emptyMap());
    private final Map<Class<?>, List<Consumer<Object>>> handlers;

    private RecipeCallbacks(Map<Class<?>, List<Consumer<Object>>> handlers) { this.handlers = handlers; }

    public boolean handles(Class<?> event) { return handlers.containsKey(event); }

    public void post(Object event, BooleanSupplier cancelled) {
        for (Consumer<Object> handler : handlers.getOrDefault(event.getClass(), Collections.emptyList())) {
            if (cancelled.getAsBoolean()) break;
            handler.accept(event);
        }
    }

    public static final class Builder {
        private final Map<Class<?>, List<Consumer<Object>>> handlers = new HashMap<>();

        public <T> void add(Class<T> type, Consumer<T> handler) {
            handlers.computeIfAbsent(type, key -> new ArrayList<>()).add(event -> handler.accept(type.cast(event)));
        }

        public void addAll(RecipeCallbacks callbacks) {
            callbacks.handlers.forEach((type, entries) ->
                    handlers.computeIfAbsent(type, key -> new ArrayList<>()).addAll(entries));
        }

        public RecipeCallbacks build() {
            if (handlers.isEmpty()) return EMPTY;
            Map<Class<?>, List<Consumer<Object>>> result = new HashMap<>();
            handlers.forEach((type, entries) -> result.put(type, new ArrayList<>(entries)));
            return new RecipeCallbacks(result);
        }
    }
}
