package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.recipe.adapter.*;
import com.shiver.mmceu.recipe.loader.RecipeDefinitionIR;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.item.IIngredient;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.liquid.ILiquidStack;
import java.util.*;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipeAdapterRule")
public class RecipeAdapterRule extends RecipePrimer {
    private final RecipeAdapterBuilder parent;
    private final AdapterRuleSpec.Builder rule = AdapterRuleSpec.builder();
    private boolean filtered;

    RecipeAdapterRule(RecipeAdapterBuilder parent) {
        super(parent.id.toString(), parent.machine.toString(), 1, 0, false);
        this.parent = parent;
    }

    @ZenMethod
    public RecipeAdapterRule forInput(IIngredient... inputs) {
        for (IIngredient value : inputs) {
            if (value instanceof ILiquidStack) rule.forInput(Ingredients.fluid((ILiquidStack) value));
            else rule.forInput(Ingredients.item(value));
        }
        filtered = true;
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule forOutput(IIngredient... outputs) {
        for (IIngredient value : outputs) {
            if (value instanceof ILiquidStack) rule.forOutput(Ingredients.fluid((ILiquidStack) value));
            else rule.forOutput(Ingredients.item(value));
        }
        filtered = true;
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule forInputItemTypes(int count) {
        rule.forInputItemTypes(count);
        filtered = true;
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule forInputItemTypes(int min, int max) {
        rule.forInputItemTypes(min, max);
        filtered = true;
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule forOutputItemTypes(int count) {
        rule.forOutputItemTypes(count);
        filtered = true;
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule forOutputItemTypes(int min, int max) {
        rule.forOutputItemTypes(min, max);
        filtered = true;
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule remove() {
        rule.remove();
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule setLoadJEI(boolean load) {
        super.setLoadJEI(load);
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule setJEICategory(String key) {
        super.setJEICategory(key);
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule setJEICategory(String key, String displayName) {
        super.setJEICategory(key, displayName);
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule setJEICategory(String key, IItemStack icon) {
        super.setJEICategory(key, icon);
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule setJEICategory(String key, String displayName, IItemStack icon) {
        super.setJEICategory(key, displayName, icon);
        return this;
    }

    @ZenMethod
    public void build() {
        if (!filtered) throw new IllegalArgumentException("Adapter rule needs a filter");
        RecipeDefinitionIR ir = definition();
        ir.requirements.forEach(rule::add);
        rule.behavior(ir.callbacks, ir.preChecks, ir.conditions, ir.recipeTick, ir.factoryTick);
        if (modeMask() != ~0) rule.modeMask(modeMask());
        if (!category.isEmpty() || !loadJei) rule.jeiCategory(loadJei ? category : "");
        parent.rule(rule.build());
    }
}
