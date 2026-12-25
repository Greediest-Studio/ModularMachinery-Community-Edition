package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import crafttweaker.api.item.IIngredient;
import crafttweaker.api.liquid.ILiquidStack;
import crafttweaker.api.oredict.IOreDictEntry;
import java.util.*;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

final class Ingredients {
    private Ingredients() {}

    static ItemRequirementStack item(ItemStack stack, long count) {
        if (stack.isEmpty()) {
            throw new IllegalArgumentException("Empty ingredient");
        }
        return new ItemRequirementStack(stack.getItem(), stack.getMetadata(), stack.getTagCompound(), count);
    }

    static ItemRequirementStack item(IIngredient value) {
        Object raw = value instanceof IOreDictEntry ? value : value.getInternal();
        if (raw instanceof IOreDictEntry) {
            return new ItemRequirementStack(((IOreDictEntry) raw).getName(), value.getAmount());
        }
        if (raw instanceof ItemStack) {
            return item((ItemStack) raw, value.getAmount());
        }
        List<ItemRequirementStack> choices = new ArrayList<>();
        value.getItems().forEach(s -> choices.add(item((ItemStack) s.getInternal(), value.getAmount())));
        return new ItemRequirementStack(choices, value.getAmount());
    }

    static ItemRequirementStack concrete(ItemRequirementStack stack) {
        if (stack.isExact()) {
            return stack;
        }
        if (stack.oreName() != null) {
            for (ItemStack match : OreDictionary.getOres(stack.oreName(), false)) {
                if (!match.isEmpty()) {
                    return item(match, stack.amount());
                }
            }
        }
        throw new IllegalArgumentException("Expected a concrete output " + stack.oreName());
    }

    static FluidRequirementStack fluid(ILiquidStack value) {
        FluidStack stack = (FluidStack) value.getInternal();
        return new FluidRequirementStack(stack.getFluid(), stack.tag, value.getAmount());
    }
}
