package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.client.gui.HatchAction;
import com.shiver.mmceu.client.gui.HatchContainer;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import mezz.jei.api.gui.IGuiIngredient;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.transfer.RecipeTransferErrorInternal;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Restored AE2 ME Item Input Bus JEI recipe transfer handler.
 * Recognizes per-machine recipe categories by {@link FlowRecipeCategory#UID_PREFIX} ({@code mmceu.recipes.})
 * and populates the bus's 16 ghost filter slots via {@link HatchAction}.
 */
public final class MEInputRecipeTransferHandler implements IRecipeTransferHandler<HatchContainer> {
    private static final int MAX_SLOTS = 16;

    @Nonnull
    @Override
    public Class<HatchContainer> getContainerClass() {
        return HatchContainer.class;
    }

    @Nullable
    @Override
    public IRecipeTransferError transferRecipe(@Nonnull HatchContainer container,
                                               @Nonnull IRecipeLayout recipeLayout,
                                               @Nonnull EntityPlayer player,
                                               boolean maxTransfer,
                                               boolean doTransfer) {
        String hatchPath = NamespaceAliases.normalize(container.hatch().spec().id()).getPath();
        if (!"me_item_input".equals(hatchPath)) {
            return RecipeTransferErrorInternal.INSTANCE;
        }
        String categoryUid = recipeLayout.getRecipeCategory().getUid();
        if (!FlowRecipeCategory.isMachineRecipeCategory(categoryUid)) {
            return RecipeTransferErrorInternal.INSTANCE;
        }

        List<ItemStack> inputs = new ArrayList<>();
        Map<Integer, ? extends IGuiIngredient<ItemStack>> ingredients = recipeLayout.getItemStacks().getGuiIngredients();
        for (IGuiIngredient<ItemStack> ingredient : ingredients.values()) {
            if (!ingredient.isInput()) continue;
            ItemStack displayed = ingredient.getDisplayedIngredient();
            if (displayed != null && !displayed.isEmpty()) {
                inputs.add(displayed.copy());
            }
        }
        if (inputs.isEmpty()) {
            return RecipeTransferErrorInternal.INSTANCE;
        }
        if (!doTransfer) {
            return null;
        }

        ItemStack[] existingTemplates = new ItemStack[MAX_SLOTS];
        int[] existingTargets = new int[MAX_SLOTS];
        for (int i = 0; i < MAX_SLOTS; i++) {
            ItemStack cur = container.filterTemplate(i);
            existingTemplates[i] = cur == null ? ItemStack.EMPTY : cur;
            existingTargets[i] = container.filterTarget(i);
        }
        for (SlotAssignment update : planTransfers(existingTemplates, existingTargets, inputs)) {
            MMCEUNetwork.CHANNEL.sendToServer(HatchAction.setTemplate(
                    container.windowId, update.slot, update.target, update.template));
        }
        return null;
    }

    static final class SlotAssignment {
        final int slot;
        final ItemStack template;
        final int target;

        SlotAssignment(int slot, ItemStack template, int target) {
            this.slot = slot;
            this.template = template;
            this.target = target;
        }
    }

    /**
     * Matches original 7f046221 {@code PktMEInputBusRecipeTransfer} semantics:
     * merges duplicate recipe inputs, preserves existing filters in place (raising target if needed),
     * and assigns new ingredients into the first available empty config slots.
     */
    static List<SlotAssignment> planTransfers(ItemStack[] existingTemplates, int[] existingTargets,
                                              List<ItemStack> recipeInputs) {
        List<ItemStack> merged = new ArrayList<>();
        List<Integer> amounts = new ArrayList<>();
        for (ItemStack raw : recipeInputs) {
            if (raw == null || raw.isEmpty()) continue;
            int add = Math.max(1, raw.getCount());
            int match = -1;
            for (int i = 0; i < merged.size(); i++) {
                if (sameTemplate(merged.get(i), raw)) {
                    match = i;
                    break;
                }
            }
            if (match >= 0) {
                long sum = (long) amounts.get(match) + add;
                amounts.set(match, (int) Math.min(65535L, sum));
            } else {
                ItemStack tpl = raw.copy();
                tpl.setCount(1);
                merged.add(tpl);
                amounts.add(Math.min(65535, add));
            }
        }

        ItemStack[] workingTemplates = new ItemStack[MAX_SLOTS];
        int[] workingTargets = new int[MAX_SLOTS];
        for (int i = 0; i < MAX_SLOTS; i++) {
            ItemStack cur = i < existingTemplates.length && existingTemplates[i] != null
                    ? existingTemplates[i] : ItemStack.EMPTY;
            workingTemplates[i] = cur.isEmpty() ? ItemStack.EMPTY : cur;
            workingTargets[i] = i < existingTargets.length ? existingTargets[i] : 0;
        }

        List<SlotAssignment> updates = new ArrayList<>();
        for (int idx = 0; idx < merged.size(); idx++) {
            ItemStack tpl = merged.get(idx);
            int target = amounts.get(idx);
            int existingSlot = -1;
            int emptySlot = -1;
            for (int s = 0; s < MAX_SLOTS; s++) {
                if (workingTemplates[s].isEmpty()) {
                    if (emptySlot < 0) emptySlot = s;
                } else if (sameTemplate(workingTemplates[s], tpl)) {
                    existingSlot = s;
                    break;
                }
            }
            if (existingSlot >= 0) {
                if (workingTargets[existingSlot] < target) {
                    workingTargets[existingSlot] = target;
                    updates.add(new SlotAssignment(existingSlot, tpl, target));
                }
            } else if (emptySlot >= 0) {
                workingTemplates[emptySlot] = tpl;
                workingTargets[emptySlot] = target;
                updates.add(new SlotAssignment(emptySlot, tpl, target));
            }
        }
        return updates;
    }

    private static boolean sameTemplate(ItemStack a, ItemStack b) {
        return ItemStack.areItemsEqual(a, b) && ItemStack.areItemStackTagsEqual(a, b);
    }
}
