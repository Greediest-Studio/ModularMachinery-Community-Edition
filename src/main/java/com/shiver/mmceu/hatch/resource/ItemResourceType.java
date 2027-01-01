package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import io.netty.buffer.ByteBuf;
import java.util.function.Consumer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

public final class ItemResourceType extends BaseResourceType<Integer, ItemRequirementStack, IItemHandler>
        implements CycleResource<IItemHandler, ItemRequirementStack> {
    public ItemResourceType() {
        super("item", IItemHandler.class);
    }

    @Override
    public void debits(IItemHandler handler, TransactionLog tx, Debits out) {
        ItemAction action = tx.find(handler, ItemAction.class);
        if (action == null) {
            return;
        }
        for (Slot slot : action.slots) {
            if (slot == null || slot.damaged) {
                continue;
            }
            int used = slot.original.getCount() - slot.remainingInput;
            if (used > 0) {
                out.add(
                        slot.index,
                        new ItemRequirementStack(
                                slot.original.getItem(),
                                slot.original.getItemDamage(),
                                slot.original.getTagCompound(),
                                1),
                        used);
            }
        }
    }

    @Override
    public NBTTagCompound writeKey(ItemRequirementStack stack) {
        return stack.output(1).serializeNBT();
    }

    @Override
    public ItemRequirementStack readKey(NBTTagCompound tag) {
        ItemStack stack = new ItemStack(tag);
        return stack.isEmpty()
                ? null
                : new ItemRequirementStack(stack.getItem(), stack.getItemDamage(), stack.getTagCompound(), 1);
    }

    @Override
    public int restore(IItemHandler handler, int index, ItemRequirementStack stack, int amount, TransactionLog tx) {
        if (index < 0 || index >= handler.getSlots()) {
            return 0;
        }
        ItemAction action = tx.find(handler, ItemAction.class);
        if (action == null) {
            action = new ItemAction(handler);
            tx.record(action);
        }
        Slot slot = action.slots[index];
        if (slot == null) {
            action.slots[index] = slot = new Slot(handler, index, peek(handler, index));
            tx.record(slot);
        }
        ItemStack product = stack.output(1);
        if (slot.count > 0 && !ItemHandlerHelper.canItemStacksStack(slot.kind, product)) {
            return 0;
        }
        return slot.stage(product, amount, true);
    }

    @Override
    public ResourceTopFormatter<IItemHandler> topFormatter() {
        return (h, out) -> {
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (!s.isEmpty()) {
                    out.accept(s.getItem().getRegistryName() + ":" + s.getMetadata() + " ×" + s.getCount());
                }
            }
        };
    }

    @Override
    protected long amount(ItemRequirementStack stack) {
        return stack.amount();
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(IItemHandler handler) {
        return handler instanceof FlatItemStorage;
    }

    @Override
    public void collectIndexKeys(ItemRequirementStack stack, Consumer<Integer> sink) {
        if (!stack.alternatives().isEmpty()) {
            for (ItemRequirementStack option : stack.alternatives()) {
                collectIndexKeys(option, sink);
            }
        } else if (stack.oreName() == null) {
            sink.accept(FlatItemStorage.key(stack.item(), stack.meta()));
        } else {
            stack.oreMembership().forEachKey(sink::accept);
        }
    }

    @Override
    public ItemLedger createLedgerView() {
        return new ItemLedger();
    }

    private static ItemStack peek(IItemHandler handler, int slot) {
        return handler instanceof FlatItemStorage
                ? ((FlatItemStorage) handler).getSlotDirect(slot)
                : handler.getStackInSlot(slot);
    }

    @Override
    public void accumulateIntoLedger(IItemHandler handler, ResourceLedgerView<Integer, ItemRequirementStack> view) {
        ItemLedger ledger = (ItemLedger) view;
        if (!ledger.include(handler)) {
            return;
        }
        ledger.beginSource();
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = peek(handler, slot);
            if (stack.isEmpty()) {
                continue;
            }
            if (handler instanceof FlatItemStorage) {
                ledger.add(stack, slot);
            } else if (handler instanceof IItemHandlerModifiable || handler.isItemValid(slot, stack)) {
                ledger.add(handler.extractItem(slot, stack.getCount(), true), slot);
            }
        }
    }

    @Override
    public int computeMaxInputParallel(
            ItemRequirementStack cost, int cap, ResourceLedgerView<Integer, ItemRequirementStack> ledger) {
        return ResourceAmounts.parallel(((ItemLedger) ledger).available(cost), cost.amount(), cap);
    }

    @Override
    protected long stage(
            IItemHandler handler, ItemRequirementStack cost, long requested, boolean output, TransactionLog tx) {
        if (output && !cost.isExact()) {
            return 0;
        }
        ItemAction action = tx.find(handler, ItemAction.class);
        if (action == null) {
            action = new ItemAction(handler);
            tx.record(action);
        }
        ItemStack product = output ? cost.output(1) : ItemStack.EMPTY;
        long left = requested;
        for (int pass = 0; pass < (output ? 2 : 1) && left > 0; pass++) {
            for (int i = 0; i < action.slots.length && left > 0; i++) {
                Slot slot = action.slots[i];
                ItemStack current = slot == null ? peek(handler, i) : slot.kind;
                int count = slot == null ? current.getCount() : slot.count;
                if (output) {
                    if ((count == 0) != (pass == 1)) {
                        continue;
                    }
                    if (count != 0 && !ItemHandlerHelper.canItemStacksStack(current, product)) {
                        continue;
                    }
                } else if (count == 0
                        || !cost.matches(
                                FlatItemStorage.key(current.getItem(), current.getMetadata()),
                                current.getTagCompound())) {
                    continue;
                }

                if (slot == null) {
                    slot = new Slot(handler, i, current);
                    action.slots[i] = slot;
                    tx.record(slot);
                }
                left -= slot.stage(product, ResourceAmounts.narrow(left), output);
            }
        }
        return requested - left;
    }

    public void insertAvailable(
            ItemRequirementStack product, java.util.List<IItemHandler> handlers, TransactionLog tx) {
        long left = product.amount();
        for (IItemHandler handler : handlers) {
            left -= stage(handler, product, left, true, tx);
            if (left == 0) {
                break;
            }
        }
    }

    public long damage(IItemHandler handler, int index, int damage, long uses, TransactionLog tx) {
        if (!(handler instanceof IItemHandlerModifiable) || damage <= 0 || uses <= 0) {
            return 0;
        }
        ItemAction action = tx.find(handler, ItemAction.class);
        if (action == null) {
            action = new ItemAction(handler);
            tx.record(action);
        }
        Slot slot = action.slots[index];
        if (slot == null) {
            action.slots[index] = slot = new Slot(handler, index, peek(handler, index));
            tx.record(slot);
        }
        if (!slot.kind.isItemStackDamageable() || slot.remainingInput == 0) {
            return 0;
        }
        if (!slot.damaged) {
            slot.kind = slot.kind.copy();
            slot.damaged = true;
        }
        long left = uses;
        while (slot.remainingInput > 0 && left > 0) {
            long remaining = (long) slot.kind.getMaxDamage() - slot.kind.getItemDamage();
            long untilBreak = Math.max(1, (remaining + damage - 1) / damage);
            if (left < untilBreak) {
                slot.kind.setItemDamage((int) (slot.kind.getItemDamage() + left * damage));
                left = 0;
            } else {
                slot.count--;
                slot.remainingInput--;
                slot.kind.setItemDamage(0);
                left -= untilBreak;
            }
        }
        return uses - left;
    }

    public boolean reserveSlot(
            IItemHandler handler, int index, ItemRequirementStack cost, int count, TransactionLog tx) {
        ItemStack current = peek(handler, index);
        if (current.isEmpty()
                || !cost.matches(
                        FlatItemStorage.key(current.getItem(), current.getMetadata()), current.getTagCompound())) {
            return false;
        }
        ItemAction action = tx.find(handler, ItemAction.class);
        if (action == null) {
            action = new ItemAction(handler);
            tx.record(action);
        }
        Slot slot = action.slots[index];
        if (slot == null) {
            action.slots[index] = slot = new Slot(handler, index, current);
            tx.record(slot);
        }
        return slot.stage(ItemStack.EMPTY, count, false) == count;
    }

    private static final class ItemAction implements TransactionLog.Action {
        private final IItemHandler handler;
        private final Slot[] slots;

        ItemAction(IItemHandler handler) {
            this.handler = handler;
            slots = new Slot[handler.getSlots()];
        }

        @Override
        public Object owner() {
            return handler;
        }

        @Override
        public void commit() {}

        @Override
        public void rollback() {}
    }

    private static final class Slot implements TransactionLog.Action {
        private final IItemHandler handler;
        private final int index;
        private final ItemStack original;
        private ItemStack kind;
        private int count;
        private int remainingInput;
        private boolean started, damaged;

        Slot(IItemHandler handler, int index, ItemStack stack) {
            this.handler = handler;
            this.index = index;
            original = handler instanceof FlatItemStorage ? stack : stack.copy();
            kind = original;
            count = original.getCount();
            remainingInput = count;
        }

        int stage(ItemStack product, int requested, boolean output) {
            int limit = handler.getSlotLimit(index);
            int moved = Math.min(requested, output ? Math.max(0, limit - count) : remainingInput);
            if (moved == 0) {
                return 0;
            }
            if (!(handler instanceof FlatItemStorage)) {
                int delta = count - original.getCount();
                if (output ? delta < 0 : delta > 0) {
                    return 0;
                }
                int already = Math.abs(delta);
                int total = already + moved;
                if (output) {
                    ItemStack rest =
                            handler.insertItem(index, ItemHandlerHelper.copyStackWithSize(product, total), true);
                    moved = Math.max(0, moved - rest.getCount());
                } else {
                    if (!(handler instanceof IItemHandlerModifiable) && !handler.isItemValid(index, original)) {
                        return 0;
                    }
                    ItemStack extracted = handler.extractItem(index, total, true);
                    if (!ItemHandlerHelper.canItemStacksStack(original, extracted)) {
                        return 0;
                    }
                    moved = Math.max(0, Math.min(moved, extracted.getCount() - already));
                }
            }
            if (output && count == 0) {
                kind = product;
            }
            if (!output) {
                remainingInput -= moved;
            }
            count += output ? moved : -moved;
            return moved;
        }

        @Override
        public void validate() {
            check(ItemStack.areItemStacksEqual(original, peek(handler, index)));
            if (damaged || handler instanceof FlatItemStorage) {
                return;
            }
            int delta = count - original.getCount();
            if (delta > 0) {
                check(handler.insertItem(index, ItemHandlerHelper.copyStackWithSize(kind, delta), true)
                        .isEmpty());
            }
            if (delta < 0) {
                check(handler.extractItem(index, -delta, true).getCount() == -delta);
            }
        }

        @Override
        public void commit() {
            validate();
            started = true;
            if (damaged || handler instanceof FlatItemStorage) {
                ItemStack replacement = ItemHandlerHelper.copyStackWithSize(kind, count);
                ((IItemHandlerModifiable) handler).setStackInSlot(index, replacement);
                if (damaged) {
                    check(ItemStack.areItemStacksEqual(replacement, peek(handler, index)));
                }
                return;
            }
            int delta = count - original.getCount();
            if (delta > 0) {
                check(handler.insertItem(index, ItemHandlerHelper.copyStackWithSize(kind, delta), false)
                        .isEmpty());
            }
            if (delta < 0) {
                ItemStack extracted = handler.extractItem(index, -delta, false);
                check(extracted.getCount() == -delta && ItemHandlerHelper.canItemStacksStack(original, extracted));
            }
        }

        @Override
        public void rollback() {
            if (!started) {
                return;
            }
            ItemStack actual = peek(handler, index);
            if (ItemStack.areItemStacksEqual(actual, original)) {
                return;
            }
            if (handler instanceof IItemHandlerModifiable) {
                ((IItemHandlerModifiable) handler).setStackInSlot(index, original.copy());
            } else {
                int delta = actual.getCount() - original.getCount();
                if (delta > 0) {
                    check(handler.extractItem(index, delta, false).getCount() == delta);
                }
                if (delta < 0) {
                    check(handler.insertItem(index, ItemHandlerHelper.copyStackWithSize(original, -delta), false)
                            .isEmpty());
                }
            }
            check(ItemStack.areItemStacksEqual(original, peek(handler, index)));
        }
    }

    private static Item item(ResourceLocation id) {
        Item item = Item.REGISTRY.getObject(id);
        if (item == null || item == Items.AIR) {
            throw new IllegalArgumentException("Unknown item " + id);
        }
        return item;
    }

    @Override
    public void writeStack(ByteBuf buf, ItemRequirementStack stack) {
        PacketBufUtil.writeVarLong(buf, stack.amount());
        if (!stack.alternatives().isEmpty()) {
            buf.writeByte(2);
            PacketBufUtil.writeVarLong(buf, stack.alternatives().size());
            for (ItemRequirementStack option : stack.alternatives()) {
                writeStack(buf, option);
            }
            return;
        }
        buf.writeBoolean(stack.oreName() != null);
        if (stack.oreName() != null) {
            PacketBufUtil.writeUtf8(buf, stack.oreName());
        } else {
            PacketBufUtil.writeResourceLocation(buf, stack.item().getRegistryName());
            buf.writeShort(stack.meta());
            StackTags.write(buf, stack.tag());
        }
    }

    @Override
    public ItemRequirementStack readStack(ByteBuf buf) {
        return readStack(buf, true);
    }

    private ItemRequirementStack readStack(ByteBuf buf, boolean allowChoices) {
        long amount = PacketBufUtil.readVarLong(buf);
        int kind = buf.readUnsignedByte();
        if (kind == 2 && allowChoices) {
            long n = PacketBufUtil.readVarLong(buf);
            if (n < 1 || n > buf.readableBytes() / 2) {
                throw new IllegalArgumentException("Invalid alternatives");
            }
            java.util.List<ItemRequirementStack> choices = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) {
                choices.add(readStack(buf, false));
            }
            return new ItemRequirementStack(choices, amount);
        }
        if (kind == 1) {
            return new ItemRequirementStack(PacketBufUtil.readUtf8(buf), amount);
        }
        if (kind != 0) {
            throw new IllegalArgumentException("Invalid item kind");
        }
        return new ItemRequirementStack(
                item(PacketBufUtil.readResourceLocation(buf)), buf.readUnsignedShort(), StackTags.read(buf), amount);
    }
}
