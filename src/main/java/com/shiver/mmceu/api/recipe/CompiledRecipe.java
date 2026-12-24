package com.shiver.mmceu.api.recipe;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.resource.ResourceType;
import net.minecraft.util.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.ToIntFunction;

public final class CompiledRecipe {
    public final ResourceLocation id, machineId;
    public final String jeiCategory;
    public final int durationTicks, priority, maxParallel, requiredModeMask, requiredInputResourceMask;
    public final boolean hasPerTickRequirement, hasRecipeOrFactoryTickEvent, recipeTick, factoryTick;
    public final boolean hasPreCheckMutator, hasZeroableInput, hasOverlappingInputs;
    public final PreCheckHook preCheck;
    private final RecipeCondition[] conditions;

    public static final class Bucket {
        public final int ordinal;
        public final ResourceType<?, ?, ?> type;
        private final RecipeRequirement<?, ?, ?>[] entries;

        private Bucket(int ordinal, RecipeRequirement<?, ?, ?> line) {
            this.ordinal = ordinal;
            type = line.type;
            entries = new RecipeRequirement<?, ?, ?>[]{line};
        }

        private Bucket(int ordinal, List<RecipeRequirement<?, ?, ?>> list) {
            this.ordinal = ordinal;
            type = list.get(0).type;
            // Restricted selectors and exact matches spend first. Preserve order within each class.
            list.sort(Comparator.<RecipeRequirement<?, ?, ?>>comparingInt(r -> r.selectorTag.isEmpty() ? 1 : 0)
                    .thenComparingInt(r -> -r.specificity()));
            entries = list.toArray(new RecipeRequirement<?, ?, ?>[0]);
        }

        public int size() { return entries.length; }
        public RecipeRequirement<?, ?, ?> get(int index) { return entries[index]; }
    }

    private final Bucket[] inputs, outputs;
    public int inputCount() { return inputs.length; }
    public int outputCount() { return outputs.length; }
    public Bucket input(int index) { return inputs[index]; }
    public Bucket output(int index) { return outputs[index]; }
    public boolean conditional() { return conditions.length != 0; }
    public String failure(ConditionContext context) {
        for (RecipeCondition condition : conditions) if (!condition.test(context)) return condition.failureKey();
        return null;
    }

    private CompiledRecipe(Builder b, ToIntFunction<ResourceType<?, ?, ?>> ordinal) {
        id = b.id;
        machineId = b.machine;
        jeiCategory = b.jeiCategory;
        durationTicks = b.duration;
        priority = b.priority;
        maxParallel = b.cap;
        requiredModeMask = b.modes;
        preCheck = b.hook;
        hasPreCheckMutator = preCheck != null;
        recipeTick = b.recipeTick;
        factoryTick = b.factoryTick;
        hasRecipeOrFactoryTickEvent = recipeTick || factoryTick;
        conditions = b.conditions.toArray(new RecipeCondition[0]);
        inputs = group(b.lines, HatchRole.INPUT, ordinal);
        outputs = group(b.lines, HatchRole.OUTPUT, ordinal);
        boolean tick = false, zero = false, overlap = false;
        int mask = 0;
        for (Bucket bucket : inputs) {
            overlap |= bucket.size() > 1;
            for (RecipeRequirement<?, ?, ?> line : bucket.entries) {
                zero |= line.zeroable || !line.indexable;
                if (!line.zeroable) mask |= 1 << bucket.ordinal;
            }
        }
        for (RecipeRequirement<?, ?, ?> line : b.lines) tick |= line.perTick;
        hasPerTickRequirement = tick;
        hasZeroableInput = zero;
        hasOverlappingInputs = overlap;
        requiredInputResourceMask = mask;
    }

    private static Bucket[] group(List<RecipeRequirement<?, ?, ?>> all, HatchRole role,
                                  ToIntFunction<ResourceType<?, ?, ?>> ordinal) {
        // The common table row has one line per resource. Bypass maps, lists and sorting in this case.
        int mask = 0;
        for (int i = 0; i < all.size(); i++) {
            RecipeRequirement<?, ?, ?> line = all.get(i);
            if (line.io != role) continue;
            int index = ordinal.applyAsInt(line.type);
            if (index < 0 || index >= 32) throw new IllegalArgumentException("Unregistered resource " + line.type.id());
            if ((mask & (1 << index)) != 0) return mergeGroups(all, role, ordinal);
            mask |= 1 << index;
        }
        Bucket[] result = new Bucket[Integer.bitCount(mask)];
        for (int i = 0; i < all.size(); i++) {
            RecipeRequirement<?, ?, ?> line = all.get(i);
            if (line.io != role) continue;
            int index = ordinal.applyAsInt(line.type);
            result[Integer.bitCount(mask & ((1 << index) - 1))] = new Bucket(index, line);
        }
        return result;
    }

    private static Bucket[] mergeGroups(List<RecipeRequirement<?, ?, ?>> all, HatchRole role,
                                        ToIntFunction<ResourceType<?, ?, ?>> ordinal) {
        java.util.SortedMap<Integer, List<RecipeRequirement<?, ?, ?>>> groups = new java.util.TreeMap<>();
        next: for (RecipeRequirement<?, ?, ?> line : all) {
            if (line.io != role) continue;
            int index = ordinal.applyAsInt(line.type);
            if (index < 0 || index >= 32) throw new IllegalArgumentException("Unregistered resource " + line.type.id());
            List<RecipeRequirement<?, ?, ?>> bucket = groups.computeIfAbsent(index, ignored -> new ArrayList<>());
            for (int i = 0; i < bucket.size(); i++) {
                RecipeRequirement<?, ?, ?> merged = bucket.get(i).merge(line);
                if (merged != null) {
                    bucket.set(i, merged);
                    continue next;
                }
            }
            bucket.add(line);
        }
        List<Bucket> result = new ArrayList<>();
        groups.forEach((index, lines) -> result.add(new Bucket(index, lines)));
        return result.toArray(new Bucket[0]);
    }

    public static final class Builder {
        private final ResourceLocation id, machine;
        private String jeiCategory = "";
        private final List<RecipeRequirement<?, ?, ?>> lines = new ArrayList<>();
        private final List<RecipeCondition> conditions = new ArrayList<>();
        private int duration = 1, priority, cap = Integer.MAX_VALUE, modes = ~0;
        private boolean recipeTick, factoryTick;
        private PreCheckHook hook;

        public Builder(ResourceLocation machine, ResourceLocation id) {
            this.machine = Objects.requireNonNull(machine);
            this.id = Objects.requireNonNull(id);
        }
        public Builder duration(int ticks) { duration = ticks; return this; }
        public Builder priority(int value) { priority = value; return this; }
        public Builder jeiCategory(String value) { jeiCategory = Objects.requireNonNull(value); return this; }
        public Builder parallel(int value) { cap = value; return this; }
        public Builder modes(int mask) { modes = mask; return this; }
        public Builder events(boolean recipe, boolean factory) { recipeTick = recipe; factoryTick = factory; return this; }
        public Builder add(RecipeRequirement<?, ?, ?> line) { lines.add(Objects.requireNonNull(line)); return this; }
        public Builder when(RecipeCondition c) { conditions.add(Objects.requireNonNull(c)); return this; }
        public Builder preCheck(PreCheckHook value) { hook = value; return this; }
        public CompiledRecipe build(ToIntFunction<ResourceType<?, ?, ?>> ordinal) {
            if (duration < 1 || cap < 1) throw new IllegalArgumentException("Invalid duration or parallelism");
            return new CompiledRecipe(this, ordinal);
        }
    }
}
