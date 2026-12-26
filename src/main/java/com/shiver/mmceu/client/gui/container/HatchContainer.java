package com.shiver.mmceu.client.gui.container;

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
import net.minecraftforge.fluids.FluidActionResult;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.SlotItemHandler;

public final class HatchContainer extends PanelContainer {
    final TileHatch hatch;
    final HatchGuiSchema schema;
    public final GhostFilterModel<ItemStack> filters;
    final int itemSlots;
    public final int filterCount;
    NBTTagCompound data = new NBTTagCompound();
    private final Object storage;
    private final boolean readOnlyBuffer;
    private int[] bufferCounts = new int[0];

    public HatchContainer(TileHatch hatch, InventoryPlayer player) {
        super(hatch);
        this.hatch = hatch;
        schema = hatch.spec().guiSchema();
        String path = hatch.spec().id().getPath();
        readOnlyBuffer = "me_item_input".equals(path) || "me_item_output".equals(path);
        filterCount = schema.filterCount();
        filters = new GhostFilterModel<>(
                filterCount,
                hatch.maxFilterTarget(),
                16,
                hatch.ioRole() == HatchRole.OUTPUT ? GhostFilterModel.Mode.OUTPUT : GhostFilterModel.Mode.INPUT);
        StorageBehavior<?> behavior = hatch.behavior(StorageBehavior.class);
        storage = behavior == null ? null : behavior.handler();
        IItemHandlerModifiable guiHandler = hatch.guiItemHandler();
        HatchGuiSchema.Kind kind = schema.kind();
        boolean hasItemSlots = kind != HatchGuiSchema.Kind.ENERGY_BAR
                && kind != HatchGuiSchema.Kind.HEADER_BAR
                && kind != HatchGuiSchema.Kind.PARALLEL
                && kind != HatchGuiSchema.Kind.SMART;
        if (guiHandler != null && (hasItemSlots || (kind == HatchGuiSchema.Kind.GROUP && filterCount > 0))) {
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
                if (!this.mergeItemStack(stack, playerStart, total, true)) {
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

    void changeText(int index, String text) {
        SmartInterfaceBehavior smart = hatch.behavior(SmartInterfaceBehavior.class);
        if (smart == null) {
            return;
        }
        String safe = text == null ? "" : text.trim();
        if (index == 0) {
            smart.setTypeKey(safe);
        } else if (index == 1) {
            if (smart.isStringMode()) {
                smart.setString(smart.typeKey(), text == null ? "" : text);
            } else {
                try {
                    float parsed = Float.parseFloat(safe);
                    if (Float.isFinite(parsed)) {
                        smart.set(smart.typeKey(), parsed);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    void change(HatchAction.Kind kind, int index, int amount, ItemStack stack) {
        change(null, kind, index, amount, stack);
    }

    void change(@Nullable EntityPlayerMP player, HatchAction.Kind kind, int index, int amount, ItemStack stack) {
        if (kind == HatchAction.Kind.MODE) {
            if (amount == 0 || amount == 1) {
                hatch.setIoRole(amount == 0 ? HatchRole.INPUT : HatchRole.OUTPUT);
            }
        } else if (kind == HatchAction.Kind.TEMPLATE) {
            if (index < 0 || index >= filterCount || amount < 0 || amount > hatch.maxFilterTarget()) {
                return;
            }
            hatch.setFilter(index, stack, amount);
        } else if (kind == HatchAction.Kind.TANK_SCROLL) {
            if (index < 0 || index >= filterCount || (amount != 1 && amount != -1 && amount != 10 && amount != -10)) {
                return;
            }
            String path = hatch.spec().id().getPath();
            if ("me_fluid_input".equals(path)) {
                AE2Status.scrollFluid(hatch, index, amount);
            }
            if ("me_gas_input".equals(path) && isModAvailable("mekanism")) {
                MekGasStatus.scrollGas(hatch, index, amount);
            }
        } else {
            if (index == 10 && player != null) {
                interactFluidTank(player);
                return;
            }
            boolean exact = index == 1;
            int step = Integer.signum(amount);
            ParallelBehavior parallel = hatch.behavior(ParallelBehavior.class);
            GroupInputBehavior group = hatch.behavior(GroupInputBehavior.class);
            SmartInterfaceBehavior smart = hatch.behavior(SmartInterfaceBehavior.class);
            if (index == 2) {
                if (smart != null) {
                    float decoded = Float.intBitsToFloat(amount);
                    if (Float.isFinite(decoded)) {
                        smart.set(smart.typeKey(), decoded);
                    }
                }
                return;
            }
            if (index == 3) {
                if (group != null) {
                    group.setIsolated(amount != 0);
                }
                return;
            }
            if (parallel != null) {
                int target = exact ? amount : parallel.parallel() + step;
                parallel.setParallel(Math.min(parallel.maxParallel(), Math.max(1, target)));
            }
            if (group != null) {
                int next = exact
                        ? Math.max(0, amount)
                        : (int) Math.min(Integer.MAX_VALUE, Math.max(0L, (long) group.groupId() + step));
                if (next != group.groupId()) {
                    hatch.resetCoalescingWindow();
                    group.setGroupId(next);
                }
            }
            if (smart != null && group == null) {
                float next = exact ? (float) amount : smart.value() + step;
                smart.set(smart.typeKey(), next);
            }
        }
    }

    private void interactFluidTank(EntityPlayerMP player) {
        FlatFluidStorage tanks = hatch.manualTank();
        if (tanks == null) {
            return;
        }
        if (interactFluidTank(tanks, player.inventory, player)) {
            player.updateHeldItem();
        }
    }

    static boolean interactFluidTank(FlatFluidStorage tanks, InventoryPlayer inventory, @Nullable EntityPlayer player) {
        ItemStack carried = inventory.getItemStack();
        if (carried.isEmpty() || FluidUtil.getFluidHandler(carried) == null) {
            return false;
        }
        ItemStack single = carried.copy();
        single.setCount(1);
        FluidActionResult result = FluidUtil.tryEmptyContainer(single, tanks, Integer.MAX_VALUE, player, true);
        if (!result.isSuccess()) {
            result = FluidUtil.tryFillContainer(single, tanks, Integer.MAX_VALUE, player, true);
        }
        if (!result.isSuccess()) {
            return false;
        }
        ItemStack out = result.getResult();
        if (carried.getCount() == 1) {
            inventory.setItemStack(out);
        } else {
            ItemStack remaining = carried.copy();
            remaining.shrink(1);
            inventory.setItemStack(remaining);
            if (!out.isEmpty() && !inventory.addItemStackToInventory(out) && player != null) {
                player.dropItem(out, false);
            }
        }
        return true;
    }

    private static boolean isModAvailable(String modId) {
        try {
            return Loader.isModLoaded(modId);
        } catch (NullPointerException uninitializedLoader) {
            return true;
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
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
        LongEnergyStorage energy = hatch.findStorageHandler(LongEnergyStorage.class);
        ResourceHandler.Gauge gauge = energy != null ? null : hatch.findStorageHandler(ResourceHandler.Gauge.class);
        if (energy != null) {
            tag.setLong("Amount", energy.getEnergyLong());
            tag.setLong("Capacity", energy.getCapacityLong());
            tag.setString("Unit", "FE");
        } else if (gauge != null) {
            tag.setLong("Amount", gauge.amount());
            tag.setLong("Capacity", gauge.capacity());
            tag.setString("Unit", gauge.unit());
        }
        FlatFluidStorage tanks = hatch.findStorageHandler(FlatFluidStorage.class);
        if (tanks == null && schema.kind() == HatchGuiSchema.Kind.GROUP) {
            java.util.List<net.minecraftforge.fluids.capability.IFluidHandler> fluids = new java.util.ArrayList<>();
            hatch.collectResourceHandlers(com.shiver.mmceu.hatch.resource.BuiltinResources.FLUID, fluids);
            if (!fluids.isEmpty() && fluids.get(0) instanceof FlatFluidStorage) {
                tanks = (FlatFluidStorage) fluids.get(0);
            }
        }
        if (tanks != null) {
            tag.setInteger("TankCount", tanks.getTankCount());
            for (int i = 0; i < tanks.getTankCount(); i++) {
                FluidStack fluid = tanks.getTankDirect(i);
                tag.setLong("Capacity" + i, tanks.getTankCapacity(i));
                if (fluid != null) {
                    tag.setString("Fluid" + i, fluid.getFluid().getName());
                    tag.setLong("Amount" + i, fluid.amount);
                }
            }
        }
        String specPath = hatch.spec().id().getPath();
        if ((specPath.contains("gas") || specPath.startsWith("fluid_")) && isModAvailable("mekanism")) {
            try {
                MekGasStatus.append(hatch, tag);
            } catch (LinkageError | RuntimeException ignored) {
            }
        }
        ParallelBehavior parallel = hatch.behavior(ParallelBehavior.class);
        GroupInputBehavior group = hatch.behavior(GroupInputBehavior.class);
        SmartInterfaceBehavior smart = hatch.behavior(SmartInterfaceBehavior.class);
        if (parallel != null) {
            tag.setLong("Amount", parallel.parallel());
            tag.setLong("Capacity", parallel.maxParallel());
            tag.setInteger("Parallel", parallel.parallel());
            tag.setInteger("MaxParallel", parallel.maxParallel());
            tag.setString("UnitKey", "gui.hatch.unit.parallel");
        }
        if (group != null) {
            tag.setInteger("GroupId", group.groupId());
            tag.setBoolean("GroupIsolated", group.isolated());
            tag.setString("ValueKey", "gui.hatch.group_id");
        }
        if (smart != null) {
            tag.setString("SmartType", smart.typeKey() == null ? "" : smart.typeKey());
            tag.setDouble("SmartValue", smart.value());
            tag.setBoolean("SmartStringMode", smart.isStringMode());
            tag.setString("SmartStringValue", smart.stringValue() == null ? "" : smart.stringValue());
            String displayVal = smart.isStringMode() ? smart.stringValue() : Float.toString(smart.value());
            tag.setString("Value", smart.typeKey() + "  " + displayVal);
        }
        if (index != null
                && (schema.kind() == HatchGuiSchema.Kind.UPGRADES || schema.kind() == HatchGuiSchema.Kind.SMART)) {
            appendBindings(tag, index, smart);
        }
        if (specPath.startsWith("me_")) {
            try {
                AE2Status.append(hatch, tag);
            } catch (LinkageError | RuntimeException ignored) {
            }
        }
        return tag;
    }

    private void appendBindings(NBTTagCompound tag, WorldStructureIndex index, @Nullable SmartInterfaceBehavior smart) {
        BlockPos pos = hatch.getPos();
        var hosts = index.getAtBlock(pos.getX(), pos.getY(), pos.getZ());
        NBTTagList machines = new NBTTagList();
        if (hosts != null) {
            for (var host : hosts) {
                if (!(host instanceof StructureHandle handle) || !handle.isBoundHatch(hatch)) {
                    continue;
                }
                var definition = handle.definition;
                String coordinates = handle.originX() + ", " + handle.originY() + ", " + handle.originZ();
                if (smart == null) {
                    NBTTagCompound entry = new NBTTagCompound();
                    entry.setString("Id", definition.meta.id.toString());
                    entry.setString("Name", definition.meta.localizedName());
                    entry.setString("Pos", coordinates);
                    machines.appendTag(entry);
                } else {
                    MachineBehaviorSpec.SmartInfo info = definition.behavior.smartInfo.get(smart.typeKey());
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
        if (smart == null) {
            tag.setTag("BoundMachines", machines);
        }
    }

    private static final class MekGasStatus {
        static void scrollGas(TileHatch hatch, int index, int steps) {
            com.shiver.mmceu.compat.ae2.bus.MEGasTransferBehavior transfer =
                    hatch.behavior(com.shiver.mmceu.compat.ae2.bus.MEGasTransferBehavior.class);
            if (transfer == null) {
                return;
            }
            mekanism.api.gas.GasStack filter = transfer.getGasFilter(index);
            if (filter == null) {
                return;
            }
            filter.amount = GhostFilterModel.adjustMillibuckets(filter.amount, steps, Math.abs(steps) == 10);
            hatch.updateFilterTarget(index, filter.amount);
            transfer.setGasFilter(index, filter);
        }

        static void append(TileHatch hatch, NBTTagCompound tag) {
            com.shiver.mmceu.compat.mekanism.FlatGasStorage gasStorage =
                    hatch.findStorageHandler(com.shiver.mmceu.compat.mekanism.FlatGasStorage.class);
            if (gasStorage != null) {
                tag.setInteger("TankCount", gasStorage.getTankCount());
                for (int i = 0; i < gasStorage.getTankCount(); i++) {
                    tag.setLong("Capacity" + i, gasStorage.getCapacity());
                    mekanism.api.gas.GasStack gs = gasStorage.getTank(i);
                    if (gs != null && gs.getGas() != null && gs.amount > 0) {
                        tag.setString("Gas" + i, gs.getGas().getName());
                        tag.setLong("Amount" + i, gs.amount);
                    }
                }
            }
            if (isModAvailable("appliedenergistics2")) {
                com.shiver.mmceu.compat.ae2.bus.MEGasTransferBehavior gasTransfer =
                        hatch.behavior(com.shiver.mmceu.compat.ae2.bus.MEGasTransferBehavior.class);
                if (gasTransfer != null) {
                    for (int i = 0; i < 9; i++) {
                        mekanism.api.gas.GasStack f = gasTransfer.getGasFilter(i);
                        if (f != null && f.getGas() != null) {
                            tag.setString("GasFilter" + i, f.getGas().getName());
                            tag.setInteger("GasFilterAmt" + i, f.amount);
                        }
                    }
                }
            }
        }
    }

    private static final class PatternGasStatus {
        static void append(com.shiver.mmceu.compat.ae2.pattern.PatternSlotTable table, NBTTagCompound tag) {
            NBTTagList out = new NBTTagList();
            appendBuffer(table.existingGases(), out);
            for (int i = 0; i < table.size() && out.tagCount() < 128; i++) {
                com.shiver.mmceu.compat.ae2.pattern.PatternSlotTable.SlotBuffer slot = table.get(i);
                if (slot != null) {
                    appendBuffer(slot.gasStorage(), out);
                }
            }
            if (!out.isEmpty()) {
                tag.setTag("CachedGases", out);
            }
        }

        private static void appendBuffer(
                @Nullable com.shiver.mmceu.compat.ae2.pattern.PatternGasBuffer buffer, NBTTagList out) {
            if (buffer == null) {
                return;
            }
            java.util.List<com.shiver.mmceu.compat.mekanism.FlatGasStorage> stores = new java.util.ArrayList<>(1);
            buffer.collectIfGas(com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin.GAS, stores);
            for (com.shiver.mmceu.compat.mekanism.FlatGasStorage store : stores) {
                for (int i = 0; i < store.getTankCount() && out.tagCount() < 128; i++) {
                    mekanism.api.gas.GasStack stack = store.getTank(i);
                    if (stack == null || stack.getGas() == null || stack.amount <= 0) {
                        continue;
                    }
                    NBTTagCompound entry = new NBTTagCompound();
                    entry.setString("GasName", stack.getGas().getName());
                    entry.setInteger("Amount", stack.amount);
                    out.appendTag(entry);
                }
            }
        }
    }

    private static final class AE2Status {
        static void scrollFluid(TileHatch hatch, int index, int steps) {
            com.shiver.mmceu.compat.ae2.bus.MEHatchTransferBehavior transfer =
                    hatch.behavior(com.shiver.mmceu.compat.ae2.bus.MEHatchTransferBehavior.class);
            if (transfer == null || transfer.fluidFilters() == null) {
                return;
            }
            FluidStack filter = transfer.fluidFilters().getTankDirect(index);
            if (filter == null) {
                return;
            }
            int target = GhostFilterModel.adjustMillibuckets(filter.amount, steps, Math.abs(steps) == 10);
            hatch.updateFilterTarget(index, target);
            transfer.setFluidFilter(index, new FluidStack(filter, target));
        }

        static void append(TileHatch hatch, NBTTagCompound tag) {
            com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior provider =
                    hatch.behavior(com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior.class);
            if (provider != null) {
                tag.setInteger("PatternMode", provider.state().mode().ordinal());
                tag.setBoolean("PatternReturning", provider.state().returning());
                NBTTagList cachedItems = new NBTTagList();
                NBTTagList cachedFluids = new NBTTagList();
                com.shiver.mmceu.compat.ae2.pattern.PatternSlotTable table = provider.table();
                appendItems(table.existingItems(), cachedItems);
                appendFluids(table.existingFluids(), cachedFluids);
                for (int i = 0; i < table.size(); i++) {
                    com.shiver.mmceu.compat.ae2.pattern.PatternSlotTable.SlotBuffer buf = table.get(i);
                    if (buf != null) {
                        appendItems(buf.itemStorage(), cachedItems);
                        appendFluids(buf.fluidStorage(), cachedFluids);
                    }
                }
                if (!cachedItems.isEmpty()) {
                    tag.setTag("CachedItems", cachedItems);
                }
                if (!cachedFluids.isEmpty()) {
                    tag.setTag("CachedFluids", cachedFluids);
                }
                if (isModAvailable("mekanism")) {
                    PatternGasStatus.append(table, tag);
                }
            }
            com.shiver.mmceu.compat.ae2.bus.MEHatchTransferBehavior transfer =
                    hatch.behavior(com.shiver.mmceu.compat.ae2.bus.MEHatchTransferBehavior.class);
            if (transfer != null && transfer.fluidFilters() != null) {
                FlatFluidStorage filters = transfer.fluidFilters();
                for (int i = 0; i < filters.getTankCount(); i++) {
                    FluidStack filter = filters.getTankDirect(i);
                    if (filter == null) {
                        continue;
                    }
                    tag.setString("FluidFilter" + i, filter.getFluid().getName());
                    tag.setInteger("FluidFilterAmt" + i, filter.amount);
                    if (filter.tag != null) {
                        tag.setTag("FluidFilterTag" + i, filter.tag.copy());
                    }
                }
            }
            if (transfer != null && hatch.spec().role() == HatchRole.OUTPUT) {
                tag.setInteger("MEOutputStackSize", transfer.outputMaxStackSize());
            }
            com.shiver.mmceu.compat.ae2.MEGridNodeBehavior node =
                    hatch.behavior(com.shiver.mmceu.compat.ae2.MEGridNodeBehavior.class);
            if (node != null) {
                tag.setBoolean("MEOnline", node.online());
            }
        }

        private static void appendItems(@Nullable com.shiver.mmceu.hatch.storage.FlatItemStorage inv, NBTTagList out) {
            if (inv == null) {
                return;
            }
            for (int i = 0; i < inv.getSlots() && out.tagCount() < 128; i++) {
                ItemStack stack = inv.getSlotDirect(i);
                if (stack.isEmpty()) {
                    continue;
                }
                NBTTagCompound entry = stack.writeToNBT(new NBTTagCompound());
                entry.setByte("Count", (byte) 1);
                entry.setInteger("RealCount", stack.getCount());
                out.appendTag(entry);
            }
        }

        private static void appendFluids(@Nullable FlatFluidStorage tanks, NBTTagList out) {
            if (tanks == null) {
                return;
            }
            for (int i = 0; i < tanks.getTankCount() && out.tagCount() < 128; i++) {
                FluidStack fluid = tanks.getTankDirect(i);
                if (fluid == null || fluid.amount <= 0) {
                    continue;
                }
                NBTTagCompound entry = new NBTTagCompound();
                entry.setString("FluidName", fluid.getFluid().getName());
                entry.setInteger("Amount", fluid.amount);
                out.appendTag(entry);
            }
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
