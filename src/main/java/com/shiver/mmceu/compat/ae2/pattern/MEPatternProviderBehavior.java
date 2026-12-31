package com.shiver.mmceu.compat.ae2.pattern;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.IsolatedSlotProvider;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.bus.MEHatchTransferBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

public final class MEPatternProviderBehavior implements HatchBehavior, IsolatedSlotProvider {
    private final PatternBlockingStateMachine state = new PatternBlockingStateMachine();
    private HatchContext host;
    private PatternSlotTable table;
    private MEGridNodeBehavior node;
    private boolean flushing;
    private long lastIsolatedSig, lastLayoutVersion;

    @Override
    public MEPatternProviderBehavior newInstance() {
        return new MEPatternProviderBehavior();
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
        node = ctx.behavior(MEGridNodeBehavior.class);
        table = new PatternSlotTable(PatternSlotTable.DEFAULT_SLOTS, this::changed, node::notifyPatternsChanged);
    }

    public PatternSlotTable table() {
        return table;
    }

    @Override
    public net.minecraft.util.math.BlockPos providerPosition() {
        return host == null ? null : host.pos();
    }

    @Override
    public void onCraftCompleted() {
        if (state.completeCraft()) host.notifyContentChanged(ResourceMask.CONTROL);
    }

    public PatternBlockingStateMachine state() {
        return state;
    }

    private void changed(int mask) {
        if (mask == ResourceMask.CONTROL) {
            return;
        }
        if (table.isEmpty()) {
            if (state.mode() == PatternBlockingStateMachine.Mode.ISOLATED) {
                if (state.returning()) {
                    state.onResidualReturned();
                }
            } else {
                state.onBuffersEmpty();
            }
        }
        long sig = isolatedOccupancySignature();
        if (sig != lastIsolatedSig || sig != 0 && lastLayoutVersion != table.layoutVersion()) {
            lastIsolatedSig = sig;
            lastLayoutVersion = table.layoutVersion();
            mask |= ResourceMask.CONTROL;
            if (host instanceof com.shiver.mmceu.hatch.TileHatch hatch) {
                hatch.resetCoalescingWindow();
            }
        }
        host.notifyContentChanged(mask);
    }

    public boolean setMode(PatternBlockingStateMachine.Mode mode) {
        if (mode == state.mode()) {
            return true;
        }
        if (!table.isEmpty() && !flushResidualsToNetwork()) {
            return false;
        }
        state.setMode(mode);
        lastIsolatedSig = isolatedOccupancySignature();
        if (host instanceof com.shiver.mmceu.hatch.TileHatch hatch) {
            hatch.resetCoalescingWindow();
        }
        host.notifyContentChanged(ResourceMask.CONTROL);
        return true;
    }

    public boolean pushPattern(int slot, String key, List<ItemStack> items, List<FluidStack> fluids) {
        return pushPattern(slot, key, items, fluids, Collections.emptyList());
    }

    public boolean pushPattern(int slot, String key, List<ItemStack> items, List<FluidStack> fluids, List<?> gases) {
        if (!node.online() || flushing || !Objects.equals(table.pattern(slot), key)) {
            return false;
        }
        if (!state.canAcceptPush(slot, key, table.isSlotEmpty(slot), table.isEmpty())) {
            return false;
        }
        boolean isolated = state.mode() == PatternBlockingStateMachine.Mode.ISOLATED;
        boolean[] accepted = {false};
        host.batchChanges(() -> {
            accepted[0] = table.push(slot, isolated, items, fluids, gases);
            if (accepted[0]) {
                state.onPatternPushed(slot, key);
                if (state.busy()) host.notifyContentChanged(ResourceMask.CONTROL);
                if (host instanceof com.shiver.mmceu.hatch.TileHatch hatch) {
                    hatch.resetCoalescingWindow();
                }
            }
        });
        return accepted[0];
    }

    public boolean flushResidualsToNetwork() {
        if (flushing) {
            return false;
        }
        if (table.isEmpty()) {
            boolean resetLock = state.busy() || state.returning();
            state.onResidualReturned();
            if (resetLock) host.notifyContentChanged(ResourceMask.CONTROL);
            return true;
        }
        if (!node.online()) {
            return false;
        }
        MEHatchTransferBehavior transfer = host.behavior(MEHatchTransferBehavior.class);
        flushing = true;
        try {
            host.batchChanges(() -> {
                boolean wasReturning = state.returning();
                state.requestReturnResidual();
                transfer.flush(table.existingItems(), table.existingFluids());
                transfer.flushGas(table.existingGases());
                for (int i = 0; i < table.size(); i++) {
                    PatternSlotTable.SlotBuffer buffer = table.get(i);
                    if (buffer != null) {
                        transfer.flush(buffer.itemStorage(), buffer.fluidStorage());
                        transfer.flushGas(buffer.gasStorage());
                    }
                }
                if (table.isEmpty()) {
                    state.onResidualReturned();
                }
                if (!wasReturning || !state.returning()) {
                    host.notifyContentChanged(ResourceMask.CONTROL);
                }
            });
            return table.isEmpty();
        } finally {
            flushing = false;
        }
    }

    @Override
    public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {
        if (type == BuiltinResources.ITEM) {
            out.add(type.handlerClass().cast(table.sharedItemHandler()));
        }
        if (type == BuiltinResources.FLUID) {
            out.add(type.handlerClass().cast(table.sharedFluids()));
        }
        PatternGasBuffer gases = table.existingGases();
        if (gases != null) {
            gases.collectIfGas(type, out);
        }
    }

    @Override
    public boolean isIsolatedMode() {
        return state.mode() == PatternBlockingStateMachine.Mode.ISOLATED;
    }

    @Override
    public int isolatedSlotCount() {
        return table.size();
    }

    @Override
    public boolean hasIsolatedSlotContent(int slot) {
        return slot >= 0 && slot < table.size() && !table.isSlotEmpty(slot);
    }

    @Override
    public long isolatedOccupancySignature() {
        if (!isIsolatedMode()) {
            return 0L;
        }
        long sig = 1L << 62;
        int limit = Math.min(table.size(), 60);
        for (int i = 0; i < limit; i++) {
            if (!table.isSlotEmpty(i)) {
                sig |= 1L << i;
            }
        }
        return sig;
    }

    @Override
    public long isolatedLayoutVersion() {
        return table.layoutVersion();
    }

    @Override
    public <H> void collectIsolatedSlotHandlers(int index, ResourceType<?, ?, H> type, List<H> out) {
        PatternSlotTable.SlotBuffer slot = index >= 0 && index < table.size() ? table.get(index) : null;
        if (slot != null && isIsolatedMode()) {
            if (type == BuiltinResources.ITEM && slot.itemStorage() != null) {
                out.add(type.handlerClass().cast(slot.itemStorage()));
            }
            if (type == BuiltinResources.FLUID && slot.fluidStorage() != null) {
                out.add(type.handlerClass().cast(slot.fluidStorage()));
            }
            if (slot.gasStorage() != null) {
                slot.gasStorage().collectIfGas(type, out);
            }
        }
    }

    public <H> void collectSlotHandlers(int index, ResourceType<?, ?, H> type, List<H> out) {
        collectIsolatedSlotHandlers(index, type, out);
        collectResourceHandlers(host, type, out);
    }

    @Override
    public void onControllerRecipeStarted(int isolatedSlot) {
        if (isolatedSlot >= 0) {
            state.onRecipeStarted(isolatedSlot);
        }
    }

    @Override
    public void onControllerRecipeFinished(int isolatedSlot) {
        if (isolatedSlot >= 0) {
            state.onRecipeFinished(isolatedSlot);
        }
    }

    @Override
    public void onControllerIdle() {
        state.onMachineCompleted();
        if (table.isEmpty() && state.mode() != PatternBlockingStateMachine.Mode.ISOLATED) {
            state.onBuffersEmpty();
        }
    }

    @Override
    public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
        tag.setInteger("PatternMode", state.mode().ordinal());
        tag.setBoolean("PatternReturning", state.returning());
        NBTTagList cachedItems = new NBTTagList();
        NBTTagList cachedFluids = new NBTTagList();
        NBTTagList cachedGases = new NBTTagList();
        appendCachedItems(table.existingItems(), cachedItems);
        appendCachedFluids(table.existingFluids(), cachedFluids);
        if (table.existingGases() != null) {
            table.existingGases().appendCachedGases(cachedGases, 128);
        }
        for (int i = 0; i < table.size(); i++) {
            PatternSlotTable.SlotBuffer buf = table.get(i);
            if (buf != null) {
                appendCachedItems(buf.itemStorage(), cachedItems);
                appendCachedFluids(buf.fluidStorage(), cachedFluids);
                if (buf.gasStorage() != null && cachedGases.tagCount() < 128) {
                    buf.gasStorage().appendCachedGases(cachedGases, 128);
                }
            }
        }
        if (!cachedItems.isEmpty()) {
            tag.setTag("CachedItems", cachedItems);
        }
        if (!cachedFluids.isEmpty()) {
            tag.setTag("CachedFluids", cachedFluids);
        }
        if (!cachedGases.isEmpty()) {
            tag.setTag("CachedGases", cachedGases);
        }
    }

    private static void appendCachedItems(@Nullable FlatItemStorage inv, NBTTagList out) {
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

    private static void appendCachedFluids(@Nullable FlatFluidStorage tanks, NBTTagList out) {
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

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        tag.setTag("Patterns", table.writeToNbt());
        state.writeToNbt(tag);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        table.readFromNbt(tag.getCompoundTag("Patterns"));
        state.readFromNbt(tag);
        if (table.isEmpty()) {
            state.onBuffersEmpty();
        }
    }
}
