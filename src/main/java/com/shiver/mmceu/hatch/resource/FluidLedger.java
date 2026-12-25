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
    }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < size; i++) {
            if (amounts[i] != 0) {
                return false;
            }
        }
        return true;
    }

    public int entryCount() {
        return size;
    }

    public Fluid keyAt(int index) {
        return fluids[index];
    }

    @Override
    public long available(Fluid key) {
        long total = 0;
        for (int i = 0; i < size; i++) {
            if (fluids[i] == key) {
                total += amounts[i];
            }
        }
        return total;
    }

    public long available(FluidRequirementStack cost) {
        long total = 0;
        for (int i = 0; i < size; i++) {
            if (fluids[i] == cost.fluid() && cost.matches(tags[i])) {
                total += amounts[i];
            }
        }
        return total;
    }

    @Override
    public void copyResidualsTo(ResourceLedgerView<Fluid, FluidRequirementStack> scratch) {
        if (scratch == this) {
            return;
        }
        FluidLedger other = (FluidLedger) scratch;
        copySourcesTo(other);
        other.ensure(size);
        other.size = size;
        System.arraycopy(fluids, 0, other.fluids, 0, size);
        System.arraycopy(tags, 0, other.tags, 0, size);
        System.arraycopy(amounts, 0, other.amounts, 0, size);
    }

    @Override
    public boolean tryDeduct(FluidRequirementStack cost, int parallel) {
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
