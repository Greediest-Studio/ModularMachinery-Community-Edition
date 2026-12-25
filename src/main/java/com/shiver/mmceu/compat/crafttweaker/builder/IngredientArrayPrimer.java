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
    private final List<RecipeOptions> options = new ArrayList<>();

    public IngredientArrayPrimer add(ItemRequirementStack item) {
        choices.add(item);
        options.add(new RecipeOptions());
        return this;
    }

    private RecipeOptions last() {
        return options.get(options.size() - 1);
    }

    ItemRequirementStack input() {
        return freeze(false);
    }

    ItemRequirementStack freeze(boolean output) {
        List<ItemRequirementStack> members = new ArrayList<>();
        long min = Long.MAX_VALUE, max = 0;
        boolean eligible = false;
        for (int i = 0; i < choices.size(); i++) {
            ItemRequirementStack base = choices.get(i);
            RecipeOptions option = options.get(i);
            ItemRequirementStack member = option.freeze(output ? Ingredients.concrete(base) : base, !output, true);
            members.add(member);
            min = Math.min(min, member.minAmount());
            max = Math.max(max, member.maxAmount());
            eligible |= option.chance > 0;
        }
        if (output && !eligible) {
            throw new IllegalArgumentException("No eligible output");
        }
        return new ItemRequirementStack(members, max)
                .withSpec(new com.shiver.mmceu.api.recipe.ItemSpec(
                        null, min, max, 0, 1, null, java.util.Collections.emptyList(), null, true, output));
    }

    @ZenMethod
    public IngredientArrayPrimer addIngredient(IIngredient input) {
        return add(Ingredients.item(input));
    }

    @ZenMethod
    public IngredientArrayPrimer addIngredients(IIngredient... inputs) {
        for (IIngredient input : inputs) {
            addIngredient(input);
        }
        return this;
    }

    @ZenMethod
    public IngredientArrayPrimer addChancedIngredient(IIngredient input, float chance) {
        return addIngredient(input).setChance(chance);
    }

    @ZenMethod
    public IngredientArrayPrimer setMinMaxAmount(int min, int max) {
        last().range(min, max);
        return this;
    }

    @ZenMethod
    public IngredientArrayPrimer setChance(float chance) {
        if (!(chance >= 0 && chance <= 1)) {
            throw new IllegalArgumentException("Invalid chance");
        }
        last().chance = chance;
        return this;
    }

    @ZenMethod
    public IngredientArrayPrimer setChecker(AdvancedItemCheckerCT checker) {
        last().checker = checker;
        return this;
    }

    @ZenMethod
    public IngredientArrayPrimer addItemModifier(AdvancedItemModifierCT modifier) {
        last().modifiers.add(modifier);
        return this;
    }

    @ZenMethod
    @Deprecated
    public IngredientArrayPrimer build() {
        return this;
    }
}
