package com.shiver.mmceu.client.gui.container;

import com.shiver.mmceu.core.item.ItemBlueprint;
import com.shiver.mmceu.machine.TileController;
import javax.annotation.Nonnull;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

public final class ControllerContainer extends PanelContainer {
    private final TileController controller;
    private final boolean factory;
    private final IInventory blueprintInv;

    public ControllerContainer(TileController controller, InventoryPlayer player) {
        super(controller);
        this.controller = controller;
        boolean factoryBlock = false;
        if (controller.getWorld() != null && controller.getPos() != null) {
            net.minecraft.block.Block b =
                    controller.getWorld().getBlockState(controller.getPos()).getBlock();
            if (b instanceof com.shiver.mmceu.machine.BlockController bc && bc.isFactory()) {
                factoryBlock = true;
            }
        } else if (controller.getBlockType() instanceof com.shiver.mmceu.machine.BlockController bc && bc.isFactory()) {
            factoryBlock = true;
        }
        this.factory = factoryBlock
                || (controller.structure() != null
                        && controller.structure().definition != null
                        && controller.structure().definition.meta.maxExecutionSlots > 1);
        this.blueprintInv = new InventoryBasic("blueprint", false, 1) {
            @Override
            public ItemStack getStackInSlot(int index) {
                return index == 0 ? controller.getBlueprintStack() : ItemStack.EMPTY;
            }

            @Override
            public ItemStack decrStackSize(int index, int count) {
                if (index != 0 || count <= 0) {
                    return ItemStack.EMPTY;
                }
                ItemStack current = controller.getBlueprintStack();
                if (current.isEmpty()) {
                    return ItemStack.EMPTY;
                }
                ItemStack taken = current.copy();
                controller.setBlueprintStack(ItemStack.EMPTY);
                return taken;
            }

            @Override
            public ItemStack removeStackFromSlot(int index) {
                return decrStackSize(index, 1);
            }

            @Override
            public void setInventorySlotContents(int index, ItemStack stack) {
                if (index == 0) {
                    controller.setBlueprintStack(stack);
                }
            }

            @Override
            public int getInventoryStackLimit() {
                return 1;
            }

            @Override
            public void markDirty() {
                controller.markDirty();
            }
        };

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

        int bpX = factory ? 255 : 151;
        addSlotToContainer(new Slot(blueprintInv, 0, bpX, 8) {
            @Override
            public boolean isItemValid(ItemStack stack) {
                return !stack.isEmpty()
                        && stack.getItem() instanceof ItemBlueprint
                        && ItemBlueprint.getAssociatedMachineKey(stack) != null;
            }

            @Override
            public int getSlotStackLimit() {
                return 1;
            }
        });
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
        ItemStack result = ItemStack.EMPTY;
        Slot slot = this.inventorySlots.get(index);
        if (slot != null && slot.getHasStack()) {
            ItemStack stack = slot.getStack();
            result = stack.copy();
            if (index == 36) {
                if (!this.mergeItemStack(stack, 0, 36, true)) {
                    return ItemStack.EMPTY;
                }
            } else {
                Slot bpSlot = this.inventorySlots.get(36);
                if (bpSlot.isItemValid(stack) && !bpSlot.getHasStack()) {
                    if (!this.mergeItemStack(stack, 36, 37, false)) {
                        return ItemStack.EMPTY;
                    }
                } else if (index < 27) {
                    if (!this.mergeItemStack(stack, 27, 36, false)) {
                        return ItemStack.EMPTY;
                    }
                } else if (index < 36) {
                    if (!this.mergeItemStack(stack, 0, 27, false)) {
                        return ItemStack.EMPTY;
                    }
                }
            }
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
