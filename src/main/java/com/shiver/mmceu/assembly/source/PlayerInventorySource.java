package com.shiver.mmceu.assembly.source;

import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

/** The supplied handler covers the main inventory and hotbar only. */
public final class PlayerInventorySource implements MaterialSource {
    private final IItemHandler inventory;
    public PlayerInventorySource(IItemHandler inventory) { this.inventory = inventory; }
    @Override public int priority() { return 100; }

    @Override public int extractItem(ItemStack template, int count, boolean simulate) {
        int moved = 0;
        for (int i = 0; i < inventory.getSlots() && moved < count; i++) {
            if (ItemHandlerHelper.canItemStacksStack(template, inventory.getStackInSlot(i))) {
                moved += inventory.extractItem(i, count - moved, simulate).getCount();
            }
        }
        return moved;
    }

    @Override public int insertItem(ItemStack stack, boolean simulate) {
        // Handlers may retain the supplied object, including when inserting into an empty slot.
        return ItemHandlerHelper.insertItem(inventory, stack.copy(), simulate).getCount();
    }
}
