package com.shiver.mmceu.compat.mekanism;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import java.util.Arrays;
import mekanism.api.gas.Gas;

public final class GasLedger extends BaseLedger<Gas, GasRequirementStack> {
    private final Reference2LongOpenHashMap<Gas> balances = new Reference2LongOpenHashMap<>();
    private Gas[] uniqueKeys = new Gas[4];
    private int uniqueCount;
    private GasLedger shared;

    @Override
    public boolean supportsSharedInputs() {
        return true;
    }

    public void shareInputs(GasLedger inputs) {
        if (inputs == this || inputs.shared != null) throw new IllegalArgumentException("Nested shared ledger");
        shared = inputs;
    }

    @Override
    public void shareInputs(BaseLedger<Gas, GasRequirementStack> suffix) {
        shareInputs((GasLedger) suffix);
    }

    @Override
    public GasLedger sharedInputs() {
        return shared;
    }

    @Override
    public void copyLocalTo(BaseLedger<Gas, GasRequirementStack> target) {
        copyLocalTo((GasLedger) target);
    }

    public void copyLocalTo(GasLedger other) {
        if (other == this) return;
        copySourcesTo(other);
        other.append(this, true);
    }

    private void recordKey(Gas gas) {
        if (uniqueCount == uniqueKeys.length) {
            uniqueKeys = Arrays.copyOf(uniqueKeys, uniqueKeys.length * 2);
        }
        uniqueKeys[uniqueCount++] = gas;
    }

    @Override
    public int localKeyCount() {
        return uniqueCount;
    }

    @Override
    public Gas localKey(int index) {
        return uniqueKeys[index];
    }

    void accumulate(FlatGasStorage storage) {
        if (include(storage)) {
            storage.accumulate(this);
        }
    }

    void add(Gas gas, long amount) {
        if (gas == null || amount <= 0) {
            return;
        }
        long previous = balances.getLong(gas);
        if (previous == 0) {
            recordKey(gas);
        }
        balances.put(gas, ResourceAmounts.add(previous, amount));
    }

    @Override
    public void clear() {
        super.clear();
        balances.clear();
        Arrays.fill(uniqueKeys, 0, uniqueCount, null);
        uniqueCount = 0;
        shared = null;
    }

    @Override
    public boolean isEmpty() {
        return balances.isEmpty() && (shared == null || shared.isEmpty());
    }

    @Override
    public long available(Gas gas) {
        long local = balances.getLong(gas);
        return shared == null ? local : ResourceAmounts.add(local, shared.available(gas));
    }

    @Override
    public void copyResidualsTo(ResourceLedgerView<Gas, GasRequirementStack> scratch) {
        if (scratch == this) {
            return;
        }
        GasLedger other = (GasLedger) scratch;
        copySourcesTo(other);
        other.append(this, false);
        if (shared != null) {
            other.append(shared, false);
        }
    }

    private void append(GasLedger source, boolean copyKeys) {
        if (balances.isEmpty()) {
            balances.putAll(source.balances);
            if (copyKeys && source.uniqueCount > 0) {
                if (uniqueKeys.length < source.uniqueCount) {
                    uniqueKeys = new Gas[source.uniqueCount];
                }
                System.arraycopy(source.uniqueKeys, 0, uniqueKeys, 0, source.uniqueCount);
                uniqueCount = source.uniqueCount;
            }
        } else {
            for (var entries = source.balances.reference2LongEntrySet().fastIterator(); entries.hasNext(); ) {
                var entry = entries.next();
                Gas gas = entry.getKey();
                long previous = balances.getLong(gas);
                if (copyKeys && previous == 0 && entry.getLongValue() > 0) {
                    recordKey(gas);
                }
                balances.put(gas, ResourceAmounts.add(previous, entry.getLongValue()));
            }
        }
    }

    @Override
    public boolean tryDeduct(GasRequirementStack stack, int parallel) {
        long amount = ResourceAmounts.required(stack.amount(), parallel);
        return amount >= 0 && deduct(stack.gas(), amount);
    }

    boolean deduct(Gas gas, long amount) {
        if (shared != null) {
            append(shared, false);
            shared = null;
        }
        long balance = balances.getLong(gas);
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
