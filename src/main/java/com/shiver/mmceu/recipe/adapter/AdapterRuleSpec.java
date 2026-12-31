package com.shiver.mmceu.recipe.adapter;

import static com.shiver.mmceu.api.hatch.HatchRole.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.PreCheckHook;
import com.shiver.mmceu.api.recipe.RecipeCallbacks;
import com.shiver.mmceu.api.recipe.RecipeCommandContainer;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.recipe.SmartInterfaceRequirement;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.SharedRecipePrototype.Key;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidStack;

public final class AdapterRuleSpec {
    private final int required;
    private final List<Predicate<SharedRecipePrototype>> filters;
    private final List<Pattern> patterns;
    final RecipeCallbacks callbacks;
    final List<PreCheckHook> checks;
    final List<RecipeCondition> conditions;
    final boolean recipeTick, factoryTick;
    final List<Adjustment> adjustments;
    final boolean remove;
    final double input, output, duration, energy;
    public final java.util.Map<String, Integer> modeSelections;
    public final List<SmartInterfaceRequirement> smartInterfaces;
    final Integer priority, modes;
    final String category, threadName;
    final Boolean parallelized, visibleInJei;
    final Float maintenanceMultiplier;
    final Integer multipleParallelism, maxParallelismModifier, recipeMaxParallelism, maxThreads;
    final List<String> tooltips;
    final RecipeCommandContainer commands;
    final List<Replacement> replacements;
    final List<RecipeRequirement<?, ?, ?>> additions;

    private AdapterRuleSpec(Builder b) {
        required = b.required;
        filters = freeze(b.filters);
        patterns = freeze(b.patterns);
        callbacks = b.callbacks;
        checks = freeze(b.checks);
        conditions = freeze(b.conditions);
        recipeTick = b.recipeTick;
        factoryTick = b.factoryTick;
        adjustments = freeze(b.adjustments);
        remove = b.remove;
        if (remove && unconditional()) {
            throw new IllegalArgumentException("Removal needs a filter");
        }
        input = b.input;
        output = b.output;
        duration = b.duration;
        energy = b.energy;
        priority = b.priority;
        modes = b.modes;
        modeSelections = b.modeSelections.isEmpty()
                ? java.util.Collections.emptyMap()
                : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(b.modeSelections));
        smartInterfaces = b.smartInterfaces.isEmpty()
                ? java.util.Collections.emptyList()
                : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(b.smartInterfaces));
        category = b.category;
        threadName = b.threadName;
        parallelized = b.parallelized;
        visibleInJei = b.visibleInJei;
        multipleParallelism = b.multipleParallelism;
        maxParallelismModifier = b.maxParallelismModifier;
        recipeMaxParallelism = b.recipeMaxParallelism;
        maxThreads = b.maxThreads;
        maintenanceMultiplier = b.maintenanceMultiplier;
        tooltips = freeze(b.tooltips);
        commands = b.commands;
        replacements = freeze(b.replacements);
        additions = freeze(b.additions);
    }

    private static <T> List<T> freeze(List<T> list) {
        return Collections.unmodifiableList(new ArrayList<>(list));
    }

    boolean unconditional() {
        return filters.isEmpty() && patterns.isEmpty();
    }

    boolean matches(SharedRecipePrototype p) {
        if ((p.features & required) != required) {
            return false;
        }
        for (int i = 0; i < filters.size(); i++) {
            if (!filters.get(i).test(p)) {
                return false;
            }
        }
        for (int i = 0; i < patterns.size(); i++) {
            if (!patterns.get(i).matcher(p.idText).matches()) {
                return false;
            }
        }
        return true;
    }

    static final class Replacement {
        final HatchRole role;
        final Key from;
        final RecipeStack<?> to;

        Replacement(HatchRole role, RecipeStack<?> from, RecipeStack<?> to) {
            this.role = role;
            this.from = Key.of(from);
            Key.of(to);
            if (role == OUTPUT && to instanceof ItemRequirementStack && !((ItemRequirementStack) to).isExact()) {
                throw new IllegalArgumentException("Item outputs must be concrete");
            }
            this.to = to;
        }
    }

    static final class Adjustment {
        final ResourceLocation type;
        final HatchRole role;
        final float value;
        final boolean multiply, chance;

        Adjustment(ResourceLocation type, boolean input, float value, boolean multiply, boolean chance) {
            this.type = Objects.requireNonNull(type);
            this.role = input ? INPUT : OUTPUT;
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException("Invalid modifier");
            }
            this.value = value;
            this.multiply = multiply;
            this.chance = chance;
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private RecipeCallbacks callbacks = RecipeCallbacks.EMPTY;
        private List<PreCheckHook> checks = Collections.emptyList();
        private List<RecipeCondition> conditions = Collections.emptyList();
        private boolean recipeTick, factoryTick;

        public Builder behavior(
                RecipeCallbacks callbacks,
                List<PreCheckHook> checks,
                List<RecipeCondition> conditions,
                boolean recipeTick,
                boolean factoryTick) {
            this.callbacks = callbacks;
            this.checks = checks;
            this.conditions = conditions;
            this.recipeTick = recipeTick;
            this.factoryTick = factoryTick;
            return this;
        }

        private final List<Adjustment> adjustments = new ArrayList<>();

        public Builder modify(ResourceLocation type, boolean input, float value, boolean multiply, boolean chance) {
            adjustments.add(new Adjustment(type, input, value, multiply, chance));
            return this;
        }

        private int required;
        private final List<Predicate<SharedRecipePrototype>> filters = new ArrayList<>();
        private final List<Pattern> patterns = new ArrayList<>();
        private final List<Replacement> replacements = new ArrayList<>();
        private final List<RecipeRequirement<?, ?, ?>> additions = new ArrayList<>();
        private boolean remove;
        private double input = 1, output = 1, duration = 1, energy = 1;
        private java.util.Map<String, Integer> modeSelections = java.util.Collections.emptyMap();
        private List<SmartInterfaceRequirement> smartInterfaces = java.util.Collections.emptyList();
        private Integer priority, modes;
        private String category, threadName;
        private Boolean parallelized, visibleInJei;
        private Integer multipleParallelism, maxParallelismModifier, recipeMaxParallelism, maxThreads;
        private List<String> tooltips = Collections.emptyList();
        private RecipeCommandContainer commands = RecipeCommandContainer.EMPTY;

        public Builder tooltips(List<String> values) {
            tooltips = values;
            return this;
        }

        public Builder commands(RecipeCommandContainer value) {
            commands = value;
            return this;
        }

        public Builder visibleInJei(boolean value) {
            visibleInJei = value;
            return this;
        }

        public Builder parallelized(boolean value) {
            parallelized = value;
            return this;
        }

        public Builder multipleParallelism(int value) {
            multipleParallelism = Math.max(1, value);
            return this;
        }

        public Builder maxParallelismModifier(int value) {
            maxParallelismModifier = value;
            return this;
        }

        public Builder recipeMaxParallelism(int value) {
            recipeMaxParallelism = value;
            return this;
        }

        public Builder threadName(String value) {
            threadName = value;
            return this;
        }

        private Float maintenanceMultiplier;

        public Builder maintenanceMultiplier(float value) {
            maintenanceMultiplier = value;
            return this;
        }

        public Builder maxThreads(int value) {
            maxThreads = value;
            return this;
        }

        private Builder has(HatchRole role, RecipeStack<?> stack) {
            Key key = Key.of(stack);
            required |= key.bit(role);
            filters.add(p -> p.contains(role, key));
            return this;
        }

        private static FluidRequirementStack fluid(FluidStack f) {
            return new FluidRequirementStack(f.getFluid(), f.tag, f.amount);
        }

        public Builder forInput(RecipeStack<?> s) {
            return has(INPUT, s);
        }

        public Builder forInput(ItemStack s) {
            return forInput(TabularMachineSource.item(s, 1));
        }

        public Builder forInput(FluidStack s) {
            return forInput(fluid(s));
        }

        public Builder forInput(String ore) {
            return forInput(new ItemRequirementStack(ore, 1));
        }

        public Builder forOutput(RecipeStack<?> s) {
            return has(OUTPUT, s);
        }

        public Builder forOutput(ItemStack s) {
            return forOutput(TabularMachineSource.item(s, 1));
        }

        public Builder forOutput(FluidStack s) {
            return forOutput(fluid(s));
        }

        public Builder forOutput(String ore) {
            return forOutput(new ItemRequirementStack(ore, 1));
        }

        public Builder forMod(String mod) {
            Objects.requireNonNull(mod);
            filters.add(p -> mod.equals(p.sourceModId));
            return this;
        }

        public Builder forRecipeIdRegex(String regex) {
            patterns.add(Pattern.compile(regex));
            return this;
        }

        private Builder range(long min, long max, Predicate<SharedRecipePrototype> filter) {
            if (min < 0 || max < min) {
                throw new IllegalArgumentException("Invalid interval");
            }
            filters.add(filter);
            return this;
        }

        public Builder forInputItemTypes(int count) {
            return forInputItemTypes(count, count);
        }

        public Builder forOutputItemTypes(int count) {
            return forOutputItemTypes(count, count);
        }

        public Builder forInputItemTypes(int min, int max) {
            return range(min, max, p -> min <= p.inputItemTypeCount && p.inputItemTypeCount <= max);
        }

        public Builder forOutputItemTypes(int min, int max) {
            return range(min, max, p -> min <= p.outputItemTypeCount && p.outputItemTypeCount <= max);
        }

        public Builder forDurationRange(int min, int max) {
            return range(min, max, p -> min <= p.baseDuration && p.baseDuration <= max);
        }

        public Builder forEnergyRange(long min, long max) {
            return range(min, max, p -> min <= p.baseEnergyTotal && p.baseEnergyTotal <= max);
        }

        private static double factor(double f) {
            if (!Double.isFinite(f) || f < 0) {
                throw new IllegalArgumentException("Invalid factor");
            }
            return f;
        }

        public Builder scaleInput(double f) {
            input = factor(input * f);
            return this;
        }

        public Builder scaleOutput(double f) {
            output = factor(output * f);
            return this;
        }

        public Builder scaleDuration(double f) {
            duration = factor(duration * f);
            return this;
        }

        public Builder scaleEnergy(double f) {
            energy = factor(energy * f);
            return this;
        }

        public Builder replaceInput(RecipeStack<?> from, RecipeStack<?> to) {
            replacements.add(new Replacement(INPUT, from, to));
            return this;
        }

        public Builder replaceOutput(RecipeStack<?> from, RecipeStack<?> to) {
            replacements.add(new Replacement(OUTPUT, from, to));
            return this;
        }

        public Builder add(RecipeRequirement<?, ?, ?> r) {
            additions.add(Objects.requireNonNull(r));
            return this;
        }

        public Builder priority(int value) {
            priority = value;
            return this;
        }

        public Builder controls(java.util.Map<String, Integer> modes, List<SmartInterfaceRequirement> interfaces) {
            modeSelections = modes;
            smartInterfaces = interfaces;
            return this;
        }

        public Builder modeMask(int mask) {
            modes = mask;
            return this;
        }

        public Builder jeiCategory(String value) {
            category = Objects.requireNonNull(value);
            return this;
        }

        public Builder remove() {
            remove = true;
            return this;
        }

        public AdapterRuleSpec build() {
            return new AdapterRuleSpec(this);
        }
    }
}
