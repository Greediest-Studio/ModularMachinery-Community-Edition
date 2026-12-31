package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.util.Arrays;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

public final class FluidLedger extends BaseLedger<Fluid, FluidRequirementStack> {
    private static final int LINEAR_KEY_LIMIT = 8;
    private Fluid[] fluids = new Fluid[8];
    private NBTTagCompound[] tags = new NBTTagCompound[8];
    private long[] amounts = new long[8];
    private int size;
    private Fluid[] uniqueKeys = new Fluid[4];
    private int uniqueCount;
    private ReferenceOpenHashSet<Fluid> uniqueSet;
    private FluidLedger shared;

    @Override
    public boolean supportsSharedInputs() {
        return true;
    }

    public void shareInputs(FluidLedger inputs) {
        if (inputs == this || inputs.shared != null) throw new IllegalArgumentException("Nested shared ledger");
        shared = inputs;
    }

    @Override
    public void shareInputs(BaseLedger<Fluid, FluidRequirementStack> suffix) {
        shareInputs((FluidLedger) suffix);
    }

    @Override
    public FluidLedger sharedInputs() {
        return shared;
    }

    @Override
    public void copyLocalTo(BaseLedger<Fluid, FluidRequirementStack> target) {
        copyLocalTo((FluidLedger) target);
    }

    private void recordKey(Fluid fluid) {
        if (uniqueSet != null) {
            if (!uniqueSet.add(fluid)) return;
        } else {
            for (int i = 0; i < uniqueCount; i++) {
                if (uniqueKeys[i] == fluid) return;
            }
            if (uniqueCount == LINEAR_KEY_LIMIT) {
                uniqueSet = new ReferenceOpenHashSet<>(LINEAR_KEY_LIMIT * 2);
                for (int i = 0; i < uniqueCount; i++) {
                    uniqueSet.add(uniqueKeys[i]);
                }
                uniqueSet.add(fluid);
            }
        }
        if (uniqueCount == uniqueKeys.length) {
            uniqueKeys = Arrays.copyOf(uniqueKeys, uniqueKeys.length * 2);
        }
        uniqueKeys[uniqueCount++] = fluid;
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
        Fluid fluid = stack.getFluid();
        fluids[size] = fluid;
        tags[size] = StackTags.copy(stack.tag);
        amounts[size++] = stack.amount;
        recordKey(fluid);
    }

    @Override
    public void clear() {
        super.clear();
        Arrays.fill(fluids, 0, size, null);
        Arrays.fill(tags, 0, size, null);
        Arrays.fill(uniqueKeys, 0, uniqueCount, null);
        if (uniqueSet != null) uniqueSet.clear();
        size = 0;
        uniqueCount = 0;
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

    @Override
    public int localKeyCount() {
        return uniqueCount;
    }

    @Override
    public Fluid localKey(int index) {
        return uniqueKeys[index];
    }

    public Fluid localKeyAt(int index) {
        return uniqueKeys[index];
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
        copySourcesTo(other);
        other.append(this, false);
        if (shared != null) other.append(shared, false);
    }

    public void copyLocalTo(FluidLedger other) {
        if (other == this) return;
        copySourcesTo(other);
        other.append(this, true);
    }

    private void append(FluidLedger source, boolean copyKeys) {
        ensure(size + source.size);
        System.arraycopy(source.fluids, 0, fluids, size, source.size);
        System.arraycopy(source.tags, 0, tags, size, source.size);
        System.arraycopy(source.amounts, 0, amounts, size, source.size);
        size += source.size;
        if (!copyKeys) return;
        if (uniqueCount == 0 && source.uniqueCount > 0) {
            if (uniqueKeys.length < source.uniqueCount) {
                uniqueKeys = new Fluid[source.uniqueCount];
            }
            System.arraycopy(source.uniqueKeys, 0, uniqueKeys, 0, source.uniqueCount);
            uniqueCount = source.uniqueCount;
            if (uniqueCount > LINEAR_KEY_LIMIT) {
                if (uniqueSet == null) {
                    uniqueSet = new ReferenceOpenHashSet<>(uniqueCount * 2);
                }
                for (int i = 0; i < uniqueCount; i++) {
                    uniqueSet.add(uniqueKeys[i]);
                }
            }
        } else {
            for (int i = 0; i < source.uniqueCount; i++) {
                recordKey(source.uniqueKeys[i]);
            }
        }
    }

    /** Undo a failed or successful probe against the same source, keeping the tank layout and tags. */
    public void restoreAmounts(FluidLedger source) {
        int local = source.size;
        System.arraycopy(source.amounts, 0, amounts, 0, local);
        if (source.shared != null) {
            System.arraycopy(source.shared.amounts, 0, amounts, local, source.shared.size);
        }
    }

    @Override
    public boolean tryDeduct(FluidRequirementStack cost, int parallel) {
        if (shared != null) {
            append(shared, false);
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
