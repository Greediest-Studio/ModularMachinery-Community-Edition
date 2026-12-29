package com.shiver.mmceu.compat.adapter;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.util.ResourceLocation;
import thaumcraft.api.ThaumcraftApi;
import thaumcraft.api.crafting.InfusionRecipe;

public final class ThaumcraftAdapters implements BuiltinAdapterPlugin.Factory {
    @Override
    public RecipeSource<?> create(ResourceLocation id, ResourceTypeRegistry types) {
        if (types.ordinalOf(AspectResourceType.INSTANCE) < 0) {
            types.register(AspectResourceType.INSTANCE);
        }
        return new TabularMachineSource<>(id.toString(), ThaumcraftAdapters::recipes, (r, row) -> {
            row.id(r.id)
                    .duration(r.recipe.instability <= 0 ? 300 : r.recipe.instability * 1000)
                    .choices(Arrays.asList(r.core), 1)
                    .output(r.output);
            r.recipe.getComponents().forEach(i -> row.choices(Arrays.asList(i.getMatchingStacks()), 1));
            r.recipe.getAspects().aspects.forEach((aspect, amount) -> {
                if (amount > 0) {
                    row.add(new RecipeRequirement<>(
                            AspectResourceType.INSTANCE, HatchRole.INPUT, new AspectResourceType.Cost(aspect, amount)));
                }
            });
        });
    }

    private static List<Infusion> recipes() {
        List<Infusion> rows = new ArrayList<>();
        ThaumcraftApi.getCraftingRecipes().forEach((id, entry) -> {
            if (!(entry instanceof InfusionRecipe)) {
                return;
            }
            InfusionRecipe r = (InfusionRecipe) entry;
            if (r.getRecipeInput() == null) {
                return;
            }
            ItemStack[] cores = r.getRecipeInput().getMatchingStacks();
            if (r.recipeOutput instanceof ItemStack) {
                rows.add(new Infusion(id, r, cores, (ItemStack) r.recipeOutput));
            } else if (r.recipeOutput instanceof Object[]) {
                Object[] data = (Object[]) r.recipeOutput;
                if (data.length != 2 || !(data[0] instanceof String) || !(data[1] instanceof NBTBase)) {
                    return;
                }
                for (int i = 0; i < cores.length; i++) {
                    ItemStack result = cores[i].copy();
                    if (result.isEmpty()) {
                        continue;
                    }
                    result.setCount(1);
                    result.setTagInfo((String) data[0], ((NBTBase) data[1]).copy());
                    rows.add(new Infusion(
                            new ResourceLocation(id.getNamespace(), id.getPath() + "/core/" + i),
                            r,
                            new ItemStack[] {cores[i]},
                            result));
                }
            }
        });
        return rows;
    }

    private static final class Infusion {
        final ResourceLocation id;
        final InfusionRecipe recipe;
        final ItemStack[] core;
        final ItemStack output;

        Infusion(ResourceLocation id, InfusionRecipe recipe, ItemStack[] core, ItemStack output) {
            this.id = id;
            this.recipe = recipe;
            this.core = core;
            this.output = output;
        }
    }
}
