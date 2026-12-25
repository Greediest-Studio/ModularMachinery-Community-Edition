package com.shiver.mmceu.api.recipe;

import com.shiver.mmceu.api.machine.MachineHandle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.item.ItemStack;

public final class RecipeCallbacks {
    @FunctionalInterface
    public interface DynamicOutput {
        List<ItemStack> produce(MachineHandle machine);
    }

    public static final RecipeCallbacks EMPTY = new RecipeCallbacks(Collections.emptyMap(), Collections.emptyList());
    public final List<DynamicOutput> dynamicOutputs;
    private final Map<Class<?>, List<Consumer<Object>>> handlers;

    private RecipeCallbacks(Map<Class<?>, List<Consumer<Object>>> handlers, List<DynamicOutput> dynamic) {
        this.handlers = handlers;
        dynamicOutputs = Collections.unmodifiableList(new ArrayList<>(dynamic));
    }

    public boolean handles(Class<?> event) {
        return handlers.containsKey(event);
    }

    public void post(Object event, BooleanSupplier cancelled) {
        for (Consumer<Object> handler : handlers.getOrDefault(event.getClass(), Collections.emptyList())) {
            if (cancelled.getAsBoolean()) {
                break;
            }
            handler.accept(event);
        }
    }

    public static final class Builder {
        private final Map<Class<?>, List<Consumer<Object>>> handlers = new HashMap<>();

        private final List<DynamicOutput> dynamic = new ArrayList<>();

        public void dynamicOutput(DynamicOutput output) {
            dynamic.add(output);
        }

        public <T> void add(Class<T> type, Consumer<T> handler) {
            handlers.computeIfAbsent(type, key -> new ArrayList<>()).add(event -> handler.accept(type.cast(event)));
        }

        public void addAll(RecipeCallbacks callbacks) {
            dynamic.addAll(callbacks.dynamicOutputs);
            callbacks.handlers.forEach((type, entries) ->
                    handlers.computeIfAbsent(type, key -> new ArrayList<>()).addAll(entries));
        }

        public RecipeCallbacks build() {
            if (handlers.isEmpty() && dynamic.isEmpty()) {
                return EMPTY;
            }
            Map<Class<?>, List<Consumer<Object>>> result = new HashMap<>();
            handlers.forEach((type, entries) -> result.put(type, new ArrayList<>(entries)));
            return new RecipeCallbacks(result, dynamic);
        }
    }
}
