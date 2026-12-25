package com.shiver.mmceu.assembly.source;

import java.util.function.Function;
import net.minecraft.block.Block;
import net.minecraft.block.BlockShulkerBox;
import net.minecraft.inventory.ItemStackHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.NonNullList;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;

public final class NestedContainerSource implements MaterialSource {
    private final IItemHandlerModifiable inventory;
    private final Function<ItemStack, IItemHandler> bags;

    public NestedContainerSource(IItemHandlerModifiable inventory) {
        this(
                inventory,
                stack -> CapabilityItemHandler.ITEM_HANDLER_CAPABILITY == null
                        ? null
                        : stack.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null));
    }

    public NestedContainerSource(IItemHandlerModifiable inventory, Function<ItemStack, IItemHandler> bags) {
        this.inventory = inventory;
        this.bags = bags;
    }

    @Override
    public int priority() {
        return 50;
    }

    @Override
    public int extractItem(ItemStack template, int count, boolean simulate) {
        return visit(template, count, false, simulate);
    }

    @Override
    public int insertItem(ItemStack stack, boolean simulate) {
        return stack.getCount() - visit(stack, stack.getCount(), true, simulate);
    }

    private static boolean shulker(ItemStack stack) {
        return Block.getBlockFromItem(stack.getItem()) instanceof BlockShulkerBox;
    }

    private int visit(ItemStack template, int count, boolean insert, boolean simulate) {
        int done = 0;
        for (int i = 0; i < inventory.getSlots() && done < count; i++) {
            ItemStack carrier = inventory.getStackInSlot(i);
            if (carrier.getCount() != 1) {
                continue;
            }
            boolean box = shulker(carrier);
            NonNullList<ItemStack> contents = null;
            IItemHandler handler;
            if (box) {
                if (insert && shulker(template)) {
                    continue;
                }
                NBTTagCompound tag = carrier.getSubCompound("BlockEntityTag");
                if (tag != null && tag.hasKey("LootTable")) {
                    continue;
                }
                contents = NonNullList.withSize(27, ItemStack.EMPTY);
                if (tag != null) {
                    ItemStackHelper.loadAllItems(tag, contents);
                }
                handler = new ItemStackHandler(contents);
            } else {
                handler = bags.apply(carrier);
                if (handler == null || handler == inventory) {
                    continue;
                }
            }
            PlayerInventorySource nested = new PlayerInventorySource(handler);
            int need = count - done;
            int moved = insert
                    ? need - nested.insertItem(ItemHandlerHelper.copyStackWithSize(template, need), simulate)
                    : nested.extractItem(template, need, simulate);
            if (moved > 0 && !simulate) {
                if (box) {
                    carrier = carrier.copy();
                    ItemStackHelper.saveAllItems(carrier.getOrCreateSubCompound("BlockEntityTag"), contents);
                }
                inventory.setStackInSlot(i, carrier);
            }
            done += moved;
        }
        return done;
    }
}
