package com.shiver.mmceu.compat.ae2;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

import java.util.List;
import java.util.Objects;

/** Processing patterns only. Isolated recipe searches must ask for one slot at a time. */
public final class MEPatternProviderBehavior implements HatchBehavior {
    private final PatternBlockingStateMachine state = new PatternBlockingStateMachine();
    private HatchContext host;
    private PatternSlotTable table;
    private MEGridNodeBehavior node;
    private boolean flushing;

    @Override public MEPatternProviderBehavior newInstance() { return new MEPatternProviderBehavior(); }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
        node = ctx.behavior(MEGridNodeBehavior.class);
        table = new PatternSlotTable(PatternSlotTable.DEFAULT_SLOTS, this::changed, node::notifyPatternsChanged);
    }

    public PatternSlotTable table() { return table; }
    public PatternBlockingStateMachine state() { return state; }

    private void changed(int mask) {
        if (mask == ResourceMask.CONTROL) return; // The grid node publishes pattern changes.
        if (table.isEmpty()) state.onBuffersEmpty();
        host.notifyContentChanged(mask);
    }

    public boolean setMode(PatternBlockingStateMachine.Mode mode) {
        if (mode == state.mode()) return true;
        if (!table.isEmpty() && !flushResidualsToNetwork()) return false;
        state.setMode(mode);
        host.notifyContentChanged(ResourceMask.CONTROL);
        return true;
    }

    public boolean pushPattern(int slot, String key, List<ItemStack> items, List<FluidStack> fluids) {
        if (!node.online() || flushing || !Objects.equals(table.pattern(slot), key)) return false;
        if (!state.canAcceptPush(slot, key, table.isSlotEmpty(slot), table.isEmpty())) return false;
        boolean isolated = state.mode() == PatternBlockingStateMachine.Mode.ISOLATED;
        boolean[] accepted = {false};
        host.batchChanges(() -> {
            accepted[0] = table.push(slot, isolated, items, fluids);
            if (accepted[0]) state.onPatternPushed(slot, key);
        });
        return accepted[0];
    }

    public boolean flushResidualsToNetwork() {
        if (flushing) return false;
        if (table.isEmpty()) {
            state.onResidualReturned();
            return true;
        }
        if (!node.online()) return false;
        MEHatchTransferBehavior transfer = host.behavior(MEHatchTransferBehavior.class);
        flushing = true;
        try {
            host.batchChanges(() -> {
                boolean wasReturning = state.returning();
                state.requestReturnResidual();
                transfer.flush(table.existingItems(), table.existingFluids());
                for (int i = 0; i < table.size(); i++) {
                    PatternSlotTable.SlotBuffer buffer = table.get(i);
                    if (buffer != null) transfer.flush(buffer.itemStorage(), buffer.fluidStorage());
                }
                if (table.isEmpty()) state.onResidualReturned();
                if (!wasReturning || !state.returning()) host.notifyContentChanged(ResourceMask.CONTROL);
            });
            return table.isEmpty();
        } finally {
            flushing = false;
        }
    }

    @Override
    public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {
        if (type == BuiltinResources.ITEM) out.add(type.handlerClass().cast(table.sharedItemHandler()));
        if (type == BuiltinResources.FLUID) out.add(type.handlerClass().cast(table.sharedFluids()));
    }

    public <H> void collectSlotHandlers(int index, ResourceType<?, ?, H> type, List<H> out) {
        PatternSlotTable.SlotBuffer slot = table.get(index);
        if (slot != null && state.mode() == PatternBlockingStateMachine.Mode.ISOLATED) {
            if (type == BuiltinResources.ITEM && slot.itemStorage() != null) out.add(type.handlerClass().cast(slot.itemStorage()));
            if (type == BuiltinResources.FLUID && slot.fluidStorage() != null) out.add(type.handlerClass().cast(slot.fluidStorage()));
        }
        collectResourceHandlers(host, type, out);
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
        if (table.isEmpty()) state.onResidualReturned();
    }
}
