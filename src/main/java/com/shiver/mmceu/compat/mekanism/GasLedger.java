package com.shiver.mmceu.compat.mekanism;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import mekanism.api.gas.Gas;

public final class GasLedger extends BaseLedger<Gas, GasRequirementStack> {
    private final Reference2LongOpenHashMap<Gas> balances = new Reference2LongOpenHashMap<>();

    void accumulate(FlatGasStorage storage) {
        if (include(storage)) {
            storage.accumulate(this);
        }
    }

    void add(Gas gas, long amount) {
        balances.put(gas, ResourceAmounts.add(available(gas), amount));
    }

    @Override
    public void clear() {
        super.clear();
        balances.clear();
    }

    @Override
    public boolean isEmpty() {
        return balances.isEmpty();
    }

    @Override
    public long available(Gas gas) {
        return balances.getLong(gas);
    }

    @Override
    public void copyResidualsTo(ResourceLedgerView<Gas, GasRequirementStack> scratch) {
        if (scratch == this) {
            return;
        }
        GasLedger other = (GasLedger) scratch;
        copySourcesTo(other);
        other.balances.putAll(balances);
    }

    @Override
    public boolean tryDeduct(GasRequirementStack stack, int parallel) {
        long amount = ResourceAmounts.required(stack.amount(), parallel);
        return amount >= 0 && deduct(stack.gas(), amount);
    }

    boolean deduct(Gas gas, long amount) {
        long balance = available(gas);
        if (balance < amount) {
            return false;
        }
        if (balance == amount) {
            balances.removeLong(gas);
        } else {
            balances.put(gas, balance - amount);
        }
        return true;
    }
}
