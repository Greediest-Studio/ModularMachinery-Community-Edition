package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.SlotItemHandler;

/** All indices stay stable on the wire. Switching pages only relocates client slots. */
public final class HatchContainer extends PanelContainer {
    final TileHatch hatch;
    final HatchGuiSchema schema;
    final GhostFilterModel<ItemStack> filters;
    final int itemSlots, filterCount;
    NBTTagCompound data = new NBTTagCompound();
    private final Object storage;

    public HatchContainer(TileHatch hatch, InventoryPlayer player) {
        super(hatch);
        this.hatch = hatch;
        schema = hatch.spec().guiSchema();
        filterCount = schema.filterCount();
        filters = new GhostFilterModel<>(filterCount, 65535, 16, hatch.ioRole() == HatchRole.OUTPUT
                ? GhostFilterModel.Mode.OUTPUT : GhostFilterModel.Mode.INPUT);
        StorageBehavior<?> behavior = hatch.behavior(StorageBehavior.class);
        storage = behavior == null ? null : behavior.handler();
        HatchGuiLayout layout = new HatchGuiLayout(schema, 0);
        if (storage instanceof IItemHandlerModifiable && (!layout.bar || !layout.groupItems.isEmpty())) {
            IItemHandlerModifiable handler = (IItemHandlerModifiable) storage;
            for (int i = 0; i < Math.min(handler.getSlots(), filterCount); i++) {
                final int index = i;
                addSlotToContainer(new SlotItemHandler(handler, i, 0, 0) {
                    // Flat storage returns defensive copies. Vanilla grows the returned stack in place
                    // and then invokes onSlotChanged. Keep one edit view until the next storage change.
                    private ItemStack view = ItemStack.EMPTY;
                    private ItemStack previous = ItemStack.EMPTY;

                    @Override public ItemStack getStack() {
                        ItemStack stored = handler.getStackInSlot(index);
                        if (!ItemStack.areItemStacksEqual(previous, stored)) {
                            previous = stored.copy();
                            view = stored.copy();
                        }
                        return view;
                    }

                    @Override public void onSlotChanged() {
                        ItemStack stored = handler.getStackInSlot(index);
                        if (ItemStack.areItemStacksEqual(previous, stored)
                                && !ItemStack.areItemStacksEqual(previous, view)) {
                            handler.setStackInSlot(index, view.copy());
                        }
                        previous = handler.getStackInSlot(index).copy();
                        view = previous.copy();
                        super.onSlotChanged();
                    }

                    @Override public void putStack(ItemStack value) {
                        handler.setStackInSlot(index, value.copy());
                        view = value.copy();
                        previous = view.copy();
                        super.onSlotChanged();
                    }

                    @Override public boolean isItemValid(ItemStack stack) {
                        if (stack.isEmpty() || !handler.isItemValid(index, stack)) return false;
                        if (hatch.getWorld() == null || !hatch.getWorld().isRemote) return hatch.acceptsFilter(index, stack);
                        ItemStack filter = filters.template(index);
                        return filter == null || ItemStack.areItemsEqual(filter, stack)
                                && ItemStack.areItemStackTagsEqual(filter, stack);
                    }
                    @Override public int getItemStackLimit(ItemStack stack) {
                        return Math.min(handler.getSlotLimit(index), stack.getMaxStackSize());
                    }
                    @Override public boolean isEnabled() { return xPos >= 0; }
                });
            }
        }
        itemSlots = inventorySlots.size();
        position(layout);
        for (int i = 0; i < 36; i++) {
            UiRect r = layout.inventory.get(i);
            addSlotToContainer(new Slot(player, (i + 9) % 36, r.x + 1, r.y + 1));
        }
        if (hatch.getWorld() == null || hatch.getWorld().isRemote) accept(status());
    }

    void position(HatchGuiLayout layout) {
        for (int i = 0; i < itemSlots; i++) {
            int local = i - layout.first;
            UiRect rect = local < 0 || local >= layout.filterSlots().size() ? null : layout.filterSlots().get(local);
            Slot slot = getSlot(i);
            slot.xPos = rect == null ? -10000 : rect.x + 1;
            slot.yPos = rect == null ? -10000 : rect.y + 1;
        }
    }

    void change(HatchAction.Kind kind, int index, int amount, ItemStack stack) {
        if (kind == HatchAction.Kind.MODE) {
            if (amount == 0 || amount == 1) hatch.setIoRole(amount == 0 ? HatchRole.INPUT : HatchRole.OUTPUT);
        } else if (kind == HatchAction.Kind.TEMPLATE) {
            if (index < 0 || index >= filterCount || amount < 0 || amount > 65535) return;
            hatch.setFilter(index, stack, amount);
        } else {
            int step = Integer.signum(amount);
            ParallelBehavior parallel = hatch.behavior(ParallelBehavior.class);
            GroupInputBehavior group = hatch.behavior(GroupInputBehavior.class);
            SmartInterfaceBehavior smart = hatch.behavior(SmartInterfaceBehavior.class);
            if (parallel != null) parallel.setParallel(Math.min(parallel.maxParallel(), Math.max(1, parallel.parallel() + step)));
            if (group != null) {
                int next = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, (long) group.groupId() + step));
                if (next != group.groupId()) {
                    hatch.resetCoalescingWindow();
                    group.setGroupId(next);
                }
            }
            if (smart != null) smart.set(smart.typeKey(), smart.value() + step);
        }
    }

    NBTTagCompound status() {
        NBTTagCompound tag = hatch.filterData();
        tag.setBoolean("Output", hatch.ioRole() == HatchRole.OUTPUT);
        if (storage instanceof LongEnergyStorage) {
            LongEnergyStorage energy = (LongEnergyStorage) storage;
            tag.setLong("Amount", energy.getEnergyLong());
            tag.setLong("Capacity", energy.getCapacityLong());
            tag.setString("Unit", "FE");
        } else if (storage instanceof ResourceHandler.Gauge gauge) {
            tag.setLong("Amount", gauge.amount());
            tag.setLong("Capacity", gauge.capacity());
            tag.setString("Unit", gauge.unit());
        }
        FlatFluidStorage tanks = storage instanceof FlatFluidStorage ? (FlatFluidStorage) storage : null;
        if (schema.kind() == HatchGuiSchema.Kind.GROUP) {
            java.util.List<net.minecraftforge.fluids.capability.IFluidHandler> fluids = new java.util.ArrayList<>();
            hatch.collectResourceHandlers(com.shiver.mmceu.hatch.resource.BuiltinResources.FLUID, fluids);
            if (!fluids.isEmpty() && fluids.get(0) instanceof FlatFluidStorage) tanks = (FlatFluidStorage) fluids.get(0);
        }
        if (tanks != null) {
            for (int i = 0; i < tanks.getTankCount(); i++) {
                FluidStack fluid = tanks.getTankDirect(i);
                tag.setLong("Capacity" + i, tanks.getTankCapacity(i));
                if (fluid != null) {
                    tag.setString("Fluid" + i, fluid.getFluid().getName());
                    tag.setLong("Amount" + i, fluid.amount);
                }
            }
        }
        ParallelBehavior parallel = hatch.behavior(ParallelBehavior.class);
        GroupInputBehavior group = hatch.behavior(GroupInputBehavior.class);
        SmartInterfaceBehavior smart = hatch.behavior(SmartInterfaceBehavior.class);
        if (parallel != null) {
            tag.setLong("Amount", parallel.parallel());
            tag.setLong("Capacity", parallel.maxParallel());
            tag.setString("Unit", "并行");
        }
        if (group != null) tag.setString("Value", "分组 " + group.groupId());
        if (smart != null) tag.setString("Value", smart.typeKey() + "  " + smart.value());
        return tag;
    }

    void accept(NBTTagCompound tag) {
        data = tag;
        if (tag.getBoolean("Output") != (filters.mode() == GhostFilterModel.Mode.OUTPUT)) filters.toggle();
        for (int i = 0; i < filterCount; i++) {
            String key = Integer.toString(i);
            if (!tag.hasKey(key)) {
                if (filters.template(i) != null) filters.drop(i, null, "", 0);
                continue;
            }
            NBTTagCompound entry = tag.getCompoundTag(key);
            ItemStack stack = new ItemStack(entry);
            // Localized display names are resolved by the screen, never on the server.
            filters.drop(i, stack, String.valueOf(stack.getItem().getRegistryName()), entry.getInteger("Target"));
        }
    }
}
