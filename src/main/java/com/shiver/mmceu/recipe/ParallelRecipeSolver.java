package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.CompiledRecipe.Bucket;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.resource.CycleResource;
import com.shiver.mmceu.hatch.resource.EnergyLedger;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.EnergyResourceType;
import com.shiver.mmceu.hatch.resource.FluidLedger;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidResourceType;
import com.shiver.mmceu.hatch.resource.ItemLedger;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemResourceType;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.ItemHandlerHelper;

@SuppressWarnings({"rawtypes", "unchecked"})
public final class ParallelRecipeSolver {
    private final ThreadLocal<ResourceLedgerView[]> residuals =
            ThreadLocal.withInitial(() -> new ResourceLedgerView[32]);

    public static final class Match {
        public final CompiledRecipe recipe;
        public final int parallel, parallelLimit, group;
        public final long duration;
        final double durationMultiplier;
        final RecipeInventory.Scope scope;
        final RecipeQuery query;
        final RecipeCheck check;

        Match(
                CompiledRecipe recipe,
                int parallel,
                RecipeInventory.Scope scope,
                RecipeQuery query,
                RecipeCheck check,
                long duration,
                double durationMultiplier) {
            this.recipe = recipe;
            this.parallel = parallel;
            parallelLimit = Math.min(
                    effectiveLimit(recipe, query.modifiers, check, query.cap, query.machineLimit),
                    check == null ? Integer.MAX_VALUE : check.limit);
            this.scope = scope;
            this.group = scope.group;
            this.query = query;
            this.check = check;
            this.duration = duration;
            this.durationMultiplier = durationMultiplier;
        }

        public net.minecraft.nbt.NBTTagCompound recipeData() {
            return check != null && check.data != null ? check.data : recipe.initialData();
        }

        public void recipeData(net.minecraft.nbt.NBTTagCompound data) {
            check.recipeData(data);
        }

        public void fail(String reason) {
            query.reject(recipe, reason, true);
        }

        public RecipeExecution execution() {
            return new RecipeExecution(this);
        }
    }

    static int effectiveLimit(
            CompiledRecipe recipe, ResolvedModifiers modifiers, RecipeCheck check, int base, int ceiling) {
        double raw = (recipe.durationTicks + modifiers.durationAdd + (check == null ? 0 : check.durationAdd))
                * modifiers.duration
                * (check == null ? 1 : check.time);
        if (raw > 0 && raw < 1 && recipe.parallelized) {
            long accelerated = (long) base * (int) (1 / raw);
            return Math.min(ceiling, recipe.calculateEffectiveMaxParallelism((int) Math.min(ceiling, accelerated)));
        }
        return recipe.calculateEffectiveMaxParallelism(base);
    }

    static long duration(CompiledRecipe recipe, ResolvedModifiers modifiers, RecipeCheck check) {
        double ticks = recipe.durationTicks + modifiers.durationAdd + (check == null ? 0 : check.durationAdd);
        double factor = modifiers.duration * (check == null ? 1 : check.time);
        return Math.max(1, Math.round(ticks * factor));
    }

    static double durationMultiplier(CompiledRecipe recipe, long duration) {
        return recipe.hasPerTickRequirement && MMCEUConfig.current.server.enableDurationMultiplier
                ? (double) recipe.durationTicks / duration
                : 1;
    }

    static double tickFactor(RecipeRequirement line, double factor, double tickEnergy) {
        return line.perTick && line.stack instanceof EnergyRequirementStack ? factor * tickEnergy : factor;
    }

    static long amount(RecipeRequirement line, double factor, double durationMultiplier) {
        return amount(line, factor, durationMultiplier, line.amountAdd);
    }

    private static long amount(RecipeRequirement line, double factor, double durationMultiplier, double add) {
        long base = ((RecipeStack) line.stack).amount();
        if (line.perTick && line.stack instanceof EnergyRequirementStack) {
            long unit = Math.max(0L, (long) ((base + add) * factor));
            return (long) (unit * durationMultiplier);
        }
        if (factor == 1 && add == 0) {
            return base;
        }
        return Math.max(0, Math.round((base + add) * factor));
    }

    static double factor(ResolvedModifiers modifiers, RecipeCheck check, int i, boolean input) {
        double base = input ? modifiers.input(i) : modifiers.output(i);
        return base == 0 || check == null ? base : base * check.factor(i, input);
    }

    static Object scaled(RecipeRequirement line, double factor, double durationMultiplier) {
        if (factor <= 0) {
            return null;
        }
        if (!(line.stack instanceof RecipeStack stack)) {
            return line.stack;
        }
        if (stack instanceof com.shiver.mmceu.hatch.resource.ItemRequirementStack item
                && item.advanced()
                && line.io == com.shiver.mmceu.api.hatch.HatchRole.OUTPUT) {
            return ItemProducts.output(line, factor, null, false);
        }
        long count = amount(line, factor, durationMultiplier);
        return count == stack.amount() ? stack : stack.withAmount(count);
    }

    public Match solve(CompiledRecipe recipe, RecipeQuery query) {
        query.failure = null;
        query.inventory.refresh();
        return best(recipe, query, null, 0, 0);
    }

    // Match the initial input probe, including truncation of per-tick energy before duration scaling.
    private static boolean requiresInput(Bucket bucket, ResolvedModifiers modifiers) {
        double factor = modifiers.input(bucket.ordinal);
        if (factor <= 0) return false;
        double add = 0;
        for (int i = 0; i < modifiers.adjustments.size(); i++) {
            var change = modifiers.adjustments.get(i);
            if (change.ordinal == bucket.ordinal) add += change.inputAdd;
        }
        for (int i = 0; i < bucket.size(); i++) {
            var line = bucket.get(i);
            if (line.optional() || line.isTriggered()) continue;
            if (!(line.stack instanceof RecipeStack)) {
                if (!line.zeroable) return true;
                continue;
            }
            if (amount(line, tickFactor(line, factor, modifiers.tickEnergy), 1, line.amountAdd + add) > 0) return true;
        }
        return false;
    }

    Match best(CompiledRecipe recipe, RecipeQuery query, long[][] candidates, int word, long bit) {
        Match best = null;
        RecipeInventory inventory = query.inventory;
        int shared = inventory.sharedInputTypes() & ~query.modifiers.zeroCostInputResourceMask;
        int required = recipe.requiredInputResourceMask & ~query.modifiers.potentiallyFreeInputMask;
        boolean localFirst = false;
        if (shared != 0
                && !recipe.hasAdvancedInputs
                && !recipe.hasPreCheckMutator
                && query.hooks == null
                && query.postCheck == null) {
            // If none of the recipe's inputs can come from a shared bus, the combined
            // scope already is the local solution and can use the worker's estimate.
            for (int i = 0; i < recipe.inputCount(); i++) {
                Bucket bucket = recipe.input(i);
                int mask = 1 << bucket.ordinal;
                boolean needed = (query.modifiers.potentiallyFreeInputMask & mask) != 0
                                || bucket.type instanceof EnergyResourceType
                                || !query.modifiers.adjustments.isEmpty()
                        ? requiresInput(bucket, query.modifiers)
                        : (required & mask) != 0;
                required = needed ? required | mask : required & ~mask;
                if (needed && (shared & mask) != 0) localFirst = true;
            }
        }
        // One candidate mask per group. Keep the global local-before-shared tie break.
        for (int pass = localFirst ? 0 : 1; pass < 2; pass++) {
            boolean local = pass == 0;
            for (int g = 0; g < inventory.scopes.length; g++) {
                if (candidates != null && (candidates[g][word] & bit) == 0) continue;
                // A shared self-cycle port outranks ordinary group-local handlers.
                if (local
                        && (!inventory.scopes[g].cycles.isEmpty()
                                || (required & ~inventory.scopes[g].localInputTypes) != 0)) continue;
                int estimate =
                        local || query.limits == null || candidates == null ? -1 : query.limits.get(g, word, bit);
                RecipeInventory.Scope scope = local ? inventory.localScope(g) : inventory.scopes[g];
                Match result = solve(recipe, query, scope, estimate);
                if (result == null) continue;
                if (result.parallel == result.parallelLimit) {
                    query.failure = null;
                    return result;
                }
                if (best == null || result.parallel > best.parallel) best = result;
            }
        }
        if (best != null) {
            query.failure = null;
        }
        return best;
    }

    private Match solve(CompiledRecipe recipe, RecipeQuery q, RecipeInventory.Scope scope, int estimate) {
        if (recipe.modeSelections.isEmpty()) {
            if ((recipe.requiredModeMask & (1 << q.mode)) == 0) {
                return null;
            }
        } else if (!q.selections.entrySet().containsAll(recipe.modeSelections.entrySet())) {
            return null;
        }
        if (!recipe.threadName.isEmpty() && !recipe.threadName.equals(q.threadName == null ? "" : q.threadName)) {
            return null;
        }
        if (recipe.maxThreads != Integer.MAX_VALUE && q.machine != null) {
            int busy = 0;
            var slots = q.machine.slots();
            for (int i = 0; i < slots.size(); i++) {
                var slot = slots.get(i);
                if (slot.active() && recipe.id.equals(slot.recipeId())) {
                    if (++busy >= recipe.maxThreads) return null;
                }
            }
            if (recipe.maxThreads <= 0) {
                return null;
            }
        }
        RecipeCheck check = null;
        if (recipe.hasAdvancedInputs
                || recipe.hasPreCheckMutator
                || q.hooks != null
                || q.postCheck != null
                || !q.modifiers.adjustments.isEmpty()) {
            check = new RecipeCheck(q, scope);
            if (recipe.preCheck != null) {
                recipe.preCheck.check(check);
            }
            if (q.hooks != null && check.cancellation() == null) {
                q.hooks.check(recipe, check);
            }
            if (check.cancellation() != null) {
                q.reject(recipe, check.cancellation(), false);
                return null;
            }
            check.base = recipe;
            check.refresh();
            scope = check.scope;
            recipe = check.adjusted();
        }
        if (recipe.failure(q.context) != null) {
            return null;
        }
        for (int i = 0; i < recipe.smartInterfaces.size(); i++) {
            var requirement = recipe.smartInterfaces.get(i);
            if (!q.inventory.accepts(scope.group, requirement)) {
                q.rejected = null;
                q.failure = q.smartFailures.getOrDefault(
                        requirement.type, com.shiver.mmceu.api.recipe.SmartInterfaceRequirement.DEFAULT_FAILURE);
                return null;
            }
        }
        if (recipe.hasAdvancedInputs) {
            check.items = AdvancedInputs.create(recipe, check);
            Match selected = measure(recipe, q, scope, check);
            for (AdvancedInputs.Row row : check.items.catalysts()) {
                RecipeCheck candidate = check.copy();
                candidate.apply(row.root.spec.catalystSpec);
                CompiledRecipe changed = candidate.adjusted();
                Match proposed = measure(changed, q, scope, candidate);
                if (proposed == null || selected != null && proposed.parallel < selected.parallel) {
                    continue;
                }
                row.enabled = true;
                Bucket items = changed.input(check.items.bucketIndex);
                if (check.items.fits(
                        items,
                        factor(q.modifiers, candidate, items.ordinal, true),
                        proposed.parallel,
                        null,
                        null,
                        0,
                        null,
                        true)) {
                    selected = proposed;
                    check = candidate;
                } else {
                    row.enabled = false;
                }
            }
            return accepted(q, selected);
        }
        if (check != null && (check.inputsMutated() || check.modifiersMutated())) estimate = -1;
        return accepted(q, measure(recipe, q, scope, check, estimate));
    }

    private Match accepted(RecipeQuery q, Match match) {
        return match != null && (q.postCheck == null || q.postCheck.test(match)) ? match : null;
    }

    private Match measure(CompiledRecipe recipe, RecipeQuery q, RecipeInventory.Scope scope, RecipeCheck check) {
        return measure(recipe, q, scope, check, -1);
    }

    private Match measure(
            CompiledRecipe recipe, RecipeQuery q, RecipeInventory.Scope scope, RecipeCheck check, int estimate) {
        long duration = duration(recipe, q.modifiers, check);
        double rate = durationMultiplier(recipe, duration);
        int cap = estimate < 0
                ? inputs(recipe, q.modifiers, check, scope.balances, q.cap, 1, q.machineLimit)
                : check == null ? estimate : Math.min(estimate, check.limit);
        if (cap == 0) {
            return null;
        }
        for (int i = 0; i < recipe.inputCount() && cap > 0; i++) {
            Bucket b = recipe.input(i);
            if (check != null && check.items != null && i == check.items.bucketIndex) {
                cap = check.items.limit(b, factor(q.modifiers, check, b.ordinal, true), cap);
            } else if (ItemAllocation.required(b)) {
                double multiplier = factor(q.modifiers, check, b.ordinal, true);
                if (multiplier > 0 && !b.get(0).selectorTag.isEmpty()) {
                    cap = ItemAllocation.current()
                            .limit(b, (ItemLedger) scope.balances[b.ordinal], scope, multiplier, cap);
                }
            } else if (!b.get(0).selectorTag.isEmpty()) {
                cap = tagged(
                        b, scope, factor(q.modifiers, check, b.ordinal, true), cap, true, 1, q.modifiers.tickEnergy);
            }
        }
        if (cap <= 0) return null;
        if (!q.ignoreOverflow && mayRecycle(recipe, scope)) {
            Match maximum = new Match(recipe, cap, scope, q, check, duration, rate);
            if (new RecipeExecution(maximum, true).fitsCycle()) return maximum;
            int low = 0, high = cap - 1;
            while (low < high) {
                int p = low + ((high - low + 1) >>> 1);
                Match candidate = new Match(recipe, p, scope, q, check, duration, rate);
                if (new RecipeExecution(candidate, true).fitsCycle()) low = p;
                else high = p - 1;
            }
            cap = low;
        } else if (!q.ignoreOverflow) {
            for (int i = 0; i < recipe.outputCount() && cap > 0; i++) {
                Bucket b = recipe.output(i);
                double factor = factor(q.modifiers, check, b.ordinal, false);
                if (factor <= 0) {
                    continue;
                }
                if (b.size() == 1) {
                    RecipeRequirement line = b.get(0);
                    if (line.ignoreOutputCheck || line.chance == 0 || line.isTriggered()) continue;
                    int available = singleOutput(line, scope, b.ordinal, factor, cap);
                    if (available >= 0) {
                        cap = available;
                        continue;
                    }
                }
                boolean individual = b.type instanceof EnergyResourceType
                        || !b.get(0).selectorTag.isEmpty();
                for (int j = 0; !individual && j < b.size(); j++) {
                    individual = b.get(j).fixedAmount;
                }
                if (individual) {
                    cap = tagged(b, scope, factor, cap, false, 1, 1);
                } else {
                    List<Object> outputs = new ArrayList<>(b.size());
                    for (int j = 0; j < b.size(); j++) {
                        RecipeRequirement line = b.get(j);
                        if (line.chance > 0 && !line.ignoreOutputCheck && !line.isTriggered()) {
                            outputs.add(scaled(line, factor, rate));
                        }
                    }
                    if (!outputs.isEmpty()) {
                        ResourceType type = b.type;
                        cap = type.computeMaxOutputParallel(outputs, cap, scope.handlers(b.ordinal, false, ""));
                    }
                }
            }
        }
        if (cap == 0) {
            return null;
        }
        return new Match(recipe, cap, scope, q, check, duration, rate);
    }

    static boolean mayRecycle(CompiledRecipe recipe, RecipeInventory.Scope scope) {
        if (scope.cycles.isEmpty()) return false;
        for (int i = 0; i < recipe.outputCount(); i++) {
            Bucket out = recipe.output(i);
            if (!(out.type instanceof CycleResource)) continue;
            for (int j = 0; j < recipe.inputCount(); j++) {
                Bucket in = recipe.input(j);
                if (in.ordinal != out.ordinal) continue;
                for (int k = 0; k < in.size(); k++) {
                    RecipeRequirement cost = in.get(k);
                    if (cost.isTriggered() || cost.chance == 0) continue;
                    for (int l = 0; l < out.size(); l++) {
                        RecipeRequirement product = out.get(l);
                        if (product.ignoreOutputCheck || product.isTriggered() || product.chance == 0) continue;
                        if (cost.advanced()
                                || product.advanced()
                                || cost.stack instanceof ItemRequirementStack item
                                        && product.stack instanceof ItemRequirementStack output
                                        && (!item.isExact()
                                                || item.item() == output.item() && item.meta() == output.meta())
                                || cost.stack instanceof FluidRequirementStack fluid
                                        && product.stack instanceof FluidRequirementStack result
                                        && fluid.fluid() == result.fluid()
                                || ((RecipeStack) cost.stack).sameKey((RecipeStack) product.stack)) return true;
                    }
                }
            }
        }
        return false;
    }

    int inputs(
            CompiledRecipe recipe,
            ResolvedModifiers modifiers,
            RecipeCheck check,
            ResourceLedgerView[] balances,
            int limit) {
        return inputs(recipe, modifiers, check, balances, limit, 1, Integer.MAX_VALUE);
    }

    int inputs(
            CompiledRecipe recipe,
            ResolvedModifiers modifiers,
            RecipeCheck check,
            ResourceLedgerView[] balances,
            int limit,
            double rate,
            int ceiling) {
        int cap = effectiveLimit(recipe, modifiers, check, limit, ceiling);
        if (check != null) {
            cap = Math.min(cap, check.limit);
        }
        if (cap <= 0) {
            return 0;
        }
        for (int i = 0; i < recipe.inputCount(); i++) {
            Bucket b = recipe.input(i);
            if (check != null && check.items != null && i == check.items.bucketIndex) {
                continue;
            }
            double multiplier = factor(modifiers, check, b.ordinal, true);
            if (multiplier <= 0) {
                continue;
            }
            ResourceType type = b.type;
            ResourceLedgerView ledger = balances[b.ordinal];
            if (type instanceof EnergyResourceType && ledger instanceof EnergyLedger energy) {
                long available = energy.available(type.id());
                long perParallel = 0;
                for (int j = 0; j < b.size(); j++) {
                    RecipeRequirement line = b.get(j);
                    if (line.isTriggered()) {
                        continue;
                    }
                    long cost = amount(line, tickFactor(line, multiplier, modifiers.tickEnergy), rate);
                    if (line.fixedAmount || line.chance == 0) {
                        if (cost > available) {
                            return 0;
                        }
                        available -= cost;
                    } else {
                        if (cost > Long.MAX_VALUE - perParallel) {
                            return 0;
                        }
                        perParallel += cost;
                    }
                }
                cap = ResourceAmounts.parallel(available, perParallel, cap);
                if (cap == 0) {
                    return 0;
                }
                continue;
            }
            for (int j = 0; j < b.size(); j++) {
                RecipeRequirement line = b.get(j);
                if (line.isTriggered()) {
                    continue;
                }
                Object cost = scaled(line, multiplier, rate);
                // A zero chance prevents consumption. Each parallel still needs its own panel/tool
                // unless the ingredient is explicitly independent of parallelism.
                if (line.fixedAmount || (line.chance == 0 && !(type instanceof ItemResourceType))) {
                    if (type.computeMaxInputParallel(cost, 1, ledger) < 1) {
                        return 0;
                    }
                } else {
                    cap = type.computeMaxInputParallel(cost, cap, ledger);
                }
                if (cap == 0) {
                    return 0;
                }
            }
            if (b.size() == 1) {
                continue;
            }
            if (ItemAllocation.required(b)) {
                cap = ItemAllocation.current().limit(b, (ItemLedger) ledger, null, multiplier, cap);
                if (cap == 0) {
                    return 0;
                }
                continue;
            }
            ResourceLedgerView[] scratch = residuals.get();
            ResourceLedgerView remaining = scratch[b.ordinal];
            if (remaining == null) {
                scratch[b.ordinal] = remaining = type.createLedgerView();
            }
            ledger.copyResidualsTo(remaining);
            if (!fits(b, ledger, remaining, multiplier, cap, rate)) {
                int low = 0, high = cap - 1;
                while (low < high) {
                    int mid = low + ((high - low + 1) >>> 1);
                    if (remaining instanceof ItemLedger items) {
                        items.restoreAmounts((ItemLedger) ledger);
                    } else if (remaining instanceof FluidLedger fluids) {
                        fluids.restoreAmounts((FluidLedger) ledger);
                    } else {
                        ledger.copyResidualsTo(remaining);
                    }
                    if (fits(b, ledger, remaining, multiplier, mid, rate)) {
                        low = mid;
                    } else {
                        high = mid - 1;
                    }
                }
                cap = low;
            }
            remaining.clear();
            if (cap == 0) {
                return 0;
            }
        }
        return cap;
    }

    private static boolean fits(
            Bucket bucket, ResourceLedgerView source, ResourceLedgerView scratch, double factor, int p, double rate) {
        if (!fitsPhase(bucket, scratch, factor, p, rate, false)) return false;
        if (bucket.type instanceof CycleResource) {
            for (int i = 0; i < bucket.size(); i++) {
                if (bucket.get(i).perTick) {
                    source.copyResidualsTo(scratch);
                    return fitsPhase(bucket, scratch, factor, p, rate, true);
                }
            }
        }
        return true;
    }

    private static boolean fitsPhase(
            Bucket bucket, ResourceLedgerView scratch, double factor, int p, double rate, boolean tick) {
        for (int k = 0; k < bucket.size(); k++) {
            RecipeRequirement r = bucket.get(k);
            if (r.isTriggered() || bucket.type instanceof CycleResource && r.perTick != tick) {
                continue;
            }
            if (r.chance == 0 && r.stack instanceof com.shiver.mmceu.hatch.resource.ItemRequirementStack) {
                continue;
            }
            if (!scratch.tryDeduct(scaled(r, factor, rate), r.chance == 0 || r.fixedAmount ? 1 : p)) {
                return false;
            }
        }
        return true;
    }

    // With one product there is no competition between lines. Measure the same space as
    // the simulated transaction. External handlers and mixed products still use reservation.
    private static int singleOutput(
            RecipeRequirement line, RecipeInventory.Scope scope, int ordinal, double factor, int cap) {
        if (line.advanced()) return -1;
        List<Object> handlers = scope.handlers(ordinal, false, line.selectorTag);
        long space = 0;
        if (line.type instanceof ItemResourceType) {
            ItemRequirementStack stack = (ItemRequirementStack) line.stack;
            if (!stack.isExact()) return -1;
            ItemStack product = null;
            long cost = amount(line, factor, 1);
            long target = ResourceAmounts.required(cost, line.fixedAmount ? 1 : cap);
            if (target == 0) return cap;
            for (int h = 0; h < handlers.size(); h++) {
                if (!(handlers.get(h) instanceof FlatItemStorage storage) || storage.hasValidator()) return -1;
                for (int i = 0; i < storage.getSlots(); i++) {
                    ItemStack current = storage.getSlotDirect(i);
                    int free = storage.getSlotLimit(i) - current.getCount();
                    if (free <= 0) continue;
                    if (!current.isEmpty()) {
                        if (current.getItem() != stack.item()) continue;
                        if (product == null) product = stack.output(1);
                        if (!ItemHandlerHelper.canItemStacksStack(current, product)) continue;
                    }
                    space = ResourceAmounts.add(space, free);
                    if (target >= 0 && space >= target) return cap;
                }
            }
        } else if (line.type instanceof EnergyResourceType) {
            for (int h = 0; h < handlers.size(); h++) {
                if (!(handlers.get(h) instanceof LongEnergyStorage storage)) return -1;
                space = ResourceAmounts.add(space, storage.receiveEnergyLong(Long.MAX_VALUE, true));
            }
        } else if (line.type instanceof FluidResourceType) {
            FluidRequirementStack stack = (FluidRequirementStack) line.stack;
            for (int h = 0; h < handlers.size(); h++) {
                if (!(handlers.get(h) instanceof FlatFluidStorage storage)
                        || storage.exclusiveLock() != null
                        || storage.hasFillGuard()) return -1;
                int accepted = storage.fill(
                        new net.minecraftforge.fluids.FluidStack(stack.fluid(), Integer.MAX_VALUE, stack.tag()), false);
                if (accepted == Integer.MAX_VALUE) return -1;
                space = ResourceAmounts.add(space, accepted);
            }
        } else {
            return -1;
        }
        long cost = amount(line, factor, 1);
        return line.fixedAmount ? (space >= cost ? cap : 0) : ResourceAmounts.parallel(space, cost, cap);
    }

    private static int tagged(
            Bucket b,
            RecipeInventory.Scope scope,
            double factor,
            int cap,
            boolean input,
            double rate,
            double tickEnergy) {
        if (factor <= 0) {
            return cap;
        }
        TransactionLog tx = new TransactionLog();
        int low = 0, high = cap;
        ResourceType type = b.type;
        while (low < high) {
            int p = low + ((high - low + 1) >>> 1);
            boolean fits = true;
            TransactionLog ticking = null;
            try {
                for (int i = 0; i < b.size() && fits; i++) {
                    RecipeRequirement line = b.get(i);
                    if (line.isTriggered()) {
                        continue;
                    }
                    if (!input && line.ignoreOutputCheck) {
                        continue;
                    }
                    if (!input && line.chance == 0) {
                        continue;
                    }
                    List handlers = scope.handlers(b.ordinal, input, line.selectorTag);
                    int parallel = line.fixedAmount || line.chance == 0 ? 1 : p;
                    if (type instanceof EnergyResourceType energy) {
                        fits = energy.reserveEnergy(
                                (EnergyRequirementStack) line.stack,
                                amount(line, tickFactor(line, factor, tickEnergy), rate),
                                parallel,
                                handlers,
                                !input,
                                tx);
                    } else {
                        Object stack = scaled(line, factor, rate);
                        if (input
                                && line.chance == 0
                                && stack instanceof com.shiver.mmceu.hatch.resource.ItemRequirementStack) {
                            TransactionLog reusable = new TransactionLog();
                            try {
                                fits = type.reserveInput(stack, line.fixedAmount ? 1 : p, handlers, reusable);
                            } finally {
                                reusable.clear();
                            }
                        } else if (input) {
                            boolean split = line.perTick && type instanceof CycleResource;
                            if (split && ticking == null) ticking = new TransactionLog();
                            fits = type.reserveInput(stack, parallel, handlers, split ? ticking : tx);
                        } else {
                            fits = type.reserveOutput(stack, parallel, handlers, tx);
                        }
                    }
                }
            } finally {
                tx.clear();
                if (ticking != null) ticking.clear();
            }
            if (fits) {
                low = p;
            } else {
                high = p - 1;
            }
        }
        return low;
    }
}
