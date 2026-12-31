package com.shiver.mmceu.compat.ae2.pattern;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;
import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.ItemHandlerHelper;

public final class PatternSlotTable {
    public static final int DEFAULT_SLOTS = 36;
    public static final int SINGLE_SLOTS = 2;
    private static final int MATERIAL_SLOTS = 36;
    private final SlotBuffer[] slots;
    private final IntConsumer changed;
    private final Runnable patternsChanged;
    private final FlatItemStorage singleItems;
    private FlatItemStorage sharedItems;
    private SharedWithSingleView sharedView;
    private FlatFluidStorage sharedFluids;

    @Nullable
    private PatternGasBuffer sharedGases;

    private boolean loading;
    private int generation;
    private long layoutVersion;

    long layoutVersion() {
        return layoutVersion;
    }

    public PatternSlotTable() {
        this(DEFAULT_SLOTS, mask -> {}, () -> {});
    }

    public PatternSlotTable(int size, HatchContext ctx) {
        this(size, ctx::notifyContentChanged, () -> {});
    }

    PatternSlotTable(int size, IntConsumer changed, Runnable patternsChanged) {
        if (size <= 0) {
            throw new IllegalArgumentException("Invalid pattern slot count");
        }
        slots = new SlotBuffer[size];
        this.changed = changed;
        this.patternsChanged = patternsChanged;
        this.singleItems = new FlatItemStorage(SINGLE_SLOTS, 64);
        this.singleItems.setChangeListener(() -> notifyChange(ResourceMask.ITEM));
    }

    public FlatItemStorage singleItems() {
        return singleItems;
    }

    public net.minecraftforge.items.IItemHandlerModifiable sharedItemHandler() {
        if (sharedView == null) {
            sharedView = new SharedWithSingleView(sharedItems(), singleItems);
        }
        return sharedView;
    }

    private static final class SharedWithSingleView
            implements net.minecraftforge.items.IItemHandlerModifiable,
                    com.shiver.mmceu.api.resource.ResourceHandler,
                    FlatItemStorage.Composite {
        private final FlatItemStorage shared;
        private final FlatItemStorage single;
        private final int split;

        SharedWithSingleView(FlatItemStorage shared, FlatItemStorage single) {
            this.shared = shared;
            this.single = single;
            this.split = shared.getSlots();
        }

        @Override
        public List<FlatItemStorage> storages() {
            return java.util.Arrays.asList(shared, single);
        }

        @Override
        public long getRevision() {
            return shared.getRevision() + single.getRevision();
        }

        @Override
        public int getSlots() {
            return split + single.getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot < split ? shared.getStackInSlot(slot) : single.getStackInSlot(slot - split);
        }

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            if (slot < split) {
                shared.setStackInSlot(slot, stack);
            } else {
                single.setStackInSlot(slot - split, stack);
            }
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return slot < split
                    ? shared.insertItem(slot, stack, simulate)
                    : single.insertItem(slot - split, stack, simulate);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot < split
                    ? shared.extractItem(slot, amount, simulate)
                    : single.extractItem(slot - split, amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot < split ? shared.getSlotLimit(slot) : single.getSlotLimit(slot - split);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot < split ? shared.isItemValid(slot, stack) : single.isItemValid(slot - split, stack);
        }
    }

    public int size() {
        return slots.length;
    }

    public int allocatedBuffers() {
        int count = 0;
        for (SlotBuffer slot : slots) {
            if (slot != null) {
                count++;
            }
        }
        return count;
    }

    @Nullable
    public SlotBuffer get(int slot) {
        return slots[slot];
    }

    @Nullable
    public String pattern(int slot) {
        return slots[slot] == null ? null : slots[slot].key;
    }

    private SlotBuffer allocate(int index) {
        if (slots[index] == null) {
            slots[index] = new SlotBuffer(index);
        }
        return slots[index];
    }

    public void setPattern(int index, @Nullable String key) {
        if (key != null && key.trim().isEmpty()) {
            throw new IllegalArgumentException("Empty pattern key");
        }
        if (Objects.equals(key, pattern(index))) {
            return;
        }
        SlotBuffer slot = allocate(index);
        slot.key = key;
        slot.releaseIfEmpty();
        if (!loading) {
            changed.accept(ResourceMask.CONTROL);
            patternsChanged.run();
        }
    }

    public void removePattern(int index) {
        setPattern(index, null);
    }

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

    @Nullable
    public FlatItemStorage existingItems() {
        return sharedItems;
    }

    @Nullable
    public FlatFluidStorage existingFluids() {
        return sharedFluids;
    }

    @Nullable
    public PatternGasBuffer existingGases() {
        return sharedGases;
    }

    @Nullable
    public PatternGasBuffer sharedGases() {
        if (sharedGases == null) {
            sharedGases = PatternGasBuffer.create(() -> notifyChange(ResourceMask.CUSTOM));
        }
        return sharedGases;
    }

    private void notifyChange(int mask) {
        if (!loading) {
            changed.accept(mask);
        }
    }

    public boolean isSlotEmpty(int index) {
        return slots[index] == null || slots[index].isEmpty();
    }

    public boolean isSharedEmpty() {
        return empty(sharedItems, sharedFluids, sharedGases);
    }

    public boolean isEmpty() {
        if (!isSharedEmpty()) {
            return false;
        }
        for (SlotBuffer slot : slots) {
            if (slot != null && !slot.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static boolean empty(FlatItemStorage items, FlatFluidStorage fluids, @Nullable PatternGasBuffer gases) {
        if (items != null) {
            for (int i = 0; i < items.getSlots(); i++) {
                if (!items.getSlotDirect(i).isEmpty()) {
                    return false;
                }
            }
        }
        if (fluids != null) {
            for (int i = 0; i < fluids.getTankCount(); i++) {
                if (fluids.getTankDirect(i) != null) {
                    return false;
                }
            }
        }
        return gases == null || gases.isEmpty();
    }

    public ItemStack pushItem(int index, ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return ItemHandlerHelper.insertItem(allocate(index).items(), stack, false);
    }

    public int pushFluid(int index, FluidStack stack) {
        return stack == null || stack.amount <= 0 ? 0 : allocate(index).fluids().fill(stack, true);
    }

    public boolean pushGas(int index, Object gas) {
        if (gas == null) {
            return false;
        }
        PatternGasBuffer buffer = allocate(index).gases();
        return buffer != null && buffer.acceptOne(gas);
    }

    boolean push(int index, boolean isolated, List<ItemStack> items, List<FluidStack> fluids, List<?> gases) {
        SlotBuffer slot = isolated ? slots[index] : null;
        if (isolated && slot == null) {
            return false;
        }
        FlatItemStorage target = isolated ? slot.items : sharedItems;
        FlatFluidStorage tanks = isolated ? slot.fluids : sharedFluids;
        ItemStack[] pending = null;
        FlatFluidStorage fluidProbe = null;
        for (ItemStack stack : items) {
            if (stack.isEmpty()) {
                continue;
            }
            if (pending == null) {
                pending = new ItemStack[MATERIAL_SLOTS];
            }
            int left = stack.getCount();
            for (int i = 0; i < pending.length && left > 0; i++) {
                ItemStack old = pending[i];
                if (old == null) {
                    old = target == null ? ItemStack.EMPTY : target.getSlotDirect(i);
                }
                if (!old.isEmpty() && !ItemHandlerHelper.canItemStacksStack(old, stack)) {
                    continue;
                }
                int moved = Math.min(Integer.MAX_VALUE - old.getCount(), left);
                if (moved > 0) {
                    pending[i] = ItemHandlerHelper.copyStackWithSize(stack, old.getCount() + moved);
                }
                left -= moved;
            }
            if (left > 0) {
                return false;
            }
        }
        for (FluidStack stack : fluids) {
            if (stack == null || stack.amount <= 0) {
                continue;
            }
            if (fluidProbe == null) {
                if (tanks == null) {
                    tanks = isolated ? slot.fluids() : sharedFluids();
                }
                fluidProbe = tanks.fork();
            }
            if (fluidProbe.fill(stack, true) != stack.amount) {
                return false;
            }
        }
        boolean hasGases = gases != null && !gases.isEmpty();
        PatternGasBuffer gasTarget = null;
        if (hasGases) {
            gasTarget = isolated ? slot.gases() : sharedGases();
            if (gasTarget == null || !gasTarget.canAcceptAll(gases)) {
                return false;
            }
        }
        if (pending == null && fluidProbe == null && !hasGases) {
            return false;
        }
        if (pending != null) {
            target = isolated ? slot.items() : sharedItems();
            for (int i = 0; i < pending.length; i++) {
                if (pending[i] != null) {
                    target.setStackInSlot(i, pending[i]);
                }
            }
        }
        if (fluidProbe != null) {
            tanks.swapContents(fluidProbe);
        }
        if (hasGases) {
            gasTarget.acceptAll(gases);
        }
        return true;
    }

    public final class SlotBuffer {
        private final int index;
        private final int createdIn = generation;
        private String key;
        private FlatItemStorage items;
        private FlatFluidStorage fluids;

        @Nullable
        private PatternGasBuffer gases;

        private SlotBuffer(int index) {
            this.index = index;
        }

        public boolean isEmpty() {
            return empty(items, fluids, gases);
        }

        @Nullable
        public FlatItemStorage itemStorage() {
            return items;
        }

        @Nullable
        public FlatFluidStorage fluidStorage() {
            return fluids;
        }

        @Nullable
        public PatternGasBuffer gasStorage() {
            return gases;
        }

        private FlatItemStorage items() {
            if (items == null) {
                items = new FlatItemStorage(MATERIAL_SLOTS, Integer.MAX_VALUE);
                items.setChangeListener(() -> onChanged(ResourceMask.ITEM));
                layoutVersion++;
            }
            return items;
        }

        private FlatFluidStorage fluids() {
            if (fluids == null) {
                fluids = new FlatFluidStorage(MATERIAL_SLOTS, Integer.MAX_VALUE);
                fluids.setChangeListener(() -> onChanged(ResourceMask.FLUID));
                layoutVersion++;
            }
            return fluids;
        }

        @Nullable
        private PatternGasBuffer gases() {
            if (gases == null) {
                gases = PatternGasBuffer.create(() -> onChanged(ResourceMask.CUSTOM));
                layoutVersion++;
            }
            return gases;
        }

        private void onChanged(int mask) {
            if (slots[index] != this) {
                if (createdIn != generation || slots[index] != null) {
                    detach();
                    return;
                }
                if (isEmpty()) {
                    return;
                }
                slots[index] = this;
            }
            releaseIfEmpty();
            notifyChange(mask);
        }

        private void releaseIfEmpty() {
            if (key == null && isEmpty()) {
                slots[index] = null;
            }
        }

        private void detach() {
            if (items != null) {
                items.setChangeListener(null);
            }
            if (fluids != null) {
                fluids.setChangeListener(null);
            }
            if (gases != null) {
                gases.setChangeListener(null);
            }
        }
    }

    private static void writeStores(
            NBTTagCompound tag, FlatItemStorage items, FlatFluidStorage fluids, @Nullable PatternGasBuffer gases) {
        if (!empty(items, null, null)) {
            StorageBehaviors.ITEMS.write(items, tag);
        }
        if (!empty(null, fluids, null)) {
            StorageBehaviors.FLUIDS.write(fluids, tag);
        }
        if (gases != null && !gases.isEmpty()) {
            gases.writeToNbt(tag);
        }
    }

    public NBTTagCompound writeToNbt() {
        NBTTagCompound root = new NBTTagCompound();
        writeStores(root, sharedItems, sharedFluids, sharedGases);
        if (!empty(singleItems, null, null)) {
            NBTTagCompound singleTag = new NBTTagCompound();
            StorageBehaviors.ITEMS.write(singleItems, singleTag);
            root.setTag("SingleItems", singleTag);
        }
        NBTTagList entries = new NBTTagList();
        for (int i = 0; i < slots.length; i++) {
            SlotBuffer slot = slots[i];
            if (slot == null) {
                continue;
            }
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("Index", i);
            if (slot.key != null) {
                tag.setString("Pattern", slot.key);
            }
            writeStores(tag, slot.items, slot.fluids, slot.gases);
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
                if (slots[i] != null) {
                    slots[i].detach();
                }
                slots[i] = null;
            }
            if (sharedItems != null || root.hasKey("Items")) {
                StorageBehaviors.ITEMS.read(sharedItems(), root);
            }
            if (sharedFluids != null || root.hasKey("Fluids")) {
                StorageBehaviors.FLUIDS.read(sharedFluids(), root);
            }
            if (sharedGases != null || root.hasKey("Gases")) {
                PatternGasBuffer g = sharedGases();
                if (g != null) {
                    g.readFromNbt(root);
                }
            }
            if (root.hasKey("SingleItems")) {
                StorageBehaviors.ITEMS.read(singleItems, root.getCompoundTag("SingleItems"));
            } else {
                for (int i = 0; i < singleItems.getSlots(); i++) {
                    singleItems.setStackInSlot(i, ItemStack.EMPTY);
                }
            }
            NBTTagList entries = root.getTagList("Slots", 10);
            for (int i = 0; i < entries.tagCount(); i++) {
                NBTTagCompound tag = entries.getCompoundTagAt(i);
                int index = tag.getInteger("Index");
                if (index < 0 || index >= slots.length || slots[index] != null) {
                    throw new IllegalArgumentException("Invalid pattern slot " + index);
                }
                if (tag.hasKey("Pattern")) {
                    setPattern(index, tag.getString("Pattern"));
                }
                if (tag.hasKey("Items")) {
                    StorageBehaviors.ITEMS.read(allocate(index).items(), tag);
                }
                if (tag.hasKey("Fluids")) {
                    StorageBehaviors.FLUIDS.read(allocate(index).fluids(), tag);
                }
                if (tag.hasKey("Gases")) {
                    PatternGasBuffer g = allocate(index).gases();
                    if (g != null) {
                        g.readFromNbt(tag);
                    }
                }
                if (slots[index] != null) {
                    slots[index].releaseIfEmpty();
                }
            }
        } finally {
            loading = false;
        }
    }
}
