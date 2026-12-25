package com.shiver.mmceu.compat.adapter;

import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.util.NonNullList;
import net.minecraftforge.oredict.OreDictionary;

public final class VanillaFurnaceAdapter extends TabularMachineSource<Entry<ItemStack, ItemStack>> {
    public VanillaFurnaceAdapter() {
        super("minecraft:furnace", VanillaFurnaceAdapter::recipes, (pair, row) -> row.input(pair.getKey())
                .output(pair.getValue())
                .duration(120)
                .energyPerTick(20));
    }

    private static List<Entry<ItemStack, ItemStack>> recipes() {
        FurnaceRecipes furnace = FurnaceRecipes.instance();
        Map<ItemStack, ItemStack> recipes = furnace.getSmeltingList();
        List<Entry<ItemStack, ItemStack>> rows = new ArrayList<>();
        for (Entry<ItemStack, ItemStack> e : recipes.entrySet()) {
            ItemStack in = e.getKey();
            if (in.isEmpty() || e.getValue().isEmpty()) {
                continue;
            }
            if (in.getItemDamage() != OreDictionary.WILDCARD_VALUE || in.isItemStackDamageable()) {
                rows.add(e);
                continue;
            }
            if (in.getItem().getCreativeTab() == null) {
                continue;
            }
            NonNullList<ItemStack> variants = NonNullList.create();
            in.getItem().getSubItems(in.getItem().getCreativeTab(), variants);
            for (ItemStack variant : variants) {
                if (variant.isEmpty()
                        || recipes.keySet().stream().anyMatch(s -> s.isItemEqual(variant))
                        || !ItemStack.areItemStacksEqual(furnace.getSmeltingResult(variant), e.getValue())) {
                    continue;
                }
                ItemStack resolved = variant.copy();
                resolved.setCount(in.getCount());
                if (in.hasTagCompound()) {
                    resolved.setTagCompound(in.getTagCompound().copy());
                }
                rows.add(new SimpleImmutableEntry<>(resolved, e.getValue()));
            }
        }
        rows.sort(Comparator.comparing(e -> key(e.getKey()) + ">" + key(e.getValue())));
        return rows;
    }

    private static String key(ItemStack stack) {
        return stack.getItem().getRegistryName() + "/" + stack.getItemDamage() + "/" + stack.getTagCompound();
    }
}
