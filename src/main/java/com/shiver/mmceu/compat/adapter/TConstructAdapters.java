package com.shiver.mmceu.compat.adapter;

import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import slimeknights.tconstruct.library.TinkerRegistry;

public final class TConstructAdapters implements BuiltinAdapterPlugin.Factory {
    @Override
    public RecipeSource<?> create(ResourceLocation id, ResourceTypeRegistry types) {
        if ("smeltery_alloy".equals(id.getPath())) {
            return new TabularMachineSource<>(id.toString(), TinkerRegistry::getAlloys, (r, row) -> {
                r.getFluids().forEach(row::input);
                row.output(r.getResult()).duration(4);
            });
        }
        return new TabularMachineSource<>(id.toString(), TinkerRegistry::getAllMeltingRecipies, (r, row) -> {
            List<ItemStack> choices = r.input.getInputs();
            if (!choices.isEmpty()) {
                row.choices(choices, choices.get(0).getCount())
                        .output(r.getResult())
                        .duration(Math.max(1, Math.round(r.temperature / 10f)));
            }
        });
    }
}
