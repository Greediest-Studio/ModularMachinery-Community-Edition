package com.shiver.mmceu.recipe.adapter;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeCallbacks;
import com.shiver.mmceu.api.recipe.PreCheckHook;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.SharedRecipePrototype.Key;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static com.shiver.mmceu.api.hatch.HatchRole.*;

/** Conditions are conjunctive. Ranges are inclusive and energy is the total cost of one run. */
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
    final Integer priority, modes;
    final String category;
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
        if (remove && unconditional()) throw new IllegalArgumentException("Removal needs a filter");
        input = b.input;
        output = b.output;
        duration = b.duration;
        energy = b.energy;
        priority = b.priority;
        modes = b.modes;
        category = b.category;
        replacements = freeze(b.replacements);
        additions = freeze(b.additions);
    }

    private static <T> List<T> freeze(List<T> list) {
        return Collections.unmodifiableList(new ArrayList<>(list));
    }

    boolean unconditional() { return filters.isEmpty() && patterns.isEmpty(); }

    boolean matches(SharedRecipePrototype p) {
        if ((p.features & required) != required) return false;
        for (int i = 0; i < filters.size(); i++) if (!filters.get(i).test(p)) return false;
        for (int i = 0; i < patterns.size(); i++) if (!patterns.get(i).matcher(p.idText).matches()) return false;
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
            if (role == OUTPUT && to instanceof ItemRequirementStack && !((ItemRequirementStack) to).isExact())
                throw new IllegalArgumentException("Item outputs must be concrete");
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
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid modifier");
            this.value = value;
            this.multiply = multiply;
            this.chance = chance;
        }

        double apply(double base) { return multiply ? base * value : base + value; }
    }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private RecipeCallbacks callbacks = RecipeCallbacks.EMPTY;
        private List<PreCheckHook> checks = Collections.emptyList();
        private List<RecipeCondition> conditions = Collections.emptyList();
        private boolean recipeTick, factoryTick;

        public Builder behavior(RecipeCallbacks callbacks, List<PreCheckHook> checks, List<RecipeCondition> conditions,
                                boolean recipeTick, boolean factoryTick) {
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
        private Integer priority, modes;
        private String category;

        private Builder has(HatchRole role, RecipeStack<?> stack) {
            Key key = Key.of(stack);
            required |= key.bit(role);
            filters.add(p -> p.contains(role, key));
            return this;
        }

        private static FluidRequirementStack fluid(FluidStack f) {
            return new FluidRequirementStack(f.getFluid(), f.tag, f.amount);
        }

        public Builder forInput(RecipeStack<?> s) { return has(INPUT, s); }
        public Builder forInput(ItemStack s) { return forInput(TabularMachineSource.item(s, 1)); }
        public Builder forInput(FluidStack s) { return forInput(fluid(s)); }
        public Builder forInput(String ore) { return forInput(new ItemRequirementStack(ore, 1)); }
        public Builder forOutput(RecipeStack<?> s) { return has(OUTPUT, s); }
        public Builder forOutput(ItemStack s) { return forOutput(TabularMachineSource.item(s, 1)); }
        public Builder forOutput(FluidStack s) { return forOutput(fluid(s)); }
        public Builder forOutput(String ore) { return forOutput(new ItemRequirementStack(ore, 1)); }
        public Builder forMod(String mod) {
            Objects.requireNonNull(mod);
            filters.add(p -> mod.equals(p.sourceModId));
            return this;
        }
        public Builder forRecipeIdRegex(String regex) { patterns.add(Pattern.compile(regex)); return this; }

        private Builder range(long min, long max, Predicate<SharedRecipePrototype> filter) {
            if (min < 0 || max < min) throw new IllegalArgumentException("Invalid interval");
            filters.add(filter);
            return this;
        }
        public Builder forInputItemTypes(int count) { return forInputItemTypes(count, count); }
        public Builder forOutputItemTypes(int count) { return forOutputItemTypes(count, count); }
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
            if (!Double.isFinite(f) || f < 0) throw new IllegalArgumentException("Invalid factor");
            return f;
        }
        public Builder scaleInput(double f) { input = factor(input * f); return this; }
        public Builder scaleOutput(double f) { output = factor(output * f); return this; }
        public Builder scaleDuration(double f) { duration = factor(duration * f); return this; }
        public Builder scaleEnergy(double f) { energy = factor(energy * f); return this; }
        public Builder replaceInput(RecipeStack<?> from, RecipeStack<?> to) {
            replacements.add(new Replacement(INPUT, from, to));
            return this;
        }
        public Builder replaceOutput(RecipeStack<?> from, RecipeStack<?> to) {
            replacements.add(new Replacement(OUTPUT, from, to));
            return this;
        }
        public Builder add(RecipeRequirement<?, ?, ?> r) { additions.add(Objects.requireNonNull(r)); return this; }
        public Builder priority(int value) { priority = value; return this; }
        public Builder modeMask(int mask) { modes = mask; return this; }
        public Builder jeiCategory(String value) { category = Objects.requireNonNull(value); return this; }
        public Builder remove() { remove = true; return this; }
        public AdapterRuleSpec build() { return new AdapterRuleSpec(this); }
    }
}
