package com.shiver.mmceu.compat.adapter;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import crazypants.enderio.base.recipe.IManyToOneRecipe;
import crazypants.enderio.base.recipe.IRecipeInput;
import crazypants.enderio.base.recipe.RecipeOutput;
import crazypants.enderio.base.recipe.alloysmelter.AlloyRecipeManager;
import java.util.Arrays;
import java.util.Collections;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

public final class EnderIOAdapters implements BuiltinAdapterPlugin.Factory {
    @Override
    public TabularMachineSource<IManyToOneRecipe> create(ResourceLocation id, ResourceTypeRegistry types) {
        return new TabularMachineSource<>(
                id.toString(), () -> AlloyRecipeManager.getInstance().getRecipes(), (r, row) -> {
                    if (r.isSynthetic() || !r.isValid()) {
                        return;
                    }
                    row.durationFromEnergy(r.getEnergyRequired(), 60);
                    for (IRecipeInput input : r.getInputs()) {
                        if (input == null || !input.isValid()) {
                            continue;
                        }
                        if (input.isFluid()) {
                            row.input(input.getFluidInput());
                        } else {
                            ItemStack[] options = input.getEquivelentInputs();
                            row.choices(
                                    options == null || options.length == 0
                                            ? Collections.singletonList(input.getInput())
                                            : Arrays.asList(options),
                                    input.getStackSize());
                        }
                    }
                    for (RecipeOutput product : r.getOutputs()) {
                        if (product == null || !product.isValid()) {
                            continue;
                        }
                        if (product.isFluid()) {
                            row.output(product.getFluidOutput());
                        } else {
                            row.output(product.getOutput(), product.getChance());
                        }
                    }
                });
    }
}
