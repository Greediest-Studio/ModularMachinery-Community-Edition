package com.shiver.mmceu.compat.adapter;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import ic2.api.recipe.IRecipeInput;
import ic2.api.recipe.MachineRecipe;
import ic2.api.recipe.Recipes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

public final class IC2Adapters implements BuiltinAdapterPlugin.Factory {
    @Override
    public TabularMachineSource<MachineRecipe<IRecipeInput, Collection<ItemStack>>> create(
            ResourceLocation id, ResourceTypeRegistry types) {
        return new TabularMachineSource<>(
                id.toString(),
                () -> {
                    List<MachineRecipe<IRecipeInput, Collection<ItemStack>>> recipes = new ArrayList<>();
                    ("te_compressor".equals(id.getPath()) ? Recipes.compressor : Recipes.macerator)
                            .getRecipes()
                            .forEach(recipes::add);
                    return recipes;
                },
                (r, row) -> {
                    row.adaptedPrefix(id.getPath() + "_recipe_")
                            .choices(r.getInput().getInputs(), r.getInput().getAmount())
                            .duration(300)
                            .energyPerTick(8);
                    r.getOutput().forEach(row::output);
                });
    }
}
