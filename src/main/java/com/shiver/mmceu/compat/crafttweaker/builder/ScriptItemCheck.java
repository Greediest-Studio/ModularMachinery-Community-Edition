package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.PreCheckContext;
import com.shiver.mmceu.api.recipe.PreCheckHook;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedItemCheckerCT;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedItemModifierCT;
import com.shiver.mmceu.compat.crafttweaker.callback.DynamicOutputAdder;
import com.shiver.mmceu.compat.crafttweaker.controller.MachineController;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.machine.TileController;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.minecraft.CraftTweakerMC;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

import java.util.concurrent.ThreadLocalRandom;

import static com.shiver.mmceu.api.hatch.HatchRole.INPUT;
import static com.shiver.mmceu.api.hatch.HatchRole.OUTPUT;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.ITEM;

/** Resolve against this attempt's group, on the controller thread. No mutable primer is retained. */
final class ScriptItemCheck implements PreCheckHook {
    private final RecipeRequirement<?, ?, ?> line;
    private final IngredientArrayPrimer random;
    private final int min, max, damage, duration, trigger;
    private final boolean catalyst, fixed, repeatable, ignoreOutput;
    private final AdvancedItemCheckerCT checker;
    private final AdvancedItemModifierCT[] modifiers;
    private final RecipeModifier[] factors;

    ScriptItemCheck(RecipeRequirement<?, ?, ?> line, RecipeOptions options, int duration) {
        if (line.type != ITEM) throw new IllegalArgumentException("Expected an item requirement");
        this.line = line;
        this.duration = duration;
        random = options.random;
        min = options.min;
        max = options.max;
        damage = options.durability;
        catalyst = options.catalyst;
        fixed = options.unaffected;
        trigger = options.trigger;
        repeatable = options.repeatable;
        ignoreOutput = options.ignoreOutput;
        checker = options.checker;
        modifiers = options.modifiers.toArray(new AdvancedItemModifierCT[0]);
        factors = options.catalysts.toArray(new RecipeModifier[0]);
    }

    private static MachineController controller(PreCheckContext context) {
        return MachineController.of((TileController) context.machine());
    }

    static PreCheckHook outputs(DynamicOutputAdder adder) {
        return context -> {
            IItemStack[] stacks = adder.getAdditionalOutputs(controller(context));
            if (stacks == null) return;
            for (IItemStack output : stacks) if (output != null)
                context.require(new RecipeRequirement<>(ITEM, OUTPUT, Ingredients.concrete(Ingredients.item(output))));
        };
    }

    private void apply(PreCheckContext context, RecipeModifier modifier) {
        if (modifier.target.equals(NamespaceAliases.parse("duration"))) {
            double time = modifier.multiplier() ? modifier.value : (duration + (double) modifier.value) / duration;
            context.multiply(ITEM, 1, 1, Math.max(1.0 / duration, time));
            return;
        }
        ResourceType<?, ?, ?> type = context.resource(modifier.target);
        boolean input = "input".equalsIgnoreCase(modifier.io);
        if (modifier.multiplier()) context.multiply(type, input ? modifier.value : 1, input ? 1 : modifier.value, 1);
        else context.adjust(type, input, modifier.chance ? 0 : modifier.value,
                modifier.chance && modifier.operation == 0 ? modifier.value : 0,
                modifier.chance && modifier.operation == 1 ? modifier.value : 1);
    }

    private void require(PreCheckContext context, HatchRole role, ItemRequirementStack cost) {
        context.require(new RecipeRequirement<>(ITEM, role, cost, false, line.chance, line.selectorTag,
                false, false, fixed, trigger, repeatable, ignoreOutput));
    }

    @Override public void check(PreCheckContext context) {
        ItemRequirementStack cost = random == null ? (ItemRequirementStack) line.stack : random.output();
        if (min >= 0) cost = cost.withAmount(ThreadLocalRandom.current().nextLong(min, (long) max + 1));
        if (cost.amount() == 0) return;
        if (line.io == INPUT && (catalyst || checker != null || damage > 0 || modifiers.length > 0)) {
            ItemStack matched = find(context, cost);
            if (matched.isEmpty()) {
                if (!catalyst) context.cancel("mmceu.item_check");
                return;
            }
            cost = Ingredients.item(matched, cost.amount());
            if (catalyst) for (RecipeModifier factor : factors) apply(context, factor);
            if (damage > 0) {
                if (!matched.isItemStackDamageable()) {
                    context.cancel("mmceu.not_damageable");
                    return;
                }
                int next = Math.addExact(matched.getItemDamage(), damage);
                if (next < matched.getMaxDamage()) {
                    matched.setItemDamage(next);
                    require(context, OUTPUT, Ingredients.item(matched, cost.amount()));
                }
            }
        }
        if (modifiers.length > 0) {
            IItemStack result = CraftTweakerMC.getIItemStackMutable(cost.output(Math.toIntExact(cost.amount())));
            for (AdvancedItemModifierCT modifier : modifiers) result = modifier.apply(controller(context), result);
            if (result == null) {
                context.cancel("mmceu.invalid_modified_item");
                return;
            }
            if (line.io == INPUT) require(context, OUTPUT, Ingredients.concrete(Ingredients.item(result)));
            else cost = Ingredients.concrete(Ingredients.item(result));
        }
        require(context, line.io, cost);
    }

    private ItemStack find(PreCheckContext context, ItemRequirementStack cost) {
        for (IItemHandler handler : context.inputs(ITEM, line.selectorTag)) {
            for (int i = 0; i < handler.getSlots(); i++) {
                ItemStack stack = handler.getStackInSlot(i);
                if (!cost.matches(stack) || stack.getCount() < cost.amount()) continue;
                if (checker == null || checker.isMatch(controller(context), CraftTweakerMC.getIItemStack(stack.copy())))
                    return stack.copy();
            }
        }
        return ItemStack.EMPTY;
    }
}
