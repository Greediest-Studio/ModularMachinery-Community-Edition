package com.shiver.mmceu.compat.adapter;

import static com.shiver.mmceu.api.hatch.HatchRole.INPUT;
import static com.shiver.mmceu.api.hatch.HatchRole.OUTPUT;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.ITEM;

import com.shiver.mmceu.api.recipe.PrototypeBuilder;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.oredict.OreDictionary;

public final class VanillaFurnaceAdapter implements RecipeSource<Map.Entry<ItemStack, ItemStack>> {
    private static final ResourceLocation ID = new ResourceLocation("minecraft", "furnace");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public List<Map.Entry<ItemStack, ItemStack>> rawRecipes() {
        FurnaceRecipes furnace = FurnaceRecipes.instance();
        Map<ItemStack, ItemStack> recipes = furnace.getSmeltingList();
        Map<Item, Set<Integer>> explicit = new IdentityHashMap<>();
        for (ItemStack stack : recipes.keySet()) {
            if (!stack.isEmpty() && stack.getItemDamage() != OreDictionary.WILDCARD_VALUE) {
                explicit.computeIfAbsent(stack.getItem(), key -> new HashSet<>())
                        .add(stack.getItemDamage());
            }
        }
        List<Map.Entry<ItemStack, ItemStack>> rows = new ArrayList<>(recipes.size());
        for (var entry : recipes.entrySet()) {
            ItemStack in = entry.getKey(), out = entry.getValue();
            if (in.isEmpty() || out.isEmpty()) continue;
            if (in.getItemDamage() != OreDictionary.WILDCARD_VALUE || in.isItemStackDamageable()) {
                rows.add(entry);
                continue;
            }
            var tab = in.getItem().getCreativeTab();
            if (tab == null) continue;
            NonNullList<ItemStack> variants = NonNullList.create();
            in.getItem().getSubItems(tab, variants);
            for (ItemStack variant : variants) {
                Set<Integer> damage = explicit.get(variant.getItem());
                if (variant.isEmpty()
                        || (damage != null && damage.contains(variant.getItemDamage()))
                        || !ItemStack.areItemStacksEqual(furnace.getSmeltingResult(variant), out)) continue;
                ItemStack resolved = variant.copy();
                resolved.setCount(in.getCount());
                if (in.hasTagCompound())
                    resolved.setTagCompound(in.getTagCompound().copy());
                rows.add(new SimpleImmutableEntry<>(resolved, out));
            }
        }
        rows.sort(Comparator.comparing(e -> key(e.getKey()) + ">" + key(e.getValue())));
        return rows;
    }

    private static String key(ItemStack stack) {
        return stack.getItem().getRegistryName() + "/" + stack.getItemDamage() + "/" + stack.getTagCompound() + "/"
                + stack.getCount();
    }

    @Override
    public void extract(Map.Entry<ItemStack, ItemStack> row, PrototypeBuilder out) {
        ItemStack input = row.getKey(), output = row.getValue();
        // Smelting samples may carry NBT without declaring a tag predicate.
        int meta = input.getItemDamage() == OreDictionary.WILDCARD_VALUE
                ? OreDictionary.WILDCARD_VALUE
                : input.getMetadata();
        float xp = FurnaceRecipes.instance().getSmeltingExperience(output);
        out.duration(120)
                .energyPerTick(20)
                .add(new RecipeRequirement<>(
                        ITEM, INPUT, new ItemRequirementStack(input.getItem(), meta, null, input.getCount())))
                .add(new RecipeRequirement<>(ITEM, OUTPUT, TabularMachineSource.item(output, output.getCount())))
                .initialData(data -> data.setFloat("experience", xp));
    }
}
