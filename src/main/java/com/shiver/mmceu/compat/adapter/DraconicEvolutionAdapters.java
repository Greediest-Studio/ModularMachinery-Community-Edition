package com.shiver.mmceu.compat.adapter;

import com.brandon3055.draconicevolution.api.OreDictHelper;
import com.brandon3055.draconicevolution.api.fusioncrafting.FusionRecipeAPI;
import com.brandon3055.draconicevolution.api.fusioncrafting.IFusionRecipe;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.ParameterizedFusionSource;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource.Row;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

public final class DraconicEvolutionAdapters implements BuiltinAdapterPlugin.Factory {
    private static final int[] DIVISOR = {800, 1000, 1500, 2000}, TICKS = {15, 12, 8, 5};
    private static final int[] MIN = {60, 40, 20, 10}, MAX = {2400, 1200, 800, 600};

    @Override
    public ParameterizedFusionSource<IFusionRecipe> create(ResourceLocation id, ResourceTypeRegistry types) {
        boolean research = id.getNamespace().equals("dragonresearch");
        int tier = research
                ? -1
                : Arrays.asList(
                                "fusion_crafting_basic",
                                "fusion_crafting_wyvern",
                                "fusion_crafting_awakened",
                                "fusion_crafting_chaotic")
                        .indexOf(id.getPath());
        return new ParameterizedFusionSource<>(
                id.toString(),
                tier,
                () -> recipes(research),
                IFusionRecipe::getRecipeTier,
                IFusionRecipe::getRecipeCatalyst,
                "catalyst",
                DraconicEvolutionAdapters::injectors,
                r -> r.getRecipeOutput(null),
                r -> Math.multiplyExact(
                        (long) r.getIngredientEnergyCost(),
                        r.getRecipeIngredients().size()),
                DraconicEvolutionAdapters::duration);
    }

    private static List<IFusionRecipe> recipes(boolean research) {
        if (!research) {
            return FusionRecipeAPI.getRecipes();
        }
        List<IFusionRecipe> rows = new ArrayList<>();
        for (IFusionRecipe r : FusionRecipeAPI.getRecipes()) {
            ItemStack item = r.getRecipeOutput(null);
            if (item != null
                    && !item.isEmpty()
                    && "dragonresearch".equals(item.getItem().getRegistryName().getNamespace())) {
                rows.add(r);
            }
        }
        return rows;
    }

    private static void injectors(IFusionRecipe r, Row row) {
        if (r.getRecipeIngredients().isEmpty()) {
            row.skip();
        }
        for (Object ingredient : r.getRecipeIngredients()) {
            if (ingredient instanceof String) {
                row.input(new ItemRequirementStack((String) ingredient, 1));
            } else if (ingredient instanceof ItemStack) {
                row.input((ItemStack) ingredient);
            } else {
                row.input(OreDictHelper.resolveObject(ingredient));
            }
        }
    }

    private static int duration(IFusionRecipe r) {
        int i = Math.max(0, Math.min(3, r.getRecipeTier()));
        float ticks = (float) r.getIngredientEnergyCost() / DIVISOR[i]
                + r.getRecipeIngredients().size() * TICKS[i];
        return Math.round(Math.max(MIN[i], Math.min(MAX[i], ticks)));
    }
}
