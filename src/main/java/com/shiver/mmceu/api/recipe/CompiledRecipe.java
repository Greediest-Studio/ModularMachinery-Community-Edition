package com.shiver.mmceu.api.recipe;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.resource.ResourceType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

public final class CompiledRecipe {
    public final java.util.Map<String, Integer> modeSelections;
    public final List<SmartInterfaceRequirement> smartInterfaces;
    public final ResourceLocation id, machineId;
    public final String jeiCategory, threadName;
    public final boolean visibleInJei;
    public final List<String> tooltips;
    public final RecipeCommandContainer commands;
    public final int durationTicks, priority, maxParallel, requiredModeMask, requiredInputResourceMask;
    public final boolean parallelized;
    public final int multipleParallelism, maxParallelismModifier, recipeMaxParallelism, maxThreads;
    public final float maintenanceMultiplier;
    public final boolean hasPerTickRequirement,
            hasTriggerRequirement,
            hasRecipeOrFactoryTickEvent,
            recipeTick,
            factoryTick;
    public final boolean hasAdvancedInputs;
    public final boolean hasPreCheckMutator, hasZeroableInput, hasOverlappingInputs;
    public final RecipeCallbacks callbacks;
    public final PreCheckHook preCheck;
    private final RecipeCondition[] conditions;
    private final Consumer<NBTTagCompound> initializer;

    public NBTTagCompound initialData() {
        if (initializer == null) return null;
        NBTTagCompound data = new NBTTagCompound();
        initializer.accept(data);
        return data;
    }

    public static final class Bucket {
        public final int ordinal;
        public final ResourceType<?, ?, ?> type;
        private final RecipeRequirement<?, ?, ?>[] entries;

        private Bucket(int ordinal, RecipeRequirement<?, ?, ?> line) {
            this.ordinal = ordinal;
            type = line.type;
            entries = new RecipeRequirement<?, ?, ?>[] {line};
        }

        private Bucket(int ordinal, List<RecipeRequirement<?, ?, ?>> list) {
            this.ordinal = ordinal;
            type = list.get(0).type;
            list.sort(Comparator.<RecipeRequirement<?, ?, ?>>comparingInt(r -> r.selectorTag.isEmpty() ? 1 : 0)
                    .thenComparingInt(r -> -r.specificity()));
            entries = list.toArray(new RecipeRequirement<?, ?, ?>[0]);
        }

        private Bucket(Bucket source, java.util.function.UnaryOperator<RecipeRequirement<?, ?, ?>> transform) {
            ordinal = source.ordinal;
            type = source.type;
            entries = source.entries.clone();
            for (int i = 0; i < entries.length; i++) {
                RecipeRequirement<?, ?, ?> changed = transform.apply(entries[i]);
                if (changed.type != type || changed.io != entries[i].io || changed.perTick != entries[i].perTick) {
                    throw new IllegalArgumentException("Changed bucket identity");
                }
                entries[i] = changed;
            }
        }

        public int size() {
            return entries.length;
        }

        public RecipeRequirement<?, ?, ?> get(int index) {
            return entries[index];
        }
    }

    private final Bucket[] inputs, outputs;

    public int calculateEffectiveMaxParallelism(int machineParallel) {
        if (!parallelized) {
            return 1;
        }
        long limit = (long) machineParallel * multipleParallelism + maxParallelismModifier;
        return (int) Math.max(1L, Math.min(recipeMaxParallelism, limit));
    }

    public int inputCount() {
        return inputs.length;
    }

    public int outputCount() {
        return outputs.length;
    }

    public Bucket input(int index) {
        return inputs[index];
    }

    public Bucket output(int index) {
        return outputs[index];
    }

    public List<RecipeCondition> conditions() {
        return java.util.Collections.unmodifiableList(java.util.Arrays.asList(conditions));
    }

    public boolean conditional() {
        return conditions.length != 0;
    }

    public int conditionCount() {
        return conditions.length;
    }

    public RecipeCondition condition(int index) {
        return conditions[index];
    }

    public String failure(ConditionContext context) {
        for (RecipeCondition condition : conditions) {
            if (!condition.test(context)) {
                return condition.failureKey();
            }
        }
        return null;
    }

    public CompiledRecipe(CompiledRecipe base, java.util.function.UnaryOperator<RecipeRequirement<?, ?, ?>> transform) {
        id = base.id;
        machineId = base.machineId;
        jeiCategory = base.jeiCategory;
        threadName = base.threadName;
        visibleInJei = base.visibleInJei;
        tooltips = base.tooltips;
        commands = base.commands;
        durationTicks = base.durationTicks;
        priority = base.priority;
        parallelized = base.parallelized;
        multipleParallelism = base.multipleParallelism;
        maxParallelismModifier = base.maxParallelismModifier;
        recipeMaxParallelism = base.recipeMaxParallelism;
        maxThreads = base.maxThreads;
        maintenanceMultiplier = base.maintenanceMultiplier;
        maxParallel = base.maxParallel;
        requiredModeMask = base.requiredModeMask;
        modeSelections = base.modeSelections;
        smartInterfaces = base.smartInterfaces;
        callbacks = base.callbacks;
        initializer = base.initializer;
        preCheck = base.preCheck;
        hasPreCheckMutator = base.hasPreCheckMutator;
        recipeTick = base.recipeTick;
        factoryTick = base.factoryTick;
        hasRecipeOrFactoryTickEvent = base.hasRecipeOrFactoryTickEvent;
        conditions = base.conditions;
        hasPerTickRequirement = base.hasPerTickRequirement;
        hasTriggerRequirement = base.hasTriggerRequirement;
        hasZeroableInput = base.hasZeroableInput;
        hasOverlappingInputs = base.hasOverlappingInputs;
        hasAdvancedInputs = base.hasAdvancedInputs;
        requiredInputResourceMask = base.requiredInputResourceMask;
        inputs = new Bucket[base.inputCount()];
        outputs = new Bucket[base.outputCount()];
        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = new Bucket(base.input(i), transform);
        }
        for (int i = 0; i < outputs.length; i++) {
            outputs[i] = new Bucket(base.output(i), transform);
        }
    }

    private CompiledRecipe(Builder b, ToIntFunction<ResourceType<?, ?, ?>> ordinal) {
        id = b.id;
        machineId = b.machine;
        jeiCategory = b.jeiCategory;
        threadName = b.threadName;
        visibleInJei = b.visibleInJei;
        tooltips = b.tooltips.isEmpty()
                ? java.util.Collections.emptyList()
                : java.util.Collections.unmodifiableList(new ArrayList<>(b.tooltips));
        commands = b.commands;
        durationTicks = b.duration;
        priority = b.priority;
        parallelized = b.parallelized;
        multipleParallelism = b.multipleParallelism;
        maxParallelismModifier = b.maxParallelismModifier;
        recipeMaxParallelism = b.cap;
        maxParallel = parallelized ? recipeMaxParallelism : 1;
        maxThreads = b.maxThreads;
        maintenanceMultiplier = b.maintenanceMultiplier;
        requiredModeMask = b.modes;
        modeSelections = b.modeSelections.isEmpty()
                ? java.util.Collections.emptyMap()
                : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(b.modeSelections));
        smartInterfaces = b.smartInterfaces.isEmpty()
                ? java.util.Collections.emptyList()
                : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(b.smartInterfaces));
        callbacks = b.callbacks;
        initializer = b.initializer;
        preCheck = b.hook;
        hasPreCheckMutator = preCheck != null;
        recipeTick = b.recipeTick;
        factoryTick = b.factoryTick;
        hasRecipeOrFactoryTickEvent = recipeTick || factoryTick;
        conditions = b.conditions.toArray(new RecipeCondition[0]);
        inputs = group(b.lines, HatchRole.INPUT, ordinal);
        outputs = group(b.lines, HatchRole.OUTPUT, ordinal);
        boolean tick = false, trigger = false, zero = false, overlap = false;
        boolean advanced = false;
        int mask = 0;
        for (Bucket bucket : inputs) {
            overlap |= bucket.size() > 1;
            for (RecipeRequirement<?, ?, ?> line : bucket.entries) {
                advanced |= line.advanced();
                if (line.optional()) {
                    continue;
                }
                if (line.isTriggered()) {
                    continue;
                }
                zero |= line.zeroable || !line.indexable;
                if (!line.zeroable) {
                    mask |= 1 << bucket.ordinal;
                }
            }
        }
        for (RecipeRequirement<?, ?, ?> line : b.lines) {
            tick |= line.perTick;
            trigger |= line.isTriggered();
        }
        hasPerTickRequirement = tick;
        hasTriggerRequirement = trigger;
        hasAdvancedInputs = advanced;
        hasZeroableInput = zero;
        hasOverlappingInputs = overlap;
        requiredInputResourceMask = mask;
    }

    private static Bucket[] group(
            List<RecipeRequirement<?, ?, ?>> all, HatchRole role, ToIntFunction<ResourceType<?, ?, ?>> ordinal) {
        int mask = 0;
        for (int i = 0; i < all.size(); i++) {
            RecipeRequirement<?, ?, ?> line = all.get(i);
            if (line.io != role) {
                continue;
            }
            int index = ordinal.applyAsInt(line.type);
            if (index < 0 || index >= 32) {
                throw new IllegalArgumentException("Unregistered resource " + line.type.id());
            }
            if ((mask & (1 << index)) != 0) {
                return mergeGroups(all, role, ordinal);
            }
            mask |= 1 << index;
        }
        Bucket[] result = new Bucket[Integer.bitCount(mask)];
        for (int i = 0; i < all.size(); i++) {
            RecipeRequirement<?, ?, ?> line = all.get(i);
            if (line.io != role) {
                continue;
            }
            int index = ordinal.applyAsInt(line.type);
            result[Integer.bitCount(mask & ((1 << index) - 1))] = new Bucket(index, line);
        }
        return result;
    }

    private static Bucket[] mergeGroups(
            List<RecipeRequirement<?, ?, ?>> all, HatchRole role, ToIntFunction<ResourceType<?, ?, ?>> ordinal) {
        java.util.SortedMap<Integer, List<RecipeRequirement<?, ?, ?>>> groups = new java.util.TreeMap<>();
        next:
        for (RecipeRequirement<?, ?, ?> line : all) {
            if (line.io != role) {
                continue;
            }
            int index = ordinal.applyAsInt(line.type);
            if (index < 0 || index >= 32) {
                throw new IllegalArgumentException("Unregistered resource " + line.type.id());
            }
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

    /** Start a derived recipe with its own identity and no resource lines. */
    public Builder derive(ResourceLocation machine, ResourceLocation recipeId) {
        Builder builder = new Builder(machine, recipeId)
                .priority(priority)
                .duration(durationTicks)
                .parallelism(parallelized, multipleParallelism, maxParallelismModifier, recipeMaxParallelism)
                .maxThreads(maxThreads)
                .maintenanceMultiplier(maintenanceMultiplier)
                .events(recipeTick, factoryTick)
                .modes(requiredModeMask)
                .controls(modeSelections, smartInterfaces)
                .jeiCategory(jeiCategory)
                .visibleInJei(visibleInJei)
                .threadName(threadName)
                .tooltips(tooltips)
                .commands(commands)
                .preCheck(preCheck)
                .initialData(initializer)
                .callbacks(callbacks);
        java.util.Collections.addAll(builder.conditions, conditions);
        return builder;
    }

    public Builder toBuilder() {
        Builder builder = derive(machineId, id);
        for (Bucket bucket : inputs) java.util.Collections.addAll(builder.lines, bucket.entries);
        for (Bucket bucket : outputs) java.util.Collections.addAll(builder.lines, bucket.entries);
        return builder;
    }

    public CompiledRecipe withAdditional(
            List<RecipeRequirement<?, ?, ?>> extra, ToIntFunction<ResourceType<?, ?, ?>> ordinal) {
        Builder builder = toBuilder();
        extra.forEach(builder::add);
        return builder.build(ordinal);
    }

    public static final class Builder {
        private final ResourceLocation id, machine;
        private String jeiCategory = "", threadName = "";
        private boolean visibleInJei = true;
        private final List<String> tooltips = new ArrayList<>();
        private RecipeCommandContainer commands = RecipeCommandContainer.EMPTY;
        private final List<RecipeRequirement<?, ?, ?>> lines = new ArrayList<>();
        private final List<RecipeCondition> conditions = new ArrayList<>();
        private java.util.Map<String, Integer> modeSelections = java.util.Collections.emptyMap();
        private List<SmartInterfaceRequirement> smartInterfaces = java.util.Collections.emptyList();
        private int duration = 1, priority, cap = Integer.MAX_VALUE, modes = ~0;
        private boolean parallelized = true;
        private int multipleParallelism = 1, maxParallelismModifier, maxThreads = Integer.MAX_VALUE;
        private boolean recipeTick, factoryTick;
        private RecipeCallbacks callbacks = RecipeCallbacks.EMPTY;
        private PreCheckHook hook;
        private Consumer<NBTTagCompound> initializer;

        public Builder initialData(Consumer<NBTTagCompound> value) {
            initializer = value;
            return this;
        }

        public Builder(ResourceLocation machine, ResourceLocation id) {
            this.machine = Objects.requireNonNull(machine);
            this.id = Objects.requireNonNull(id);
        }

        public Builder duration(int ticks) {
            duration = ticks;
            return this;
        }

        public Builder priority(int value) {
            priority = value;
            return this;
        }

        public Builder jeiCategory(String value) {
            jeiCategory = Objects.requireNonNull(value);
            return this;
        }

        public Builder visibleInJei(boolean value) {
            visibleInJei = value;
            return this;
        }

        public Builder threadName(String value) {
            threadName = value == null ? "" : value.trim();
            return this;
        }

        public Builder tooltips(List<String> values) {
            tooltips.clear();
            if (values != null) {
                for (String s : values) {
                    if (s != null) {
                        tooltips.add(s);
                    }
                }
            }
            return this;
        }

        public Builder commands(RecipeCommandContainer value) {
            commands = value == null ? RecipeCommandContainer.EMPTY : value;
            return this;
        }

        public Builder parallelism(boolean enabled, int multiple, int bonus, int limit) {
            parallelized = enabled;
            multipleParallelism = Math.max(1, multiple);
            maxParallelismModifier = bonus;
            return parallel(limit);
        }

        private float maintenanceMultiplier = 1;

        public Builder maintenanceMultiplier(float value) {
            if (!Float.isFinite(value) || value < 0.0f) {
                throw new IllegalArgumentException("Invalid maintenance multiplier");
            }
            maintenanceMultiplier = value;
            return this;
        }

        public Builder maxThreads(int value) {
            maxThreads = value;
            return this;
        }

        public Builder parallel(int value) {
            cap = value;
            return this;
        }

        public Builder controls(java.util.Map<String, Integer> modes, List<SmartInterfaceRequirement> interfaces) {
            modeSelections = modes;
            smartInterfaces = interfaces;
            return this;
        }

        public Builder modes(int mask) {
            modes = mask;
            return this;
        }

        public Builder events(boolean recipe, boolean factory) {
            recipeTick = recipe;
            factoryTick = factory;
            return this;
        }

        public Builder add(RecipeRequirement<?, ?, ?> line) {
            lines.add(Objects.requireNonNull(line));
            return this;
        }

        public Builder when(RecipeCondition c) {
            conditions.add(Objects.requireNonNull(c));
            return this;
        }

        public Builder callbacks(RecipeCallbacks value) {
            callbacks = Objects.requireNonNull(value);
            return this;
        }

        public Builder preCheck(PreCheckHook value) {
            hook = value;
            return this;
        }

        public CompiledRecipe build(ToIntFunction<ResourceType<?, ?, ?>> ordinal) {
            if (duration < 1 || cap < 1) {
                throw new IllegalArgumentException("Invalid duration or parallelism");
            }
            return new CompiledRecipe(this, ordinal);
        }
    }
}
