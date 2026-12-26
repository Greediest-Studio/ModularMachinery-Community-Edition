package com.shiver.mmceu.compat.adapter;

import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import nc.recipe.BasicRecipe;
import nc.recipe.NCRecipes;
import nc.recipe.ingredient.IItemIngredient;
import nc.recipe.ingredient.ItemArrayIngredient;
import nc.recipe.ingredient.OreIngredient;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidStack;

public final class NuclearCraftAdapters implements BuiltinAdapterPlugin.Factory {
    @Override
    public RecipeSource<?> create(ResourceLocation id, ResourceTypeRegistry types) {
        switch (id.getPath()) {
            case "alloy_furnace":
                return machine(id, () -> NCRecipes.alloy_furnace.getRecipeList(), 400, 10);
            case "centrifuge":
                return machine(id, () -> NCRecipes.centrifuge.getRecipeList(), 0, 10);
            case "chemical_reactor":
                return machine(id, () -> NCRecipes.chemical_reactor.getRecipeList(), 400, 5);
            case "electrolyzer":
                return machine(id, () -> NCRecipes.electrolyzer.getRecipeList(), 100, 5000);
            case "infuser":
                return machine(id, () -> NCRecipes.infuser.getRecipeList(), 600, 10);
            case "ingot_former":
                return machine(id, () -> NCRecipes.ingot_former.getRecipeList(), 400, 30);
            case "melter":
                return machine(id, () -> NCRecipes.melter.getRecipeList(), 800, 40);
            case "separator":
                return machine(id, () -> NCRecipes.separator.getRecipeList(), 200, 10);
            default:
                throw new IllegalArgumentException(id.toString());
        }
    }

    private static TabularMachineSource<Variant> machine(
            ResourceLocation id, Supplier<List<BasicRecipe>> recipes, int ticks, int rate) {
        return new TabularMachineSource<>(
                id.toString(), () -> variants(recipes.get(), id.getPath()), (variant, row) -> {
                    BasicRecipe r = variant.recipe;
                    if (ticks == 0) {
                        row.centrifugeEnergy(Math.round(r.getBaseProcessPower(1)), rate);
                    } else {
                        boolean fixed = "electrolyzer".equals(id.getPath()) || "separator".equals(id.getPath());
                        row.duration(fixed ? ticks : Math.max(1, (int) r.getBaseProcessTime(ticks)))
                                .energyPerTick(rate);
                    }
                    variant.inputs.forEach(row::input);
                    r.getFluidIngredients().forEach(f -> {
                        FluidStack stack = f.getStack();
                        if (stack != null && stack.amount > 0) {
                            row.input(stack);
                        }
                    });
                    if (ticks != 0) r.getItemProducts().forEach(i -> row.output(i.getStack()));
                    r.getFluidProducts().forEach(f -> row.output(f.getStack()));
                });
    }

    private static final class Variant {
        final BasicRecipe recipe;
        final List<ItemRequirementStack> inputs;

        Variant(BasicRecipe recipe, List<ItemRequirementStack> inputs) {
            this.recipe = recipe;
            this.inputs = inputs;
        }
    }

    private static List<Variant> variants(List<BasicRecipe> recipes, String path) {
        List<Variant> result = new ArrayList<>();
        for (BasicRecipe recipe : recipes) {
            if ("centrifuge".equals(path)) {
                result.add(new Variant(recipe, Collections.emptyList()));
                continue;
            }
            List<List<ItemRequirementStack>> slots = new ArrayList<>();
            for (IItemIngredient item : recipe.getItemIngredients()) {
                if (item instanceof ItemArrayIngredient) {
                    List<ItemRequirementStack> choices = new ArrayList<>();
                    for (IItemIngredient candidate : ((ItemArrayIngredient) item).ingredientList) {
                        ItemRequirementStack option = choice(candidate);
                        if (option != null) {
                            choices.add(option);
                        }
                    }
                    if ("alloy_furnace".equals(path) && choices.size() > 1) {
                        long n = choices.get(0).amount();
                        ItemRequirementStack alternatives = new ItemRequirementStack(choices, n);
                        if (choices.stream().anyMatch(candidate -> candidate.amount() != n)) {
                            alternatives = alternatives.withSpec(new com.shiver.mmceu.api.recipe.ItemSpec(
                                    null, n, n, 0, 1, null, Collections.emptyList(), null, true, false, false));
                        }
                        slots.add(Collections.singletonList(alternatives));
                    } else {
                        slots.add(choices);
                    }
                } else {
                    ItemRequirementStack stack = choice(item);
                    if (stack != null) {
                        slots.add(Collections.singletonList(stack));
                    }
                }
            }
            for (List<ItemRequirementStack> inputs : TabularMachineSource.inputVariants(slots)) {
                result.add(new Variant(recipe, inputs));
            }
        }
        return result;
    }

    private static ItemRequirementStack choice(IItemIngredient item) {
        if (item instanceof OreIngredient) {
            OreIngredient ore = (OreIngredient) item;
            return new ItemRequirementStack(ore.oreName, ore.stackSize);
        }
        ItemStack stack = item.getStack();
        return stack == null || stack.isEmpty() ? null : TabularMachineSource.item(stack, stack.getCount());
    }
}
