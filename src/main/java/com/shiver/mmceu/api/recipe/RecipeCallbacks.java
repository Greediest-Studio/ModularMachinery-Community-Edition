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

    public boolean handlesStart(Class<?> event) {
        return handlesPhase(event, true);
    }

    public boolean handlesEnd(Class<?> event) {
        return handlesPhase(event, false);
    }

    private boolean handlesPhase(Class<?> event, boolean start) {
        List<Consumer<Object>> entries = handlers.get(event);
        if (entries == null) return false;
        for (int i = 0; i < entries.size(); i++) {
            if (!(entries.get(i) instanceof PhaseHandler h) || h.start == start) return true;
        }
        return false;
    }

    // Keep the phase on the consumer so adapter composition preserves it in addAll.
    private static final class PhaseHandler implements Consumer<Object> {
        final boolean start;
        final Consumer<Object> delegate;

        PhaseHandler(boolean start, Consumer<Object> delegate) {
            this.start = start;
            this.delegate = delegate;
        }

        @Override
        public void accept(Object event) {
            delegate.accept(event);
        }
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

        /** Phase-specific wrappers still filter the event when mixed with generic listeners. */
        public <T> void addPhase(Class<T> type, boolean start, Consumer<T> handler) {
            handlers.computeIfAbsent(type, key -> new ArrayList<>())
                    .add(new PhaseHandler(start, event -> handler.accept(type.cast(event))));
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
