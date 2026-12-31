package com.shiver.mmceu.hatch.storage;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.resource.ResourceHandler;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import java.util.Arrays;
import java.util.function.Predicate;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

public final class FlatItemStorage implements IItemHandlerModifiable, ResourceHandler, ChangeSource {
    /** An ordered view over whole native storages, with no slot filters or remapping. */
    public interface Composite {
        java.util.List<FlatItemStorage> storages();
    }

    private Runnable listener;

    @Override
    public void setChangeListener(Runnable callback) {
        listener = callback;
    }

    private void changed() {
        revision++;
        if (listener != null) {
            listener.run();
        }
    }

    private final ItemStack[] slots;
    private final Int2LongOpenHashMap aggregateByItemMeta = new Int2LongOpenHashMap();
    private final Predicate<ItemStack> validator;
    private int maxSlotStackSize;
    private long revision;

    public FlatItemStorage(int size) {
        this(size, 64, null);
    }

    public FlatItemStorage(int size, int maxSlotStackSize) {
        this(size, maxSlotStackSize, null);
    }

    public FlatItemStorage(int size, int maxSlotStackSize, Predicate<ItemStack> validator) {
        if (size < 0 || maxSlotStackSize <= 0) {
            throw new IllegalArgumentException("Invalid item storage size");
        }
        this.maxSlotStackSize = maxSlotStackSize;
        this.validator = validator;
        slots = new ItemStack[size];
        Arrays.fill(slots, ItemStack.EMPTY);
    }

    public boolean hasValidator() {
        return validator != null;
    }

    public int maxSlotStackSize() {
        return maxSlotStackSize;
    }

    public void setMaxSlotStackSize(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("Invalid max slot stack size");
        }
        if (maxSlotStackSize == limit) {
            return;
        }
        maxSlotStackSize = limit;
        changed();
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        if (slot < 0 || slot >= slots.length) {
            return false;
        }
        return validator == null || stack.isEmpty() || validator.test(stack);
    }

    public static int key(Item item, int meta) {
        return (Item.getIdFromItem(item) << 16) | (meta & 0xffff);
    }

    public long countItemMeta(Item item, int meta) {
        return aggregateByItemMeta.get(key(item, meta));
    }

    public boolean containsItemMeta(Item item, int meta) {
        return countItemMeta(item, meta) != 0;
    }

    @Override
    public long getRevision() {
        return revision;
    }

    @Override
    public int getSlots() {
        return slots.length;
    }

    @Override
    public int getSlotLimit(int slot) {
        if (slot < 0 || slot >= slots.length) {
            throw new IndexOutOfBoundsException("Slot " + slot);
        }
        return maxSlotStackSize;
    }

    public ItemStack getSlotDirect(int slot) {
        return slots[slot];
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return slots[slot].copy();
    }

    @Override
    public void setStackInSlot(int slot, ItemStack stack) {
        if (stack.getCount() > maxSlotStackSize) {
            throw new IllegalArgumentException("Slot limit exceeded");
        }
        if (!ItemStack.areItemStacksEqual(slots[slot], stack)) {
            replace(slot, stack.copy());
        }
    }

    public void shrinkSlot(int slot, int amount) {
        if (amount <= 0) {
            return;
        }
        ItemStack old = slots[slot];
        if (old.isEmpty()) {
            return;
        }
        int remaining = Math.max(0, old.getCount() - amount);
        replace(slot, remaining == 0 ? ItemStack.EMPTY : ItemHandlerHelper.copyStackWithSize(old, remaining));
    }

    private void adjust(ItemStack stack, int delta) {
        if (stack.isEmpty()) {
            return;
        }
        int key = key(stack.getItem(), stack.getMetadata());
        long total = aggregateByItemMeta.get(key) + delta;
        if (total == 0) {
            aggregateByItemMeta.remove(key);
        } else {
            aggregateByItemMeta.put(key, total);
        }
    }

    private void replace(int slot, ItemStack next) {
        adjust(slots[slot], -slots[slot].getCount());
        slots[slot] = next;
        adjust(next, next.getCount());
        changed();
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        ItemStack old = slots[slot];
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        if (!isItemValid(slot, stack)) {
            return stack.copy();
        }
        if (!old.isEmpty() && !ItemHandlerHelper.canItemStacksStack(old, stack)) {
            return stack.copy();
        }
        int accepted = Math.min(stack.getCount(), maxSlotStackSize - old.getCount());
        if (accepted <= 0) {
            return stack.copy();
        }
        if (!simulate) {
            replace(slot, ItemHandlerHelper.copyStackWithSize(stack, old.getCount() + accepted));
        }
        return ItemHandlerHelper.copyStackWithSize(stack, stack.getCount() - accepted);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        ItemStack old = slots[slot];
        if (amount <= 0 || old.isEmpty()) {
            return ItemStack.EMPTY;
        }
        int taken = Math.min(Math.min(amount, old.getCount()), old.getMaxStackSize());
        if (!simulate && taken > 0) {
            replace(slot, ItemHandlerHelper.copyStackWithSize(old, old.getCount() - taken));
        }
        return ItemHandlerHelper.copyStackWithSize(old, taken);
    }
}
