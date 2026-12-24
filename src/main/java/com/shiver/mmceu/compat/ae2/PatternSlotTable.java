package com.shiver.mmceu.compat.ae2;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.ItemHandlerHelper;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;

/** A pattern owns a stable recipe key. Material stores are allocated independently on first use. */
public final class PatternSlotTable {
    public static final int DEFAULT_SLOTS = 36;
    private static final int MATERIAL_SLOTS = 36;
    private final SlotBuffer[] slots;
    private final IntConsumer changed;
    private final Runnable patternsChanged;
    private FlatItemStorage sharedItems;
    private FlatFluidStorage sharedFluids;
    private boolean loading;
    private int generation;

    public PatternSlotTable() { this(DEFAULT_SLOTS, mask -> {}, () -> {}); }
    public PatternSlotTable(int size, HatchContext ctx) { this(size, ctx::notifyContentChanged, () -> {}); }

    PatternSlotTable(int size, IntConsumer changed, Runnable patternsChanged) {
        if (size <= 0) throw new IllegalArgumentException("Invalid pattern slot count");
        slots = new SlotBuffer[size];
        this.changed = changed;
        this.patternsChanged = patternsChanged;
    }

    public int size() { return slots.length; }

    public int allocatedBuffers() {
        int count = 0;
        for (SlotBuffer slot : slots) if (slot != null) count++;
        return count;
    }

    @Nullable public SlotBuffer get(int slot) { return slots[slot]; }
    @Nullable public String pattern(int slot) { return slots[slot] == null ? null : slots[slot].key; }

    private SlotBuffer allocate(int index) {
        if (slots[index] == null) slots[index] = new SlotBuffer(index);
        return slots[index];
    }

    public void setPattern(int index, @Nullable String key) {
        if (key != null && key.trim().isEmpty()) throw new IllegalArgumentException("Empty pattern key");
        if (Objects.equals(key, pattern(index))) return;
        SlotBuffer slot = allocate(index);
        slot.key = key;
        slot.releaseIfEmpty();
        if (!loading) {
            changed.accept(ResourceMask.CONTROL);
            patternsChanged.run();
        }
    }

    public void removePattern(int index) { setPattern(index, null); }

    public FlatItemStorage sharedItems() {
        if (sharedItems == null) {
            sharedItems = new FlatItemStorage(MATERIAL_SLOTS, Integer.MAX_VALUE);
            sharedItems.setChangeListener(() -> notifyChange(ResourceMask.ITEM));
        }
        return sharedItems;
    }

    public FlatFluidStorage sharedFluids() {
        if (sharedFluids == null) {
            sharedFluids = new FlatFluidStorage(MATERIAL_SLOTS, Integer.MAX_VALUE);
            sharedFluids.setChangeListener(() -> notifyChange(ResourceMask.FLUID));
        }
        return sharedFluids;
    }

    @Nullable FlatItemStorage existingItems() { return sharedItems; }
    @Nullable FlatFluidStorage existingFluids() { return sharedFluids; }

    private void notifyChange(int mask) { if (!loading) changed.accept(mask); }

    public boolean isSlotEmpty(int index) { return slots[index] == null || slots[index].isEmpty(); }
    public boolean isSharedEmpty() { return empty(sharedItems, sharedFluids); }

    public boolean isEmpty() {
        if (!isSharedEmpty()) return false;
        for (SlotBuffer slot : slots) if (slot != null && !slot.isEmpty()) return false;
        return true;
    }

    private static boolean empty(FlatItemStorage items, FlatFluidStorage fluids) {
        if (items != null) {
            for (int i = 0; i < items.getSlots(); i++) if (!items.getSlotDirect(i).isEmpty()) return false;
        }
        if (fluids != null) {
            for (int i = 0; i < fluids.getTankCount(); i++) if (fluids.getTankDirect(i) != null) return false;
        }
        return true;
    }

    public ItemStack pushItem(int index, ItemStack stack) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        return ItemHandlerHelper.insertItem(allocate(index).items(), stack, false);
    }

    public int pushFluid(int index, FluidStack stack) {
        return stack == null || stack.amount <= 0 ? 0 : allocate(index).fluids().fill(stack, true);
    }

    /** Preflight a whole crafting push. The two stores must both fit before either one is written. */
    boolean push(int index, boolean isolated, List<ItemStack> items, List<FluidStack> fluids) {
        SlotBuffer slot = isolated ? slots[index] : null;
        FlatItemStorage target = isolated ? slot.items : sharedItems;
        FlatFluidStorage tanks = isolated ? slot.fluids : sharedFluids;
        ItemStack[] pending = null;
        FlatFluidStorage fluidProbe = null;
        for (ItemStack stack : items) {
            if (stack.isEmpty()) continue;
            if (pending == null) pending = new ItemStack[MATERIAL_SLOTS];
            int left = stack.getCount();
            for (int i = 0; i < pending.length && left > 0; i++) {
                ItemStack old = pending[i];
                if (old == null) old = target == null ? ItemStack.EMPTY : target.getSlotDirect(i);
                if (!old.isEmpty() && !ItemHandlerHelper.canItemStacksStack(old, stack)) continue;
                int moved = Math.min(Integer.MAX_VALUE - old.getCount(), left);
                if (moved > 0) pending[i] = ItemHandlerHelper.copyStackWithSize(stack, old.getCount() + moved);
                left -= moved;
            }
            if (left > 0) return false;
        }
        for (FluidStack stack : fluids) {
            if (stack == null || stack.amount <= 0) continue;
            if (fluidProbe == null) {
                if (tanks == null) tanks = isolated ? slot.fluids() : sharedFluids();
                fluidProbe = tanks.fork();
            }
            if (fluidProbe.fill(stack, true) != stack.amount) return false;
        }
        if (pending == null && fluidProbe == null) return false;
        if (pending != null) {
            target = isolated ? slot.items() : sharedItems();
            for (int i = 0; i < pending.length; i++) if (pending[i] != null) target.setStackInSlot(i, pending[i]);
        }
        if (fluidProbe != null) tanks.swapContents(fluidProbe);
        return true;
    }

    public final class SlotBuffer {
        private final int index;
        private final int createdIn = generation;
        private String key;
        private FlatItemStorage items;
        private FlatFluidStorage fluids;

        private SlotBuffer(int index) { this.index = index; }
        public boolean isEmpty() { return empty(items, fluids); }
        @Nullable public FlatItemStorage itemStorage() { return items; }
        @Nullable public FlatFluidStorage fluidStorage() { return fluids; }

        private FlatItemStorage items() {
            if (items == null) {
                items = new FlatItemStorage(MATERIAL_SLOTS, Integer.MAX_VALUE);
                items.setChangeListener(() -> onChanged(ResourceMask.ITEM));
            }
            return items;
        }

        private FlatFluidStorage fluids() {
            if (fluids == null) {
                fluids = new FlatFluidStorage(MATERIAL_SLOTS, Integer.MAX_VALUE);
                fluids.setChangeListener(() -> onChanged(ResourceMask.FLUID));
            }
            return fluids;
        }

        private void onChanged(int mask) {
            // A later transaction action may fail after the last drain. Keep the storage's
            // listener alive for undo, without keeping a reference to this buffer in the table.
            if (slots[index] != this) {
                if (createdIn != generation || slots[index] != null) {
                    detach();
                    return;
                }
                if (isEmpty()) return;
                slots[index] = this;
            }
            releaseIfEmpty();
            notifyChange(mask);
        }

        private void releaseIfEmpty() {
            if (key == null && isEmpty()) slots[index] = null;
        }

        private void detach() {
            if (items != null) items.setChangeListener(null);
            if (fluids != null) fluids.setChangeListener(null);
        }
    }

    private static void writeStores(NBTTagCompound tag, FlatItemStorage items, FlatFluidStorage fluids) {
        if (!empty(items, null)) StorageBehaviors.ITEMS.write(items, tag);
        if (!empty(null, fluids)) StorageBehaviors.FLUIDS.write(fluids, tag);
    }

    public NBTTagCompound writeToNbt() {
        NBTTagCompound root = new NBTTagCompound();
        writeStores(root, sharedItems, sharedFluids);
        NBTTagList entries = new NBTTagList();
        for (int i = 0; i < slots.length; i++) {
            SlotBuffer slot = slots[i];
            if (slot == null) continue;
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("Index", i);
            if (slot.key != null) tag.setString("Pattern", slot.key);
            writeStores(tag, slot.items, slot.fluids);
            entries.appendTag(tag);
        }
        root.setTag("Slots", entries);
        return root;
    }

    public void readFromNbt(NBTTagCompound root) {
        loading = true;
        generation++;
        try {
            for (int i = 0; i < slots.length; i++) {
                if (slots[i] != null) slots[i].detach();
                slots[i] = null;
            }
            if (sharedItems != null || root.hasKey("Items")) StorageBehaviors.ITEMS.read(sharedItems(), root);
            if (sharedFluids != null || root.hasKey("Fluids")) StorageBehaviors.FLUIDS.read(sharedFluids(), root);
            NBTTagList entries = root.getTagList("Slots", 10);
            for (int i = 0; i < entries.tagCount(); i++) {
                NBTTagCompound tag = entries.getCompoundTagAt(i);
                int index = tag.getInteger("Index");
                if (index < 0 || index >= slots.length || slots[index] != null) {
                    throw new IllegalArgumentException("Invalid pattern slot " + index);
                }
                if (tag.hasKey("Pattern")) setPattern(index, tag.getString("Pattern"));
                if (tag.hasKey("Items")) StorageBehaviors.ITEMS.read(allocate(index).items(), tag);
                if (tag.hasKey("Fluids")) StorageBehaviors.FLUIDS.read(allocate(index).fluids(), tag);
                if (slots[index] != null) slots[index].releaseIfEmpty();
            }
        } finally {
            loading = false;
        }
    }
}
