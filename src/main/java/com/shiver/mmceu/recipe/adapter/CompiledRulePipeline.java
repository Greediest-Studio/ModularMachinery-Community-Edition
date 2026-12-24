package com.shiver.mmceu.recipe.adapter;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.AdapterRuleSpec.Replacement;

import java.util.ArrayList;
import java.util.List;

import static com.shiver.mmceu.api.hatch.HatchRole.INPUT;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;

/** Filters inspect original features. Modifiers compose in declaration order, rounding once. */
public final class CompiledRulePipeline {
    private final AdapterBinding binding;
    private final ResourceTypeRegistry types;
    private final AdapterRuleSpec[] removals, changes;

    public CompiledRulePipeline(AdapterBinding binding, ResourceTypeRegistry types) {
        this.binding = binding;
        this.types = types;
        removals = binding.rules.stream().filter(r -> r.remove).toArray(AdapterRuleSpec[]::new);
        changes = binding.rules.stream().filter(r -> !r.remove).toArray(AdapterRuleSpec[]::new);
    }

    /** Returns null for a removed row, before allocating a view or applying any modifiers. */
    public CompiledRecipe apply(SharedRecipePrototype p) {
        for (AdapterRuleSpec r : removals) if (r.matches(p)) return null;
        Modifiers mods = new Modifiers();
        mods.apply(binding.global);
        for (AdapterRuleSpec r : changes) if (r.matches(p)) mods.apply(r);
        CompiledRecipe.Builder out = new CompiledRecipe.Builder(binding.machine, p.adaptedId)
                .duration(Math.max(1, Math.toIntExact(scale(p.baseDuration, mods.duration))))
                .priority(mods.priority).modes(mods.modes).jeiCategory(mods.category);
        for (int i = 0; i < p.size(); i++) {
            RecipeRequirement<?, ?, ?> r = mods.rewrite(p.get(i));
            if (r != null) out.add(r);
        }
        if (mods.extra != null) for (RecipeRequirement<?, ?, ?> r : mods.extra) out.add(r);
        return out.build(types::ordinalOf);
    }

    private static long scale(long amount, double factor) {
        if (factor == 1) return amount;
        double result = amount * factor;
        if (!Double.isFinite(result) || result >= 0x1p63) throw new ArithmeticException("Adapter amount overflow");
        return Math.round(result);
    }

    private static final class Modifiers {
        double input = 1, output = 1, duration = 1, energy = 1;
        int priority, modes = ~0;
        String category = "";
        List<Replacement> replace;
        List<RecipeRequirement<?, ?, ?>> extra;

        void apply(AdapterRuleSpec r) {
            input *= r.input;
            output *= r.output;
            duration *= r.duration;
            energy *= r.energy;
            if (r.priority != null) priority = r.priority;
            if (r.modes != null) modes = r.modes;
            if (r.category != null) category = r.category;
            if (!r.replacements.isEmpty()) {
                if (replace == null) replace = new ArrayList<>();
                replace.addAll(r.replacements);
            }
            if (!r.additions.isEmpty()) {
                if (extra == null) extra = new ArrayList<>();
                extra.addAll(r.additions);
            }
        }

        RecipeRequirement<?, ?, ?> rewrite(RecipeRequirement<?, ?, ?> r) {
            double factor = r.stack instanceof EnergyRequirementStack ? energy : r.io == INPUT ? input : output;
            if (replace != null && (r.stack instanceof ItemRequirementStack || r.stack instanceof FluidRequirementStack)) {
                for (Replacement change : replace) if (r.io == change.role) r = replace(r, change);
            }
            if (factor == 1) return r;
            if (!(r.stack instanceof RecipeStack)) throw new IllegalArgumentException("Cannot scale " + r.type.id());
            RecipeStack<?> stack = (RecipeStack<?>) r.stack;
            long count = scale(stack.amount(), factor);
            if (count == stack.amount()) return r;
            return count == 0 ? null : resize(r, count);
        }
    }

    @SuppressWarnings("unchecked")
    private static <K, S, H> RecipeRequirement<K, S, H> resize(RecipeRequirement<K, S, H> r, long amount) {
        S stack = ((RecipeStack<S>) r.stack).withAmount(amount);
        return new RecipeRequirement<>(r.type, r.io, stack, r.perTick, r.chance, r.selectorTag, r.indexable, r.zeroable);
    }

    private static RecipeRequirement<?, ?, ?> replace(RecipeRequirement<?, ?, ?> r, Replacement change) {
        RecipeStack<?> stack = (RecipeStack<?>) r.stack;
        if (stack instanceof ItemRequirementStack) {
            List<ItemRequirementStack> choices = ((ItemRequirementStack) stack).alternatives();
            if (!choices.isEmpty()) {
                List<ItemRequirementStack> copy = null;
                for (int i = 0; i < choices.size(); i++) {
                    if (!change.from.matches(choices.get(i))) continue;
                    if (!(change.to instanceof ItemRequirementStack))
                        throw new IllegalArgumentException("Cannot mix fluid and item choices");
                    if (copy == null) copy = new ArrayList<>(choices);
                    copy.set(i, (ItemRequirementStack) change.to.withAmount(stack.amount()));
                }
                if (copy == null) return r;
                return new RecipeRequirement<>(ITEM, r.io, new ItemRequirementStack(copy, stack.amount()),
                        r.perTick, r.chance, r.selectorTag, r.indexable, r.zeroable);
            }
        }
        if (!change.from.matches(stack)) return r;
        Object result = change.to.withAmount(stack.amount());
        return result instanceof ItemRequirementStack
                ? new RecipeRequirement<>(ITEM, r.io, (ItemRequirementStack) result, r.perTick, r.chance,
                        r.selectorTag, r.indexable, r.zeroable)
                : new RecipeRequirement<>(FLUID, r.io, (FluidRequirementStack) result, r.perTick, r.chance,
                        r.selectorTag, r.indexable, r.zeroable);
    }
}
