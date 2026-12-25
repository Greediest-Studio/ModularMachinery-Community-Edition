package com.shiver.mmceu.recipe.adapter;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeCallbacks;
import com.shiver.mmceu.api.recipe.PreCheckHook;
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
        CompiledRecipe.Builder out = new CompiledRecipe.Builder(binding.machine, p.adaptedId);
        Modifiers mods = new Modifiers(out);
        CompiledRecipe inherited = p.sourceRecipe;
        if (inherited != null) {
            mods.priority = inherited.priority;
            mods.modes = inherited.requiredModeMask;
            mods.category = inherited.jeiCategory;
            mods.recipeTick = inherited.recipeTick;
            mods.factoryTick = inherited.factoryTick;
            if (inherited.callbacks != RecipeCallbacks.EMPTY) {
                mods.callbacks = new RecipeCallbacks.Builder();
                mods.callbacks.addAll(inherited.callbacks);
            }
            if (inherited.preCheck != null) {
                mods.checks = new ArrayList<>();
                mods.checks.add(inherited.preCheck);
            }
            for (int c = 0; c < inherited.conditionCount(); c++) out.when(inherited.condition(c));
            out.parallel(inherited.maxParallel)
                    .visibleInJei(inherited.visibleInJei)
                    .threadName(inherited.threadName)
                    .tooltips(inherited.tooltips)
                    .commands(inherited.commands);
        }
        mods.apply(binding.global);
        for (AdapterRuleSpec r : changes) if (r.matches(p)) mods.apply(r);
        if (mods.callbacks != null) out.callbacks(mods.callbacks.build());
        if (mods.checks != null) {
            List<PreCheckHook> hooks = mods.checks;
            out.preCheck(context -> {
                for (PreCheckHook hook : hooks) {
                    if (context.cancellation() != null) break;
                    hook.check(context);
                }
            });
        }
        out.events(mods.recipeTick, mods.factoryTick).duration(Math.max(1, mods.duration(p.baseDuration)))
                .priority(mods.priority).modes(mods.modes).jeiCategory(mods.category);
        for (int i = 0; i < p.size(); i++) {
            RecipeRequirement<?, ?, ?> r = mods.rewrite(p.get(i));
            if (r != null) out.add(r);
        }
        if (mods.extra != null) for (RecipeRequirement<?, ?, ?> r : mods.extra) out.add(r);
        return out.build(types::ordinalOf);
    }

    private static final class Modifiers {
        double input = 1, output = 1, duration = 1, energy = 1;
        int priority, modes = ~0;
        String category = "";
        final CompiledRecipe.Builder out;
        RecipeCallbacks.Builder callbacks;
        List<PreCheckHook> checks;
        boolean recipeTick, factoryTick;

        Modifiers(CompiledRecipe.Builder out) { this.out = out; }

        List<AdapterRuleSpec.Adjustment> adjustments;
        List<Replacement> replace;
        List<RecipeRequirement<?, ?, ?>> extra;

        int duration(int base) {
            double result = base * duration;
            if (adjustments != null) for (AdapterRuleSpec.Adjustment a : adjustments) {
                if ("mmceu".equals(a.type.getNamespace()) && "duration".equals(a.type.getPath()) && !a.chance)
                    result = a.apply(result);
            }
            if (!Double.isFinite(result)) throw new ArithmeticException("Invalid duration");
            return Math.toIntExact(Math.round(result));
        }

        void apply(AdapterRuleSpec r) {
            if (r.callbacks != RecipeCallbacks.EMPTY) {
                if (callbacks == null) callbacks = new RecipeCallbacks.Builder();
                callbacks.addAll(r.callbacks);
            }
            if (!r.checks.isEmpty()) {
                if (checks == null) checks = new ArrayList<>();
                checks.addAll(r.checks);
            }
            if (!r.conditions.isEmpty()) r.conditions.forEach(out::when);
            recipeTick |= r.recipeTick;
            factoryTick |= r.factoryTick;
            if (!r.adjustments.isEmpty()) {
                if (adjustments == null) adjustments = new ArrayList<>();
                adjustments.addAll(r.adjustments);
            }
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
            if (factor == 1 && adjustments == null) return r;
            if (!(r.stack instanceof RecipeStack)) throw new IllegalArgumentException("Cannot scale " + r.type.id());
            RecipeStack<?> stack = (RecipeStack<?>) r.stack;
            double amount = stack.amount() * factor;
            double chance = r.chance;
            if (adjustments != null) for (AdapterRuleSpec.Adjustment a : adjustments) {
                if (a.role != r.io || !a.type.equals(r.type.id())) continue;
                if (a.chance) chance = a.apply(chance);
                else amount = a.apply(amount);
            }
            if (!Double.isFinite(amount) || amount >= 0x1p63) throw new ArithmeticException("Adapter amount overflow");
            long count = Math.round(amount);
            if (count == stack.amount() && chance == r.chance) return r;
            return count <= 0 ? null : resize(r, count, (float) Math.max(0, Math.min(1, chance)));
        }
    }

    @SuppressWarnings("unchecked")
    private static <K, S, H> RecipeRequirement<K, S, H> resize(RecipeRequirement<K, S, H> r, long amount, float chance) {
        S stack = ((RecipeStack<S>) r.stack).withAmount(amount);
        return new RecipeRequirement<>(r.type, r.io, stack, r.perTick, chance, r.selectorTag, r.indexable, r.zeroable);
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
