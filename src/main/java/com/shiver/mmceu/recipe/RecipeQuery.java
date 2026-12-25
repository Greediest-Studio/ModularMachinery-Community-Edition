package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.ConditionContext;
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
    com.shiver.mmceu.api.machine.MachineHandle machine;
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
