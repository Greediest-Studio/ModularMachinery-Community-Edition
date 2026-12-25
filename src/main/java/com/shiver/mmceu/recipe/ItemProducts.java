package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.machine.MachineHandle;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

final class ItemProducts {
    private ItemProducts() {}

    static long amount(long value, double add, double multiplier) {
        return Math.max(0, Math.round((value + add) * multiplier));
    }

    static long roll(long min, long max) {
        return min == max ? max : min + ThreadLocalRandom.current().nextLong(max - min + 1);
    }

    static ItemRequirementStack transform(ItemRequirementStack item, ItemSpec spec, MachineHandle machine) {
        if (spec == null || spec.itemModifiers.isEmpty() || item.amount() == 0) {
            return item;
        }
        int count = Math.toIntExact(item.amount());
        ItemStack template;
        if (item.item() != null) {
            template = new ItemStack(item.item(), count, item.meta());
            template.setTagCompound(item.tag());
        } else if (item.oreName() != null) {
            template = ItemStack.EMPTY;
            for (ItemStack ore : OreDictionary.getOres(item.oreName(), false)) {
                if (ore.isEmpty()) {
                    continue;
                }
                template = ore.copy();
                template.setCount(count);
                break;
            }
        } else if (!item.alternatives().isEmpty()) {
            return transform(item.alternatives().get(0).withAmount(count), spec, machine);
        } else {
            return null;
        }
        if (template.isEmpty()) {
            return null;
        }
        for (ItemSpec.Transform transform : spec.itemModifiers) {
            template = transform.apply(machine, template);
            if (template == null || template.isEmpty()) {
                return null;
            }
        }
        return new ItemRequirementStack(
                template.getItem(), template.getMetadata(), template.getTagCompound(), template.getCount());
    }

    private static ItemRequirementStack select(ItemRequirementStack root, boolean roll) {
        if (!root.spec.randomItemOutput) {
            return root;
        }
        double weight = 0;
        ItemRequirementStack largest = null;
        for (ItemRequirementStack item : root.alternatives()) {
            if (largest == null || item.maxAmount() > largest.maxAmount()) {
                largest = item;
            }
            weight += item.spec.chance;
        }
        if (!roll) {
            return largest;
        }
        if (weight <= 0) {
            return null;
        }
        double pick = ThreadLocalRandom.current().nextDouble(weight);
        for (ItemRequirementStack item : root.alternatives()) {
            if ((pick -= item.spec.chance) < 0) {
                return item;
            }
        }
        return null;
    }

    static ItemRequirementStack output(
            RecipeRequirement<?, ?, ?> line, double factor, MachineHandle machine, boolean roll) {
        ItemRequirementStack root = (ItemRequirementStack) line.stack;
        ItemRequirementStack item = select(root, roll);
        if (item == null) {
            return null;
        }
        long base = roll ? roll(item.minAmount(), item.maxAmount()) : item.maxAmount();
        long count = amount(base, line.amountAdd, factor);
        ItemRequirementStack result = item.withAmount(count);
        if (!roll) {
            return result;
        }
        if (count == 0) {
            return null;
        }
        result = transform(result, item.spec, machine);
        if (item != root && result != null) {
            result = transform(result, root.spec, machine);
        }
        return result;
    }

    static ItemRequirementStack concrete(ItemStack stack) {
        return new ItemRequirementStack(
                stack.getItem(), stack.getItemDamage(), stack.getTagCompound(), stack.getCount());
    }

    static NBTTagCompound write(ItemRequirementStack stack) {
        NBTTagCompound tag = stack.output(1).writeToNBT(new NBTTagCompound());
        tag.setLong("Amount", stack.amount());
        return tag;
    }

    static ItemRequirementStack read(NBTTagCompound tag) {
        return concrete(new ItemStack(tag)).withAmount(tag.getLong("Amount"));
    }
}
