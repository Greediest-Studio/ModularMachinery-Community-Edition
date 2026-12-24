package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedItemCheckerCT;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedItemModifierCT;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.item.IIngredient;
import java.util.*;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.IngredientArrayPrimer")
public class IngredientArrayPrimer {
    private final List<ItemRequirementStack> choices = new ArrayList<>();
    private final List<Float> weights = new ArrayList<>();
    private final RecipeOptions options = new RecipeOptions();

    public IngredientArrayPrimer add(ItemRequirementStack item) {
        choices.add(item);
        weights.add(1f);
        return this;
    }

    ItemRequirementStack input() {
        if (choices.isEmpty()) throw new IllegalArgumentException("Empty ingredient array");
        return new ItemRequirementStack(choices, choices.get(0).amount());
    }

    IngredientArrayPrimer snapshot() {
        IngredientArrayPrimer copy = new IngredientArrayPrimer();
        copy.choices.addAll(choices);
        copy.weights.addAll(weights);
        return copy;
    }

    ItemRequirementStack output() {
        double weight = 0;
        for (float chance : weights) weight += chance;
        if (weight <= 0) throw new IllegalArgumentException("No eligible output");
        double pick = java.util.concurrent.ThreadLocalRandom.current().nextDouble(weight);
        for (int i = 0; i < choices.size(); i++)
            if ((pick -= weights.get(i)) < 0) return Ingredients.concrete(choices.get(i));
        throw new IllegalStateException("Invalid output weights");
    }

    RecipeOptions options() { return options; }

    @ZenMethod
    public IngredientArrayPrimer addIngredient(IIngredient input) {
        return add(Ingredients.item(input));
    }

    @ZenMethod
    public IngredientArrayPrimer addIngredients(IIngredient... inputs) {
        for (IIngredient input : inputs) addIngredient(input);
        return this;
    }

    @ZenMethod
    public IngredientArrayPrimer addChancedIngredient(IIngredient input, float chance) {
        return addIngredient(input).setChance(chance);
    }

    @ZenMethod
    public IngredientArrayPrimer setMinMaxAmount(int min, int max) {
        options.range(min, max);
        return this;
    }

    @ZenMethod
    public IngredientArrayPrimer setChance(float chance) {
        if (!(chance >= 0 && chance <= 1)) throw new IllegalArgumentException("Invalid chance");
        weights.set(weights.size() - 1, chance);
        return this;
    }

    @ZenMethod
    public IngredientArrayPrimer setChecker(AdvancedItemCheckerCT checker) {
        options.checker = checker;
        return this;
    }

    @ZenMethod
    public IngredientArrayPrimer addItemModifier(AdvancedItemModifierCT modifier) {
        options.modifiers.add(modifier);
        return this;
    }

    @ZenMethod
    @Deprecated
    public IngredientArrayPrimer build() {
        return this;
    }
}
