package com.shiver.mmceu.recipe.adapter;

import static com.shiver.mmceu.api.hatch.HatchRole.INPUT;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.PreCheckHook;
import com.shiver.mmceu.api.recipe.PrototypeBuilder.ModifierMode;
import com.shiver.mmceu.api.recipe.RecipeCallbacks;
import com.shiver.mmceu.api.recipe.RecipeCommandContainer;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.recipe.SmartInterfaceRequirement;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.AdapterRuleSpec.Replacement;
import java.util.ArrayList;
import java.util.List;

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

    CompiledRecipe apply(SharedRecipePrototype p, int copyIndex) {
        for (AdapterRuleSpec r : removals) {
            if (r.matches(p)) {
                return null;
            }
        }
        CompiledRecipe inherited = p.sourceRecipe;
        CompiledRecipe.Builder out = inherited == null
                ? new CompiledRecipe.Builder(binding.machine, p.adaptedId)
                        .priority(p.priority)
                        .initialData(p.initializer)
                : inherited.derive(
                        binding.machine,
                        new net.minecraft.util.ResourceLocation(
                                "mmceu",
                                p.recipeId.getPath() + ".copy." + binding.machine.getNamespace() + "."
                                        + binding.machine.getPath() + "_" + copyIndex));
        Modifiers mods = new Modifiers(out);
        if (inherited != null) {
            // Accumulate fields that rules can extend instead of replacing.
            mods.controls(inherited.modeSelections, inherited.smartInterfaces);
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
            mods.parallelized = inherited.parallelized;
            mods.multiple = inherited.multipleParallelism;
            mods.bonus = inherited.maxParallelismModifier;
            mods.limit = inherited.recipeMaxParallelism;
            mods.append(inherited.tooltips, inherited.commands);
        }
        if (p.preCheck != null) {
            if (mods.checks == null) {
                mods.checks = new ArrayList<>();
            }
            mods.checks.add(p.preCheck);
            mods.append(p.tooltips, RecipeCommandContainer.EMPTY);
        }
        mods.apply(binding.global);
        for (AdapterRuleSpec r : changes) {
            if (r.matches(p)) {
                mods.apply(r);
            }
        }
        out.parallelism(mods.parallelized, mods.multiple, mods.bonus, mods.limit);
        if (mods.tooltips != null) {
            out.tooltips(mods.tooltips);
        }
        if (mods.commands != null) {
            out.commands(mods.commands.build());
        }
        if (mods.callbacks != null) {
            out.callbacks(mods.callbacks.build());
        }
        if (mods.checks != null) {
            List<PreCheckHook> hooks = mods.checks;
            out.preCheck(context -> {
                for (PreCheckHook hook : hooks) {
                    if (context.cancellation() != null) {
                        break;
                    }
                    hook.check(context);
                }
            });
        }
        if (mods.selections != null) {
            out.controls(mods.selections, mods.interfaces);
        }
        var mode = p.modifierMode;
        boolean strict =
                mode == ModifierMode.REQUIRE_POSITIVE_INPUT || mode == ModifierMode.REQUIRE_POSITIVE_INPUT_AND_OUTPUT;
        int ticks = mods.duration(p.baseDuration, mode);
        if (strict && ticks <= 0) {
            return null;
        }
        out.events(mods.recipeTick, mods.factoryTick).duration(Math.max(1, ticks));
        boolean hasProduct = false;
        for (int i = 0; i < p.size(); i++) {
            RecipeRequirement<?, ?, ?> r =
                    mods.rewrite(p.get(i), out, p.secondary.get(i), p.acceptsModifiers(i), strict);
            // 严格模式下首行原料代表核心或催化剂，若被修改器缩减为空则直接舍弃配方
            if (i == 0 && strict && r == null) {
                return null;
            }
            if (r != null) {
                out.add(r);
                hasProduct |= r.io != INPUT;
            }
        }
        if (mode == ModifierMode.REQUIRE_POSITIVE_INPUT_AND_OUTPUT && !hasProduct) {
            return null;
        }
        if (mods.extra != null) {
            for (RecipeRequirement<?, ?, ?> r : mods.extra) {
                out.add(r);
            }
        }
        return out.build(types::ordinalOf);
    }

    private static final class Modifiers {
        double input = 1, output = 1, duration = 1, energy = 1;
        java.util.Map<String, Integer> selections;
        List<SmartInterfaceRequirement> interfaces;

        void controls(java.util.Map<String, Integer> values, List<SmartInterfaceRequirement> smart) {
            if (values.isEmpty() && smart.isEmpty()) {
                return;
            }
            if (selections == null) {
                selections = new java.util.LinkedHashMap<>();
                interfaces = new ArrayList<>();
            }
            selections.putAll(values);
            interfaces.addAll(smart);
        }

        boolean parallelized = true;
        int multiple = 1, bonus, limit = Integer.MAX_VALUE;
        List<String> tooltips;
        RecipeCommandContainer.Builder commands;

        void append(List<String> tips, RecipeCommandContainer actions) {
            if (!tips.isEmpty()) {
                if (tooltips == null) {
                    tooltips = new ArrayList<>();
                }
                tooltips.addAll(tips);
            }
            if (!actions.isEmpty()) {
                if (commands == null) {
                    commands = new RecipeCommandContainer.Builder();
                }
                commands.addAll(actions);
            }
        }

        final CompiledRecipe.Builder out;
        RecipeCallbacks.Builder callbacks;
        List<PreCheckHook> checks;
        boolean recipeTick, factoryTick;

        Modifiers(CompiledRecipe.Builder out) {
            this.out = out;
        }

        List<AdapterRuleSpec.Adjustment> adjustments;
        List<Replacement> replace;
        List<RecipeRequirement<?, ?, ?>> extra;

        int duration(int base, ModifierMode mode) {
            double add = 0, factor = duration;
            if (adjustments != null) {
                for (AdapterRuleSpec.Adjustment a : adjustments) {
                    if (!"mmceu".equals(a.type.getNamespace())
                            || !"duration".equals(a.type.getPath())
                            || a.chance
                            || mode != ModifierMode.STANDARD && a.role != INPUT) {
                        continue;
                    }
                    if (a.multiply) {
                        factor *= a.value;
                    } else {
                        add += a.value;
                    }
                }
            }
            double result = (base + add) * factor;
            if (!Double.isFinite(result)) {
                throw new ArithmeticException("Invalid duration");
            }
            return mode == ModifierMode.STANDARD
                    ? Math.toIntExact(Math.max(1L, Math.round(result)))
                    : Math.round((float) result);
        }

        void apply(AdapterRuleSpec r) {
            if (r.callbacks != RecipeCallbacks.EMPTY) {
                if (callbacks == null) {
                    callbacks = new RecipeCallbacks.Builder();
                }
                callbacks.addAll(r.callbacks);
            }
            if (!r.checks.isEmpty()) {
                if (checks == null) {
                    checks = new ArrayList<>();
                }
                checks.addAll(r.checks);
            }
            if (!r.conditions.isEmpty()) {
                r.conditions.forEach(out::when);
            }
            recipeTick |= r.recipeTick;
            factoryTick |= r.factoryTick;
            if (!r.adjustments.isEmpty()) {
                if (adjustments == null) {
                    adjustments = new ArrayList<>();
                }
                adjustments.addAll(r.adjustments);
            }
            input *= r.input;
            output *= r.output;
            duration *= r.duration;
            energy *= r.energy;
            if (r.priority != null) {
                out.priority(r.priority);
            }
            if (r.modes != null) {
                out.modes(r.modes);
                if (r.modeSelections.isEmpty() && selections != null) {
                    selections.clear();
                }
            }
            controls(r.modeSelections, r.smartInterfaces);
            if (r.category != null) {
                out.jeiCategory(r.category);
            }
            if (r.parallelized != null) {
                parallelized = r.parallelized;
            }
            if (r.multipleParallelism != null) {
                multiple = r.multipleParallelism;
            }
            if (r.maxParallelismModifier != null) {
                bonus = r.maxParallelismModifier;
            }
            if (r.recipeMaxParallelism != null) {
                limit = r.recipeMaxParallelism;
            }
            if (r.maintenanceMultiplier != null) {
                out.maintenanceMultiplier(r.maintenanceMultiplier);
            }
            if (r.maxThreads != null) {
                out.maxThreads(r.maxThreads);
            }
            if (r.threadName != null) {
                out.threadName(r.threadName);
            }
            if (r.visibleInJei != null) {
                out.visibleInJei(r.visibleInJei);
            }
            append(r.tooltips, r.commands);
            if (!r.replacements.isEmpty()) {
                if (replace == null) {
                    replace = new ArrayList<>();
                }
                replace.addAll(r.replacements);
            }
            if (!r.additions.isEmpty()) {
                if (extra == null) {
                    extra = new ArrayList<>();
                }
                extra.addAll(r.additions);
            }
        }

        RecipeRequirement<?, ?, ?> rewrite(
                RecipeRequirement<?, ?, ?> r,
                CompiledRecipe.Builder out,
                Double secondary,
                boolean acceptsModifiers,
                boolean strict) {
            double factor = r.stack instanceof EnergyRequirementStack ? energy : r.io == INPUT ? input : output;
            if (replace != null
                    && (r.stack instanceof ItemRequirementStack || r.stack instanceof FluidRequirementStack)) {
                for (Replacement change : replace) {
                    if (r.io == change.role) {
                        r = replace(r, change);
                    }
                }
            }
            if (!acceptsModifiers || factor == 1 && adjustments == null && secondary == null) {
                return r;
            }
            if (!(r.stack instanceof RecipeStack)) {
                throw new IllegalArgumentException("Cannot scale " + r.type.id());
            }
            RecipeStack<?> stack = (RecipeStack<?>) r.stack;
            double add = 0, chanceAdd = 0, chanceScale = 1;
            if (adjustments != null) {
                for (AdapterRuleSpec.Adjustment a : adjustments) {
                    if (a.role != r.io || !a.type.equals(r.type.id())) {
                        continue;
                    }
                    if (a.chance) {
                        if (strict) {
                            continue;
                        }
                        if (a.multiply) {
                            chanceScale *= a.value;
                        } else {
                            chanceAdd += a.value;
                        }
                    } else if (a.multiply) {
                        factor *= a.value;
                    } else {
                        add += a.value;
                    }
                }
            }
            if (stack instanceof ItemRequirementStack item && item.spec != null) {
                ItemRequirementStack changed = adjust(item, add, factor, chanceAdd, chanceScale);
                return itemLine(
                        r, changed, item.spec.ingredientArray ? r.chance : chance(r.chance, chanceAdd, chanceScale));
            }
            double amount = (stack.amount() + add) * factor;
            double chance = ((secondary == null ? r.chance : secondary) + chanceAdd) * chanceScale;
            if (!Double.isFinite(amount) || amount >= 0x1p63) {
                throw new ArithmeticException("Adapter amount overflow");
            }
            long count = strict ? Math.round((float) amount) : Math.round(amount);
            if (secondary != null && count > 0 && chance >= 1) {
                if (!Double.isFinite(chance) || chance >= 0x1p63) throw new ArithmeticException("Invalid chance");
                long copies = (long) chance;
                out.add(resize(r, Math.multiplyExact(count, copies), 1));
                chance -= copies;
                if (chance == 0) return null;
            }
            if (count == stack.amount() && chance == r.chance) {
                return r;
            }
            return count <= 0 ? null : resize(r, count, (float) Math.max(0, Math.min(1, chance)));
        }
    }

    private static long scale(long count, double add, double factor) {
        double result = (count + add) * factor;
        if (!Double.isFinite(result) || result >= 0x1p63) {
            throw new ArithmeticException("Adapter amount overflow");
        }
        return Math.max(0, Math.round(result));
    }

    private static float chance(float chance, double add, double factor) {
        return (float) Math.max(0, Math.min(1, (chance + add) * factor));
    }

    private static ItemRequirementStack adjust(
            ItemRequirementStack item, double add, double factor, double chanceAdd, double chanceScale) {
        long count = scale(item.amount(), add, factor);
        ItemRequirementStack result = item.withAmount(count);
        if (item.spec.ingredientArray) {
            List<ItemRequirementStack> choices = new ArrayList<>();
            for (ItemRequirementStack member : item.alternatives()) {
                choices.add(adjust(member, add, factor, chanceAdd, chanceScale));
            }
            result = new ItemRequirementStack(choices, count);
        }
        return result.withSpec(item.spec.adjusted(
                scale(item.minAmount(), add, factor),
                scale(item.maxAmount(), add, factor),
                chance(item.spec.chance, chanceAdd, chanceScale)));
    }

    private static RecipeRequirement<?, ?, ?> itemLine(
            RecipeRequirement<?, ?, ?> r, ItemRequirementStack item, float chance) {
        return r.remap(ITEM, item, chance, false);
    }

    @SuppressWarnings("unchecked")
    private static <K, S, H> RecipeRequirement<K, S, H> resize(
            RecipeRequirement<K, S, H> r, long amount, float chance) {
        S stack = ((RecipeStack<S>) r.stack).withAmount(amount);
        return r.remap(r.type, stack, chance, r.zeroable);
    }

    private static RecipeRequirement<?, ?, ?> replace(RecipeRequirement<?, ?, ?> r, Replacement change) {
        RecipeStack<?> stack = (RecipeStack<?>) r.stack;
        if (stack instanceof ItemRequirementStack) {
            List<ItemRequirementStack> choices = ((ItemRequirementStack) stack).alternatives();
            if (!choices.isEmpty()) {
                List<ItemRequirementStack> copy = null;
                for (int i = 0; i < choices.size(); i++) {
                    if (!change.from.matches(choices.get(i))) {
                        continue;
                    }
                    if (!(change.to instanceof ItemRequirementStack)) {
                        throw new IllegalArgumentException("Cannot mix fluid and item choices");
                    }
                    if (copy == null) {
                        copy = new ArrayList<>(choices);
                    }
                    ItemRequirementStack original = choices.get(i);
                    copy.set(
                            i,
                            ((ItemRequirementStack) change.to.withAmount(original.amount())).withSpec(original.spec));
                }
                if (copy == null) {
                    return r;
                }
                return itemLine(
                        r,
                        new ItemRequirementStack(copy, stack.amount()).withSpec(((ItemRequirementStack) stack).spec),
                        r.chance);
            }
        }
        if (!change.from.matches(stack)) {
            return r;
        }
        Object result = change.to.withAmount(stack.amount());
        return result instanceof ItemRequirementStack
                ? itemLine(
                        r,
                        stack instanceof ItemRequirementStack from
                                ? ((ItemRequirementStack) result).withSpec(from.spec)
                                : (ItemRequirementStack) result,
                        r.chance)
                : new RecipeRequirement<>(
                        FLUID,
                        r.io,
                        (FluidRequirementStack) result,
                        r.perTick,
                        r.chance,
                        r.selectorTag,
                        r.indexable,
                        r.zeroable);
    }
}
