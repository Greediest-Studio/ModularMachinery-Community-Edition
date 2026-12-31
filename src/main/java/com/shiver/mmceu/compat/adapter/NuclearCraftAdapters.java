package com.shiver.mmceu.compat.adapter;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.PrototypeBuilder;
import com.shiver.mmceu.api.recipe.PrototypeBuilder.ModifierMode;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import nc.recipe.BasicRecipe;
import nc.recipe.NCRecipes;
import nc.recipe.ingredient.IChanceFluidIngredient;
import nc.recipe.ingredient.IChanceItemIngredient;
import nc.recipe.ingredient.IFluidIngredient;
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
                return machine(
                        id,
                        () -> NCRecipes.centrifuge == null
                                ? Collections.emptyList()
                                : NCRecipes.centrifuge.getRecipeList(),
                        60,
                        150);
            case "chemical_reactor":
                return machine(id, () -> NCRecipes.chemical_reactor.getRecipeList(), 400, 5);
            case "electrolyzer":
                return machine(id, () -> NCRecipes.electrolyzer.getRecipeList(), 100, 5000);
            case "infuser":
                return machine(
                        id,
                        () -> NCRecipes.infuser == null ? Collections.emptyList() : NCRecipes.infuser.getRecipeList(),
                        160,
                        80);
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

    static RecipeSource<?> machine(ResourceLocation id, Supplier<List<BasicRecipe>> recipes, int ticks, int rate) {
        boolean centrifuge = "centrifuge".equals(id.getPath());
        if (centrifuge || "infuser".equals(id.getPath())) {
            return representativeMachine(id, recipes, ticks, rate, centrifuge);
        }
        return new TabularMachineSource<>(
                id.toString(), () -> variants(recipes.get(), id.getPath()), (variant, row) -> {
                    BasicRecipe recipe = variant.recipe;
                    int duration = switch (id.getPath()) {
                        case "electrolyzer", "separator" -> ticks;
                        default -> (int) recipe.getBaseProcessTime(ticks);
                    };
                    row.duration(Math.max(1, duration)).energyPerTick(rate);
                    variant.inputs.forEach(row::input);

                    for (var ingredient : recipe.getFluidIngredients()) {
                        FluidStack fluid = ingredient.getStack();
                        if (fluid != null && fluid.amount > 0) {
                            row.input(fluid);
                        }
                    }
                    for (var product : recipe.getItemProducts()) {
                        double chance = product instanceof IChanceItemIngredient chanceItem
                                ? chanceItem.getChancePercent() / 100.0
                                : 1.0;
                        row.output(product.getStack(), chance);
                    }
                    for (var product : recipe.getFluidProducts()) {
                        float chance = product instanceof IChanceFluidIngredient chanceFluid
                                ? chanceFluid.getChancePercent() / 100.0f
                                : 1.0f;
                        row.output(product.getStack(), chance);
                    }
                });
    }

    private static RecipeSource<BasicRecipe> representativeMachine(
            ResourceLocation id, Supplier<List<BasicRecipe>> recipes, int ticks, int rate, boolean centrifuge) {
        return new RecipeSource<BasicRecipe>() {
            @Override
            public ResourceLocation id() {
                return id;
            }

            @Override
            public List<BasicRecipe> rawRecipes() {
                return recipes.get();
            }

            @Override
            public void extract(BasicRecipe recipe, PrototypeBuilder out) {
                int time = centrifuge ? (int) Math.round(recipe.getBaseProcessTime(ticks)) : ticks;
                out.modifierMode(ModifierMode.DURATION_ONLY);
                out.duration(Math.max(1, time)).energyPerTick(rate);
                representatives(out, HatchRole.INPUT, recipe.getItemIngredients(), recipe.getFluidIngredients());
                representatives(out, HatchRole.OUTPUT, recipe.getItemProducts(), recipe.getFluidProducts());
            }
        };
    }

    /**
     * 仅取每个原料槽缓存的代表物品/流体（含矿词与数组原料），单独跳过空槽，
     * 并保留零概率产物以便输出过滤逻辑读取原始配方。
     */
    private static void representatives(
            PrototypeBuilder out, HatchRole role, List<IItemIngredient> items, List<IFluidIngredient> fluids) {
        for (var ingredient : items) {
            ItemStack stack = ingredient.getStack();
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            float chance = role == HatchRole.OUTPUT && ingredient instanceof IChanceItemIngredient product
                    ? product.getChancePercent() / 100.0f
                    : 1.0f;
            out.add(new RecipeRequirement<>(
                    BuiltinResources.ITEM,
                    role,
                    TabularMachineSource.item(stack, stack.getCount()),
                    false,
                    chance,
                    "",
                    true,
                    false));
        }
        for (var ingredient : fluids) {
            FluidStack stack = ingredient.getStack();
            if (stack == null || stack.amount <= 0) {
                continue;
            }
            float chance = role == HatchRole.OUTPUT && ingredient instanceof IChanceFluidIngredient product
                    ? product.getChancePercent() / 100.0f
                    : 1.0f;
            out.add(new RecipeRequirement<>(
                    BuiltinResources.FLUID,
                    role,
                    new FluidRequirementStack(stack.getFluid(), stack.tag, stack.amount),
                    false,
                    chance,
                    "",
                    true,
                    false));
        }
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
            List<List<ItemRequirementStack>> slots = new ArrayList<>();
            for (IItemIngredient item : recipe.getItemIngredients()) {
                if (item instanceof ItemArrayIngredient array) {
                    List<ItemRequirementStack> choices = new ArrayList<>();
                    for (IItemIngredient candidate : array.ingredientList) {
                        ItemRequirementStack option = choice(candidate);
                        if (option != null) {
                            choices.add(option);
                        }
                    }
                    if ("alloy_furnace".equals(path) && choices.size() > 1) {
                        long amount = choices.get(0).amount();
                        ItemRequirementStack alternatives = new ItemRequirementStack(choices, amount);
                        if (choices.stream().anyMatch(candidate -> candidate.amount() != amount)) {
                            alternatives = alternatives.withSpec(new ItemSpec(
                                    null,
                                    amount,
                                    amount,
                                    0,
                                    1,
                                    null,
                                    Collections.emptyList(),
                                    null,
                                    true,
                                    false,
                                    false));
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
        if (item instanceof OreIngredient ore) {
            return new ItemRequirementStack(ore.oreName, ore.stackSize);
        }
        ItemStack stack = item.getStack();
        return stack == null || stack.isEmpty() ? null : TabularMachineSource.item(stack, stack.getCount());
    }
}
