package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import java.util.Arrays;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

public final class FluidLedger extends BaseLedger<Fluid, FluidRequirementStack> {
    private Fluid[] fluids = new Fluid[8];
    private NBTTagCompound[] tags = new NBTTagCompound[8];
    private long[] amounts = new long[8];
    private int size;
    private FluidLedger shared;

    public void shareInputs(FluidLedger inputs) {
        if (inputs == this || inputs.shared != null) throw new IllegalArgumentException("Nested shared ledger");
        shared = inputs;
    }

    private void ensure(int length) {
        if (length <= amounts.length) {
            return;
        }
        int capacity = Math.max(length, amounts.length * 2);
        fluids = Arrays.copyOf(fluids, capacity);
        tags = Arrays.copyOf(tags, capacity);
        amounts = Arrays.copyOf(amounts, capacity);
    }

    void add(FluidStack stack) {
        if (stack == null || stack.amount <= 0) {
            return;
        }
        ensure(size + 1);
        fluids[size] = stack.getFluid();
        tags[size] = StackTags.copy(stack.tag);
        amounts[size++] = stack.amount;
    }

    @Override
    public void clear() {
        super.clear();
        Arrays.fill(fluids, 0, size, null);
        Arrays.fill(tags, 0, size, null);
        size = 0;
        shared = null;
    }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < size; i++) {
            if (amounts[i] != 0) {
                return false;
            }
        }
        return shared == null || shared.isEmpty();
    }

    public int entryCount() {
        return size + (shared == null ? 0 : shared.size);
    }

    public Fluid keyAt(int index) {
        return index < size ? fluids[index] : shared.fluids[index - size];
    }

    @Override
    public long available(Fluid key) {
        long total = 0;
        for (int i = 0; i < size; i++) {
            if (fluids[i] == key) {
                total += amounts[i];
            }
        }
        return total + (shared == null ? 0 : shared.available(key));
    }

    public long available(FluidRequirementStack cost) {
        long total = 0;
        for (int i = 0; i < size; i++) {
            if (fluids[i] == cost.fluid() && cost.matches(tags[i])) {
                total += amounts[i];
            }
        }
        return total + (shared == null ? 0 : shared.available(cost));
    }

    @Override
    public void copyResidualsTo(ResourceLedgerView<Fluid, FluidRequirementStack> scratch) {
        if (scratch == this) {
            return;
        }
        FluidLedger other = (FluidLedger) scratch;
        copyLocalTo(other);
        if (shared != null) other.append(shared);
    }

    public void copyLocalTo(FluidLedger other) {
        if (other == this) return;
        copySourcesTo(other);
        other.append(this);
    }

    private void append(FluidLedger source) {
        ensure(size + source.size);
        System.arraycopy(source.fluids, 0, fluids, size, source.size);
        System.arraycopy(source.tags, 0, tags, size, source.size);
        System.arraycopy(source.amounts, 0, amounts, size, source.size);
        size += source.size;
    }

    @Override
    public boolean tryDeduct(FluidRequirementStack cost, int parallel) {
        if (shared != null) {
            append(shared);
            shared = null;
        }
        long needed = ResourceAmounts.required(cost.amount(), parallel);
        if (needed < 0 || needed > available(cost)) {
            return false;
        }
        for (int i = 0; i < size && needed > 0; i++) {
            if (fluids[i] != cost.fluid() || !cost.matches(tags[i])) {
                continue;
            }
            long used = Math.min(needed, amounts[i]);
            needed -= used;
            amounts[i] -= used;
        }
        return true;
    }
}
