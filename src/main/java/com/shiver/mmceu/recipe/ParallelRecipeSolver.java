package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.CompiledRecipe.Bucket;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.hatch.resource.ItemLedger;
import com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers;

import java.util.ArrayList;
import java.util.List;

/** Ordinals are fixed by the book. The unchecked boundary only pairs stacks and handlers of the same bucket. */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class ParallelRecipeSolver {
    private final ThreadLocal<ResourceLedgerView[]> residuals = ThreadLocal.withInitial(() -> new ResourceLedgerView[32]);

    public static final class Match {
        public final CompiledRecipe recipe;
        public final int parallel, group;
        public final long duration;
        final RecipeInventory.Scope scope;
        final RecipeQuery query;
        final RecipeCheck check;

        Match(CompiledRecipe recipe, int parallel, RecipeInventory.Scope scope, RecipeQuery query, RecipeCheck check) {
            this.recipe = recipe;
            this.parallel = parallel;
            this.scope = scope;
            this.group = scope.group;
            this.query = query;
            this.check = check;
            duration = Math.max(1, scale(recipe.durationTicks, query.modifiers.duration * (check == null ? 1 : check.time)));
        }

        public RecipeExecution execution() { return new RecipeExecution(this); }
    }

    static long scale(long amount, double factor) {
        if (factor <= 0 || amount == 0) return 0;
        if (factor == 1) return amount;
        return (long) Math.ceil(amount * factor);
    }

    static double factor(ResolvedModifiers modifiers, RecipeCheck check, int i, boolean input) {
        double base = input ? modifiers.input(i) : modifiers.output(i);
        return base == 0 || check == null ? base : base * check.factor(i, input);
    }

    static Object scaled(RecipeRequirement line, double factor) {
        if (factor <= 0) return null;
        if (factor == 1 || !(line.stack instanceof RecipeStack)) return line.stack;
        RecipeStack stack = (RecipeStack) line.stack;
        return stack.withAmount(scale(stack.amount(), factor));
    }

    public Match solve(CompiledRecipe recipe, RecipeQuery query) {
        query.inventory.refresh();
        return best(recipe, query, null, 0, 0);
    }

    /** Prefer a local group on ties. A shared source may increase the feasible parallel count. */
    Match best(CompiledRecipe recipe, RecipeQuery query, long[][] candidates, int word, long bit) {
        Match best = null;
        RecipeInventory inventory = query.inventory;
        for (int g = inventory.firstScope(recipe.hasPreCheckMutator || query.hooks != null); g < inventory.scopes.length; g++) {
            if (candidates != null && (candidates[g][word] & bit) == 0) continue;
            Match result = solve(recipe, query, inventory.scopes[g]);
            if (result == null) continue;
            if (result.parallel == Math.min(recipe.maxParallel, query.cap)) return result;
            if (best == null || result.parallel > best.parallel) best = result;
        }
        return best;
    }

    Match solve(CompiledRecipe recipe, RecipeQuery q, RecipeInventory.Scope scope) {
        if ((recipe.requiredModeMask & (1 << q.mode)) == 0 || recipe.failure(q.context) != null) return null;
        if (!recipe.threadName.isEmpty() && !recipe.threadName.equals(q.threadName == null ? "" : q.threadName)) return null;
        RecipeCheck check = null;
        if (recipe.hasPreCheckMutator || q.hooks != null) {
            check = new RecipeCheck(q, scope);
            if (recipe.preCheck != null) recipe.preCheck.check(check);
            if (q.hooks != null && check.cancellation() == null) q.hooks.check(recipe, check);
            if (check.cancellation() != null) return null;
            if (check.adjustments != null) recipe = check.adjustments.apply(recipe);
            check.refresh();
            scope = check.scope;
        }
        int cap = inputs(recipe, q.modifiers, check, scope.balances, check == null ? q.cap : Math.min(q.cap, check.limit));
        if (cap == 0) return null;
        for (int i = 0; i < recipe.inputCount() && cap > 0; i++) {
            Bucket b = recipe.input(i);
            if (ItemAllocation.required(b)) {
                double multiplier = factor(q.modifiers, check, b.ordinal, true);
                if (multiplier > 0 && !b.get(0).selectorTag.isEmpty())
                    cap = ItemAllocation.current().limit(b, (ItemLedger) scope.balances[b.ordinal], scope, multiplier, cap);
            } else if (!b.get(0).selectorTag.isEmpty())
                cap = tagged(b, scope, factor(q.modifiers, check, b.ordinal, true), cap, true);
        }
        if (!q.ignoreOverflow) {
            for (int i = 0; i < recipe.outputCount() && cap > 0; i++) {
                Bucket b = recipe.output(i);
                double factor = factor(q.modifiers, check, b.ordinal, false);
                if (factor <= 0) continue;
                boolean individual = !b.get(0).selectorTag.isEmpty();
                for (int j = 0; j < b.size(); j++) individual |= b.get(j).fixedAmount;
                if (individual) cap = tagged(b, scope, factor, cap, false);
                else {
                    List<Object> outputs = new ArrayList<>(b.size());
                    for (int j = 0; j < b.size(); j++) {
                        RecipeRequirement line = b.get(j);
                        if (line.chance > 0 && !line.ignoreOutputCheck && !line.isTriggered()) {
                            outputs.add(scaled(line, factor));
                        }
                    }
                    if (!outputs.isEmpty()) {
                        ResourceType type = b.type;
                        cap = type.computeMaxOutputParallel(outputs, cap, scope.handlers(b.ordinal, false, ""));
                    }
                }
            }
        }
        return cap == 0 ? null : new Match(recipe, cap, scope, q, check);
    }

    /** Phase A uses merged exact costs. Phase B spends each overlapping balance only once. */
    int inputs(CompiledRecipe recipe, ResolvedModifiers modifiers, RecipeCheck check,
               ResourceLedgerView[] balances, int limit) {
        int cap = Math.min(limit, recipe.maxParallel);
        for (int i = 0; i < recipe.inputCount(); i++) {
            Bucket b = recipe.input(i);
            double multiplier = factor(modifiers, check, b.ordinal, true);
            if (multiplier <= 0) continue;
            ResourceType type = b.type;
            ResourceLedgerView ledger = balances[b.ordinal];
            for (int j = 0; j < b.size(); j++) {
                RecipeRequirement line = b.get(j);
                if (line.isTriggered()) continue;
                Object cost = scaled(line, multiplier);
                if (line.chance == 0 || line.fixedAmount) {
                    if (type.computeMaxInputParallel(cost, 1, ledger) < 1) return 0;
                } else cap = type.computeMaxInputParallel(cost, cap, ledger);
                if (cap == 0) return 0;
            }
            if (b.size() == 1) continue;
            if (ItemAllocation.required(b)) {
                cap = ItemAllocation.current().limit(b, (ItemLedger) ledger, null, multiplier, cap);
                if (cap == 0) return 0;
                continue;
            }
            ResourceLedgerView[] scratch = residuals.get();
            ResourceLedgerView remaining = scratch[b.ordinal];
            if (remaining == null) scratch[b.ordinal] = remaining = type.createLedgerView();
            if (!fits(b, ledger, remaining, multiplier, cap)) {
                int low = 0, high = cap - 1;
                while (low < high) {
                    int mid = low + ((high - low + 1) >>> 1);
                    if (fits(b, ledger, remaining, multiplier, mid)) low = mid;
                    else high = mid - 1;
                }
                cap = low;
            }
            remaining.clear();
            if (cap == 0) return 0;
        }
        return cap;
    }

    private static boolean fits(Bucket bucket, ResourceLedgerView src, ResourceLedgerView scratch, double factor, int p) {
        src.copyResidualsTo(scratch);
        for (int k = 0; k < bucket.size(); k++) {
            RecipeRequirement r = bucket.get(k);
            if (r.isTriggered()) continue;
            if (!scratch.tryDeduct(scaled(r, factor), r.chance == 0 || r.fixedAmount ? 1 : p)) return false;
        }
        return true;
    }

    /** Tags may be more restrictive than the aggregated upper bound. Probe the actual shared physical slots. */
    private static int tagged(Bucket b, RecipeInventory.Scope scope, double factor, int cap, boolean input) {
        if (factor <= 0) return cap;
        TransactionLog tx = new TransactionLog();
        int low = 0, high = cap;
        ResourceType type = b.type;
        while (low < high) {
            int p = low + ((high - low + 1) >>> 1);
            boolean fits = true;
            try {
                for (int i = 0; i < b.size() && fits; i++) {
                    RecipeRequirement line = b.get(i);
                    if (line.isTriggered()) continue;
                    if (!input && line.ignoreOutputCheck) continue;
                    Object stack = scaled(line, factor);
                    List handlers = scope.handlers(b.ordinal, input, line.selectorTag);
                    fits = input ? type.reserveInput(stack, line.chance == 0 || line.fixedAmount ? 1 : p, handlers, tx)
                            : line.chance == 0 || type.reserveOutput(stack, line.fixedAmount ? 1 : p, handlers, tx);
                }
            } finally { tx.clear(); }
            if (fits) low = p;
            else high = p - 1;
        }
        return low;
    }
}
