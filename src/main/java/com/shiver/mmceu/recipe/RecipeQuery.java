package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers;

/** Reusable on the caller's thread. A fresh inventory is captured for each asynchronous job. */
public final class RecipeQuery {
    public final RecipeInventory inventory;
    public final ConditionContext context;
    public final ResolvedModifiers modifiers;
    public final int mode, cap;
    public final long modeVersion;
    public final boolean ignoreOverflow;
    interface Hooks {
        void check(com.shiver.mmceu.api.recipe.CompiledRecipe recipe, com.shiver.mmceu.api.recipe.PreCheckContext context);
    }
    Hooks hooks;
    java.util.function.Predicate<ParallelRecipeSolver.Match> postCheck;
    com.shiver.mmceu.api.machine.MachineHandle machine;
    java.util.Map<String, Integer> selections = java.util.Collections.emptyMap();
    java.util.Map<String, String> smartFailures = java.util.Collections.emptyMap();
    // An input script can change its answer without a physical inventory revision.
    boolean checkedScriptInput;
    String failure;
    CompiledRecipe rejected;
    boolean postRejected;
    void reject(CompiledRecipe recipe, String reason, boolean post) {
        rejected = recipe;
        postRejected = post;
        failure = reason == null || reason.isEmpty() ? "script.cancelled" : reason;
    }
    public String failure() { return failure; }

    public RecipeQuery modes(java.util.Map<String, Integer> values) {
        selections = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(values));
        return this;
    }
    public String threadName = "";

    public RecipeQuery(RecipeInventory inventory, int mode, long modeVersion, ResolvedModifiers modifiers,
                       int cap, boolean ignoreOverflow, ConditionContext context) {
        if (cap <= 0 || mode < 0 || mode >= 32) throw new IllegalArgumentException("Invalid parallel cap or mode");
        this.inventory = inventory;
        this.mode = mode;
        this.modeVersion = modeVersion;
        this.modifiers = modifiers;
        this.cap = cap;
        this.ignoreOverflow = ignoreOverflow;
        this.context = context;
    }
}
