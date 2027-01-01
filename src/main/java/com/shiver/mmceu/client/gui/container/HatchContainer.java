package com.shiver.mmceu.client.gui.container;

import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.machine.component.StructureHandle;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.validation.StructureEventHook;
import com.shiver.mmceu.structure.validation.WorldStructureIndex;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.SlotItemHandler;

public final class HatchContainer extends PanelContainer {
    final TileHatch hatch;
    final HatchGuiSchema schema;
    public final GhostFilterModel<ItemStack> filters;
    final int itemSlots;
    public final int filterCount;
    NBTTagCompound data = new NBTTagCompound();
    private final boolean readOnlyBuffer;
    private final boolean muffler;
    private int[] bufferCounts = new int[0];

    public HatchContainer(TileHatch hatch, InventoryPlayer player) {
        super(hatch);
        this.hatch = hatch;
        schema = hatch.spec().guiSchema();
        readOnlyBuffer = hatch.spec().readOnlyGuiBuffer();
        muffler = schema.kind() == HatchGuiSchema.Kind.MUFFLER;
        filterCount = schema.filterCount();
        filters = new GhostFilterModel<>(
                filterCount,
                hatch.maxFilterTarget(),
                16,
                hatch.ioRole() == HatchRole.OUTPUT ? GhostFilterModel.Mode.OUTPUT : GhostFilterModel.Mode.INPUT);
        IItemHandlerModifiable guiHandler = hatch.guiItemHandler();
        HatchGuiSchema.Kind kind = schema.kind();
        boolean hasItemSlots = kind != HatchGuiSchema.Kind.ENERGY_BAR
                && kind != HatchGuiSchema.Kind.HEADER_BAR
                && kind != HatchGuiSchema.Kind.PARALLEL
                && kind != HatchGuiSchema.Kind.SMART;
        if (guiHandler != null && hasItemSlots) {
            int maxSlots = Math.min(guiHandler.getSlots(), filterCount);
            for (int i = 0; i < maxSlots; i++) {
                addSyncedSlot(guiHandler, i, -10000, -10000, true);
            }
        }
        IItemHandlerModifiable extraHandler = hatch.extraGuiItemHandler();
        if (extraHandler != null) {
            for (int i = 0; i < extraHandler.getSlots(); i++) {
                addSyncedSlot(extraHandler, i, -10000, -10000, false);
            }
        }
        itemSlots = inventorySlots.size();
        for (int i = 0; i < 27; i++) {
            addSlotToContainer(new Slot(player, i + 9, 8 + (i % 9) * 18, 84 + (i / 9) * 18));
        }
        for (int i = 0; i < 9; i++) {
            addSlotToContainer(new Slot(player, i, 8 + i * 18, 142));
        }
        if (muffler) {
            int[][] positions = new int[itemSlots][2];
            for (int i = 0; i < itemSlots; i++) {
                positions[i][0] = 52 + 18 * (i % schema.columns());
                positions[i][1] = 35 + 18 * (i / schema.columns());
            }
            positionOriginal(positions, 0, 8, 84 + 18 * (schema.rows() - 1));
        }
        if (hatch.getWorld() == null || hatch.getWorld().isRemote) {
            accept(status());
        }
    }

    private void addSyncedSlot(IItemHandlerModifiable handler, int index, int x, int y, boolean checkFilter) {
        addSlotToContainer(new SlotItemHandler(handler, index, x, y) {
            private ItemStack view = ItemStack.EMPTY;
            private ItemStack previous = ItemStack.EMPTY;

            @Override
            public ItemStack getStack() {
                ItemStack stored = handler.getStackInSlot(index);
                if (!ItemStack.areItemStacksEqual(previous, stored)) {
                    previous = stored.copy();
                    view = stored.copy();
                    if (readOnlyBuffer && !view.isEmpty()) {
                        view.setCount(1);
                    }
                }
                return view;
            }

            @Override
            public void onSlotChanged() {
                ItemStack stored = handler.getStackInSlot(index);
                if (!readOnlyBuffer
                        && ItemStack.areItemStacksEqual(previous, stored)
                        && !ItemStack.areItemStacksEqual(previous, view)) {
                    handler.setStackInSlot(index, view.copy());
                }
                previous = handler.getStackInSlot(index).copy();
                view = previous.copy();
                if (readOnlyBuffer && !view.isEmpty()) {
                    view.setCount(1);
                }
                super.onSlotChanged();
            }

            @Override
            public void putStack(ItemStack value) {
                if (readOnlyBuffer && (hatch.getWorld() == null || !hatch.getWorld().isRemote)) {
                    return;
                }
                handler.setStackInSlot(index, value.copy());
                view = value.copy();
                previous = view.copy();
                super.onSlotChanged();
            }

            @Override
            public boolean canTakeStack(EntityPlayer player) {
                return !readOnlyBuffer && super.canTakeStack(player);
            }

            @Override
            public ItemStack decrStackSize(int amount) {
                return readOnlyBuffer ? ItemStack.EMPTY : super.decrStackSize(amount);
            }

            @Override
            public boolean isItemValid(ItemStack stack) {
                if (readOnlyBuffer) {
                    return false;
                }
                if (stack.isEmpty() || !handler.isItemValid(index, stack)) {
                    return false;
                }
                if (!checkFilter) {
                    return true;
                }
                if (hatch.getWorld() == null || !hatch.getWorld().isRemote) {
                    return hatch.acceptsFilter(index, stack);
                }
                ItemStack filter = filters.template(index);
                return filter == null
                        || ItemStack.areItemsEqual(filter, stack) && ItemStack.areItemStackTagsEqual(filter, stack);
            }

            @Override
            public int getItemStackLimit(ItemStack stack) {
                return Math.min(handler.getSlotLimit(index), stack.getMaxStackSize());
            }

            @Override
            public boolean isEnabled() {
                return xPos >= 0;
            }
        });
    }

    public TileHatch hatch() {
        return hatch;
    }

    public HatchGuiSchema schema() {
        return schema;
    }

    public NBTTagCompound syncedData() {
        return data;
    }

    public int hatchItemSlots() {
        return itemSlots;
    }

    public int bufferCount(int index) {
        return index < bufferCounts.length ? bufferCounts[index] : 0;
    }

    @Nullable
    public ItemStack filterTemplate(int slot) {
        return slot >= 0 && slot < filterCount ? filters.template(slot) : null;
    }

    public int filterTarget(int slot) {
        if (slot < 0 || slot >= filterCount) {
            return 0;
        }
        if (schema.kind() == HatchGuiSchema.Kind.FLUID_TANKS) {
            if (data.hasKey("FluidFilterAmt" + slot)) {
                return data.getInteger("FluidFilterAmt" + slot);
            }
            if (data.hasKey("GasFilterAmt" + slot)) {
                return data.getInteger("GasFilterAmt" + slot);
            }
        }
        return filters.count(slot);
    }

    public void positionOriginal(int[][] slotCoords, int pageOffset, int invX, int invY) {
        for (int i = 0; i < itemSlots; i++) {
            Slot slot = getSlot(i);
            int local = i - pageOffset;
            if (slotCoords != null && local >= 0 && local < slotCoords.length) {
                slot.xPos = slotCoords[local][0];
                slot.yPos = slotCoords[local][1];
            } else {
                slot.xPos = -10000;
                slot.yPos = -10000;
            }
        }
        for (int i = 0; i < 27; i++) {
            Slot slot = getSlot(itemSlots + i);
            slot.xPos = invX + (i % 9) * 18;
            slot.yPos = invY + (i / 9) * 18;
        }
        for (int i = 0; i < 9; i++) {
            Slot slot = getSlot(itemSlots + 27 + i);
            slot.xPos = invX + i * 18;
            slot.yPos = invY + 58;
        }
    }

    @Override
    public ItemStack slotClick(int slotId, int button, ClickType type, EntityPlayer player) {
        if (readOnlyBuffer && slotId >= 0 && slotId < itemSlots) {
            return ItemStack.EMPTY;
        }
        return super.slotClick(slotId, button, type, player);
    }

    @Nonnull
    @Override
    public ItemStack transferStackInSlot(@Nonnull EntityPlayer playerIn, int index) {
        if (readOnlyBuffer) {
            return ItemStack.EMPTY;
        }
        ItemStack original = ItemStack.EMPTY;
        Slot slot = this.inventorySlots.get(index);
        if (slot != null && slot.getHasStack()) {
            ItemStack stack = slot.getStack();
            original = stack.copy();
            int playerStart = itemSlots;
            int hotbarStart = itemSlots + 27;
            int total = inventorySlots.size();

            if (index < itemSlots) {
                if (!this.mergeItemStack(stack, playerStart, total, muffler)) {
                    return ItemStack.EMPTY;
                }
            } else {
                boolean moved = itemSlots > 0 && this.mergeItemStack(stack, 0, itemSlots, false);
                if (!moved) {
                    if (index < hotbarStart) {
                        if (!this.mergeItemStack(stack, hotbarStart, total, false)) {
                            return ItemStack.EMPTY;
                        }
                    } else {
                        if (!this.mergeItemStack(stack, playerStart, hotbarStart, false)) {
                            return ItemStack.EMPTY;
                        }
                    }
                }
            }

            if (stack.isEmpty()) {
                slot.putStack(ItemStack.EMPTY);
            } else {
                slot.onSlotChanged();
            }
            if (stack.getCount() == original.getCount()) {
                return ItemStack.EMPTY;
            }
            slot.onTake(playerIn, stack);
        }
        return original;
    }

    void changeText(EntityPlayerMP player, int index, String text) {
        hatch.handleGuiAction(player, HatchGuiAction.setText(index, text));
    }

    void changeText(int index, String text) {
        hatch.handleGuiAction(null, HatchGuiAction.setText(index, text));
    }

    void change(HatchAction.Kind kind, int index, int amount, ItemStack stack) {
        change(null, kind, index, amount, stack);
    }

    void change(@Nullable EntityPlayerMP player, HatchAction.Kind kind, int index, int amount, ItemStack stack) {
        switch (kind) {
            case MODE -> {
                if (amount == 0 || amount == 1) {
                    hatch.setIoRole(amount == 0 ? HatchRole.INPUT : HatchRole.OUTPUT);
                }
            }
            case TEMPLATE -> {
                if (index >= 0 && index < filterCount && amount >= 0 && amount <= hatch.maxFilterTarget()) {
                    hatch.setFilter(index, stack, amount);
                }
            }
            case TANK_SCROLL -> {
                if (index >= 0
                        && index < filterCount
                        && (amount == 1 || amount == -1 || amount == 10 || amount == -10)) {
                    hatch.handleGuiAction(player, HatchGuiAction.tankScroll(index, amount));
                }
            }
            case TANK_INTERACT -> hatch.handleGuiAction(player, HatchGuiAction.tankInteract(index));
            case SET_PARALLEL -> hatch.handleGuiAction(player, HatchGuiAction.setParallel(amount));
            case SET_GROUP_ID -> hatch.handleGuiAction(player, HatchGuiAction.setGroupId(amount));
            case SET_GROUP_ISOLATED -> hatch.handleGuiAction(player, HatchGuiAction.setGroupIsolated(amount != 0));
            case SET_SMART_VALUE -> hatch.handleGuiAction(player, HatchGuiAction.setSmartValueBits(amount));
            case CONTROL -> hatch.handleGuiAction(player, translateLegacyControl(index, amount));
            default -> {}
        }
    }

    private static HatchGuiAction translateLegacyControl(int index, int amount) {
        return switch (index) {
            case 10 -> HatchGuiAction.tankInteract();
            case 2 -> HatchGuiAction.setSmartValueBits(amount);
            case 3 -> HatchGuiAction.setGroupIsolated(amount != 0);
            case 1 -> HatchGuiAction.controlExact(amount);
            default -> HatchGuiAction.controlStep(amount);
        };
    }

    static boolean interactFluidTank(FlatFluidStorage tanks, InventoryPlayer inventory, @Nullable EntityPlayer player) {
        return StorageBehavior.interactFluidTank(tanks, inventory, player);
    }

    NBTTagCompound status() {
        StructureEventHook hook = null;
        if ((schema.kind() == HatchGuiSchema.Kind.UPGRADES || schema.kind() == HatchGuiSchema.Kind.SMART)
                && hatch.getWorld() instanceof WorldServer world
                && !world.isRemote) {
            hook = StructureEventHook.get(world);
        }
        return status(hook == null ? null : hook.index());
    }

    NBTTagCompound status(@Nullable WorldStructureIndex index) {
        NBTTagCompound tag = hatch.filterData();
        tag.setBoolean("Output", hatch.ioRole() == HatchRole.OUTPUT);
        if (readOnlyBuffer) {
            int[] counts = new int[itemSlots];
            IItemHandlerModifiable items = hatch.guiItemHandler();
            if (items != null) {
                for (int i = 0; i < Math.min(itemSlots, items.getSlots()); i++) {
                    counts[i] = items.getStackInSlot(i).getCount();
                }
            }
            tag.setIntArray("BufferCounts", counts);
        }
        hatch.appendGuiStatus(tag);
        if (index != null
                && (schema.kind() == HatchGuiSchema.Kind.UPGRADES || schema.kind() == HatchGuiSchema.Kind.SMART)) {
            appendBindings(tag, index, schema.kind() == HatchGuiSchema.Kind.SMART);
        }
        return tag;
    }

    private void appendBindings(NBTTagCompound tag, WorldStructureIndex index, boolean isSmart) {
        BlockPos pos = hatch.getPos();
        var hosts = index.getAtBlock(pos.getX(), pos.getY(), pos.getZ());
        NBTTagList machines = new NBTTagList();
        String smartKey = isSmart ? tag.getString("SmartType") : "";
        if (hosts != null) {
            for (var host : hosts) {
                if (!(host instanceof StructureHandle handle) || !handle.isBoundHatch(hatch)) {
                    continue;
                }
                var definition = handle.definition;
                String coordinates = handle.originX() + ", " + handle.originY() + ", " + handle.originZ();
                if (!isSmart) {
                    NBTTagCompound entry = new NBTTagCompound();
                    entry.setString("Id", definition.meta.id.toString());
                    entry.setString("Name", definition.meta.localizedName());
                    entry.setString("Pos", coordinates);
                    machines.appendTag(entry);
                } else {
                    MachineBehaviorSpec.SmartInfo info = definition.behavior.smartInfo.get(smartKey);
                    if (info == null && tag.hasKey("SmartBoundMachine")) {
                        continue;
                    }
                    tag.setString("SmartBoundId", definition.meta.id.toString());
                    tag.setString("SmartBoundMachine", definition.meta.localizedName());
                    tag.setString("SmartBoundPos", coordinates);
                    if (info != null) {
                        tag.setString("SmartHeader", info.headerInfo);
                        tag.setString("SmartValueFmt", info.valueInfo);
                        tag.setString("SmartFooter", info.footerInfo);
                        tag.setFloat("SmartDefaultValue", info.defaultValue);
                        break;
                    }
                }
            }
        }
        if (!isSmart) {
            tag.setTag("BoundMachines", machines);
        }
    }

    void accept(NBTTagCompound tag) {
        data = tag;
        if (readOnlyBuffer) {
            bufferCounts = tag.getIntArray("BufferCounts");
        }
        if (tag.getBoolean("Output") != (filters.mode() == GhostFilterModel.Mode.OUTPUT)) {
            filters.toggle();
        }
        for (int i = 0; i < filterCount; i++) {
            String key = Integer.toString(i);
            if (!tag.hasKey(key)) {
                if (filters.template(i) != null) {
                    filters.drop(i, null, "", 0);
                }
                continue;
            }
            NBTTagCompound entry = tag.getCompoundTag(key);
            ItemStack stack = new ItemStack(entry);
            filters.drop(i, stack, String.valueOf(stack.getItem().getRegistryName()), entry.getInteger("Target"));
        }
    }
}
