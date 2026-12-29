package com.shiver.mmceu.client.jei;

import com.github.bsideup.jabel.Desugar;
import net.minecraft.item.ItemStack;

@Desugar
public record IngredientItemStack(ItemStack stack, int min, int max, float chance) {}
