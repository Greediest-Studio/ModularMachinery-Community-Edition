package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.api.machine.MachineHandle;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedItemCheckerCT;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedItemModifierCT;
import com.shiver.mmceu.compat.crafttweaker.controller.MachineController;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.machine.TileController;
import crafttweaker.api.item.IItemStack;
import crafttweaker.mc1120.item.MCItemStack;
import crafttweaker.mc1120.item.MCMutableItemStack;
import java.util.*;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

final class RecipeOptions {
    boolean catalyst;
    float chance = 1;

    static MachineController controller(MachineHandle machine) {
        return machine instanceof TileController tile ? MachineController.of(tile) : null;
    }

    ItemRequirementStack freeze(ItemRequirementStack stack, boolean input, boolean member) {
        boolean array = stack.spec != null && stack.spec.ingredientArray;
        int damage = input ? Math.max(0, durability) : 0;
        if (!member
                && !catalyst
                && min < 0
                && damage == 0
                && preview == null
                && checker == null
                && modifiers.isEmpty()) {
            return stack;
        }
        ItemSpec.Catalyst spec = null;
        if (catalyst) {
            List<ItemSpec.Modifier> factors = new ArrayList<>();
            for (RecipeModifier m : catalysts) {
                if (m != null) {
                    factors.add(new ItemSpec.Modifier(
                            m.target, "input".equalsIgnoreCase(m.io), m.value, m.operation == 1, m.chance));
                }
            }
            spec = new ItemSpec.Catalyst(!unaffected, factors, tooltips);
        }
        AdvancedItemCheckerCT predicate = checker;
        ItemSpec.Checker check = predicate == null
                ? null
                : (machine, item) -> predicate.isMatch(controller(machine), new MCItemStack(item));
        List<ItemSpec.Transform> transforms = new ArrayList<>();
        for (AdvancedItemModifierCT modifier : modifiers) {
            transforms.add((machine, item) -> {
                IItemStack result = modifier.apply(controller(machine), new MCMutableItemStack(item));
                return result == null ? ItemStack.EMPTY : ((ItemStack) result.getInternal()).copy();
            });
        }
        if (array && min >= 0) {
            List<ItemRequirementStack> members = new ArrayList<>();
            long largest = 0;
            for (ItemRequirementStack child : stack.alternatives()) {
                ItemSpec childSpec = child.spec;
                if (!childSpec.explicitRange) {
                    child = child.withSpec(childSpec.adjusted(min, max, childSpec.chance));
                }
                members.add(child);
                largest = Math.max(largest, child.maxAmount());
            }
            stack = new ItemRequirementStack(members, largest);
        }
        return stack.withSpec(new ItemSpec(
                preview,
                min < 0 ? stack.minAmount() : min,
                min < 0 ? stack.maxAmount() : max,
                damage,
                chance,
                check,
                transforms,
                spec,
                array,
                array && !input,
                min >= 0));
    }

    int min = -1, max, durability, trigger;
    boolean unaffected, repeatable, ignoreOutput;
    NBTTagCompound preview;
    AdvancedItemCheckerCT checker;
    final List<AdvancedItemModifierCT> modifiers = new ArrayList<>();
    final List<RecipeModifier> catalysts = new ArrayList<>();
    final List<String> tooltips = new ArrayList<>();

    void range(int min, int max) {
        if (min < 0 || max < min) {
            throw new IllegalArgumentException("Invalid amount range");
        }
        this.min = min;
        this.max = max;
    }
}
