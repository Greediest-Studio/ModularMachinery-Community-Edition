package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.behavior.StorageBehavior.NbtCodec;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.HybridMultiStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

public final class StorageBehaviors {
    private StorageBehaviors() {}

    public static StorageBehavior<FlatItemStorage> items(int slots, int maxStack) {
        if (slots <= 0 || maxStack <= 0) {
            throw new IllegalArgumentException("Invalid item dimensions");
        }
        return new StorageBehavior<>(
                BuiltinResources.ITEM, () -> new FlatItemStorage(slots, maxStack), ITEMS, ResourceMask.ITEM);
    }

    public static StorageBehavior<FlatFluidStorage> fluids(int tanks, int capacity, boolean oneFluidOneSlot) {
        if (tanks <= 0 || capacity <= 0) {
            throw new IllegalArgumentException("Invalid tank dimensions");
        }
        return new StorageBehavior<>(
                BuiltinResources.FLUID,
                () -> new FlatFluidStorage(tanks, capacity, oneFluidOneSlot),
                FLUIDS,
                ResourceMask.FLUID);
    }

    public static StorageBehavior<LongEnergyStorage> energy(long capacity, long maxReceive, long maxExtract) {
        if (capacity <= 0 || maxReceive < 0 || maxExtract < 0) {
            throw new IllegalArgumentException("Invalid energy bounds");
        }
        return new StorageBehavior<>(
                BuiltinResources.ENERGY,
                () -> new LongEnergyStorage(capacity, maxReceive, maxExtract),
                ENERGY,
                ResourceMask.ENERGY);
    }

    public static StorageBehavior<HybridMultiStorage> hybrid(Supplier<HybridMultiStorage> factory) {
        return new StorageBehavior<>(null, factory, HYBRID, ResourceMask.CUSTOM);
    }

    public static <H> StorageBehavior<H> custom(
            ResourceType<?, ?, H> type, Supplier<? extends H> factory, NbtCodec<H> codec) {
        return new StorageBehavior<>(Objects.requireNonNull(type), factory, codec, ResourceMask.CUSTOM);
    }

    public static final NbtCodec<FlatItemStorage> ITEMS = new NbtCodec<FlatItemStorage>() {
        public void write(FlatItemStorage storage, NBTTagCompound tag) {
            NBTTagList entries = new NBTTagList();
            for (int i = 0; i < storage.getSlots(); i++) {
                ItemStack stack = storage.getSlotDirect(i);
                if (stack.isEmpty()) {
                    continue;
                }
                NBTTagCompound entry = stack.writeToNBT(new NBTTagCompound()).copy();
                entry.setInteger("Slot", i);
                entry.setInteger("Size", stack.getCount());
                entry.setByte("Count", (byte) 1);
                entries.appendTag(entry);
            }
            tag.setTag("Items", entries);
        }

        public void read(FlatItemStorage storage, NBTTagCompound tag) {
            ItemStack[] slots = new ItemStack[storage.getSlots()];
            NBTTagList entries = tag.getTagList("Items", 10);
            for (int i = 0; i < entries.tagCount(); i++) {
                NBTTagCompound entry = entries.getCompoundTagAt(i);
                int index = entry.getInteger("Slot");
                int size = entry.getInteger("Size");
                if (!entry.hasKey("Slot", 99)
                        || index < 0
                        || index >= slots.length
                        || slots[index] != null
                        || size <= 0) {
                    MMCEUMod.LOG.warn("Skipping invalid or duplicate item slot {} (size {})", index, size);
                    continue;
                }
                ItemStack stack = new ItemStack(entry.copy());
                if (stack.isEmpty()) {
                    MMCEUMod.LOG.warn("Skipping missing or empty item {} in slot {}", entry.getString("id"), index);
                    continue;
                }
                int limit = storage.getSlotLimit(index);
                if (size > limit) {
                    MMCEUMod.LOG.warn("Clamping item slot {} from {} to {}", index, size, limit);
                }
                stack.setCount(Math.min(size, limit));
                slots[index] = stack;
            }
            for (int i = 0; i < slots.length; i++) {
                storage.setStackInSlot(i, slots[i] == null ? ItemStack.EMPTY : slots[i]);
            }
        }
    };

    public static final NbtCodec<FlatFluidStorage> FLUIDS = new NbtCodec<FlatFluidStorage>() {
        public void write(FlatFluidStorage storage, NBTTagCompound tag) {
            NBTTagList entries = new NBTTagList();
            for (int i = 0; i < storage.getTankCount(); i++) {
                FluidStack stack = storage.getTankDirect(i);
                if (stack == null) {
                    continue;
                }
                NBTTagCompound entry = stack.writeToNBT(new NBTTagCompound()).copy();
                entry.setInteger("Tank", i);
                entries.appendTag(entry);
            }
            tag.setTag("Fluids", entries);
        }

        public void read(FlatFluidStorage storage, NBTTagCompound tag) {
            FluidStack[] contents = new FluidStack[storage.getTankCount()];
            if (!storage.canAcceptMutuallyExclusive()) {
                storage.restoreContents(contents);
                return;
            }
            Set<Fluid> seen = storage.isOneFluidOneSlot() ? new HashSet<>() : null;
            NBTTagList entries = tag.getTagList("Fluids", 10);
            for (int i = 0; i < entries.tagCount(); i++) {
                NBTTagCompound entry = entries.getCompoundTagAt(i);
                int index = entry.getInteger("Tank");
                if (!entry.hasKey("Tank", 99) || index < 0 || index >= contents.length || contents[index] != null) {
                    MMCEUMod.LOG.warn("Skipping invalid or duplicate fluid tank {}", index);
                    continue;
                }
                FluidStack fluid = FluidStack.loadFluidStackFromNBT(entry);
                if (fluid == null || fluid.amount <= 0 || (seen != null && !seen.add(fluid.getFluid()))) {
                    MMCEUMod.LOG.warn(
                            "Skipping invalid or duplicate fluid {} in tank {}", entry.getString("FluidName"), index);
                    continue;
                }
                int capacity = storage.getTankCapacity(index);
                if (fluid.amount > capacity) {
                    MMCEUMod.LOG.warn("Clamping fluid tank {} from {} to {}", index, fluid.amount, capacity);
                    fluid.amount = capacity;
                }
                contents[index] = fluid;
            }
            storage.restoreContents(contents);
        }
    };

    private static final NbtCodec<LongEnergyStorage> ENERGY = new NbtCodec<LongEnergyStorage>() {
        public void write(LongEnergyStorage storage, NBTTagCompound tag) {
            tag.setLong("Energy", storage.getEnergyLong());
        }

        public void read(LongEnergyStorage storage, NBTTagCompound tag) {
            storage.setEnergyLong(Math.max(0L, Math.min(storage.getCapacityLong(), tag.getLong("Energy"))));
        }
    };

    private static final NbtCodec<HybridMultiStorage> HYBRID = new NbtCodec<HybridMultiStorage>() {
        public void write(HybridMultiStorage storage, NBTTagCompound tag) {
            if (storage.getItems() != null) {
                ITEMS.write(storage.getItems(), tag);
            }
            if (storage.getFluids() != null) {
                FLUIDS.write(storage.getFluids(), tag);
            }
            if (storage.getEnergy() != null) {
                ENERGY.write(storage.getEnergy(), tag);
            }
        }

        public void read(HybridMultiStorage storage, NBTTagCompound tag) {
            if (storage.getItems() != null) {
                ITEMS.read(storage.getItems(), tag);
            }
            if (storage.getFluids() != null) {
                FLUIDS.read(storage.getFluids(), tag);
            }
            if (storage.getEnergy() != null) {
                ENERGY.read(storage.getEnergy(), tag);
            }
        }
    };
}
