package com.shiver.mmceu.client.gui.container;

import com.shiver.mmceu.machine.TileController;
import javax.annotation.Nonnull;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

public final class ControllerContainer extends PanelContainer {
    private final TileController controller;
    private final boolean factory;

    public ControllerContainer(TileController controller, InventoryPlayer player) {
        super(controller);
        this.controller = controller;
        this.factory = controller.isFactoryMachine();

        int invX = factory ? 112 : 8;
        int invY = 131;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlotToContainer(new Slot(player, col + row * 9 + 9, invX + col * 18, invY + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlotToContainer(new Slot(player, col, invX + col * 18, invY + 58));
        }
    }

    public TileController controller() {
        return controller;
    }

    public boolean isFactory() {
        return factory;
    }

    @Nonnull
    @Override
    public ItemStack transferStackInSlot(@Nonnull EntityPlayer playerIn, int index) {
        if (index < 0 || index >= inventorySlots.size()) return ItemStack.EMPTY;
        ItemStack result = ItemStack.EMPTY;
        Slot slot = this.inventorySlots.get(index);
        if (slot != null && slot.getHasStack()) {
            ItemStack stack = slot.getStack();
            result = stack.copy();
            boolean moved = index < 27 ? mergeItemStack(stack, 27, 36, false) : mergeItemStack(stack, 0, 27, false);
            if (!moved) return ItemStack.EMPTY;
            if (stack.isEmpty()) {
                slot.putStack(ItemStack.EMPTY);
            } else {
                slot.onSlotChanged();
            }
            if (stack.getCount() == result.getCount()) {
                return ItemStack.EMPTY;
            }
            slot.onTake(playerIn, stack);
        }
        return result;
    }
}
