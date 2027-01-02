package com.shiver.mmceu.compat.magic.thaumcraft;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType.Cost;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType.NetworkInput;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

final class AspectLedger extends BaseLedger<Aspect, Cost> {
    final Map<Aspect, Long> totals = new HashMap<>();
    private Aspect[] uniqueKeys = new Aspect[4];
    private int uniqueCount;
    private AspectLedger shared;
    // Allocated lazily only when a NetworkInput is accumulated into this ledger so
    // cross-group shared suffixes deduplicate identical ME networks while keeping the
    // zero-allocation fast path for ordinary jar hatches.
    private Map<Aspect, Long> localTotals;
    private Map<Object, Map<Aspect, Long>> networkTotals;

    @Override
    public boolean supportsSharedInputs() {
        return true;
    }

    @Override
    public AspectLedger sharedInputs() {
        return shared;
    }

    @Override
    public void shareInputs(BaseLedger<Aspect, Cost> suffix) {
        AspectLedger inputs = (AspectLedger) suffix;
        if (inputs == this || inputs.shared != null) {
            throw new IllegalArgumentException("Nested shared ledger");
        }
        shared = inputs;
    }

    @Override
    public void copyLocalTo(BaseLedger<Aspect, Cost> target) {
        AspectLedger copy = (AspectLedger) target;
        if (copy == this) return;
        copySourcesTo(copy);
        copy.appendTotals(totals, true, uniqueKeys, uniqueCount);
        if (networkTotals != null) {
            copy.networkTotals = new HashMap<>(networkTotals);
            copy.localTotals = localTotals == null ? null : new HashMap<>(localTotals);
        }
    }

    private void recordKey(Aspect aspect) {
        if (uniqueCount == uniqueKeys.length) {
            uniqueKeys = Arrays.copyOf(uniqueKeys, uniqueKeys.length * 2);
        }
        uniqueKeys[uniqueCount++] = aspect;
    }

    @Override
    public int localKeyCount() {
        return uniqueCount;
    }

    @Override
    public Aspect localKey(int index) {
        return uniqueKeys[index];
    }

    private void addToTotals(Aspect key, long value, boolean trackUnique) {
        Long previous = totals.get(key);
        if (previous == null) {
            totals.put(key, value);
            if (trackUnique && value > 0L) {
                recordKey(key);
            }
        } else {
            if (trackUnique && previous == 0L && value > 0L) {
                recordKey(key);
            }
            totals.put(key, ResourceAmounts.add(previous, value));
        }
    }

    void add(AspectList list) {
        if (!include(list)) return;
        if (list instanceof NetworkInput net) {
            if (!net.isNetworkOnline()) {
                return;
            }
            net.refunds().forEach(this::addLocal);
            Object key = Objects.requireNonNull(net.sharedSupplyKey(), "sharedSupplyKey");
            if (networkTotals != null && networkTotals.containsKey(key)) {
                return;
            }
            Map<Aspect, Long> snapshot = net.networkSnapshot();
            if (snapshot.isEmpty()) {
                return;
            }
            if (networkTotals == null) {
                networkTotals = new HashMap<>(2);
                if (!totals.isEmpty()) {
                    localTotals = new HashMap<>(totals);
                }
            }
            networkTotals.put(key, snapshot);
            for (Map.Entry<Aspect, Long> entry : snapshot.entrySet()) {
                addToTotals(entry.getKey(), entry.getValue(), true);
            }
            return;
        }
        list.aspects.forEach((aspect, n) -> {
            if (n > 0) addLocal(aspect, n.longValue());
        });
    }

    // Local refunds belong to a particular bus, even if its ME supply is shared.
    private void addLocal(Aspect aspect, long value) {
        addToTotals(aspect, value, true);
        if (networkTotals != null) {
            if (localTotals == null) localTotals = new HashMap<>();
            localTotals.merge(aspect, value, ResourceAmounts::add);
        }
    }

    @Override
    public void clear() {
        super.clear();
        totals.clear();
        Arrays.fill(uniqueKeys, 0, uniqueCount, null);
        uniqueCount = 0;
        shared = null;
        localTotals = null;
        networkTotals = null;
    }

    @Override
    public boolean isEmpty() {
        return totals.isEmpty() && (shared == null || shared.isEmpty());
    }

    @Override
    public long available(Aspect key) {
        long local = totals.getOrDefault(key, 0L);
        if (shared == null) {
            return local;
        }
        if (networkTotals == null || shared.networkTotals == null) {
            return ResourceAmounts.add(local, shared.available(key));
        }
        long sum = local;
        if (shared.localTotals != null) {
            sum = ResourceAmounts.add(sum, shared.localTotals.getOrDefault(key, 0L));
        }
        for (Map.Entry<Object, Map<Aspect, Long>> entry : shared.networkTotals.entrySet()) {
            if (!networkTotals.containsKey(entry.getKey())) {
                sum = ResourceAmounts.add(sum, entry.getValue().getOrDefault(key, 0L));
            }
        }
        return sum;
    }

    @Override
    public void copyResidualsTo(ResourceLedgerView<Aspect, Cost> view) {
        if (view == this) return;
        AspectLedger copy = (AspectLedger) view;
        copySourcesTo(copy);
        copy.appendTotals(totals, false, null, 0);
        if (networkTotals != null) {
            copy.networkTotals = new HashMap<>(networkTotals);
            copy.localTotals = localTotals == null ? null : new HashMap<>(localTotals);
        }
        if (shared != null) {
            copy.mergeLedger(shared);
        }
    }

    private void mergeLedger(AspectLedger source) {
        if (networkTotals == null || source.networkTotals == null) {
            appendTotals(source.totals, false, null, 0);
            if (source.networkTotals != null) {
                networkTotals = new HashMap<>(source.networkTotals);
                localTotals = source.localTotals == null ? null : new HashMap<>(source.localTotals);
            }
            return;
        }
        if (source.localTotals != null) {
            appendTotals(source.localTotals, false, null, 0);
        }
        for (Map.Entry<Object, Map<Aspect, Long>> entry : source.networkTotals.entrySet()) {
            if (!networkTotals.containsKey(entry.getKey())) {
                networkTotals.put(entry.getKey(), entry.getValue());
                appendTotals(entry.getValue(), false, null, 0);
            }
        }
    }

    private void appendTotals(Map<Aspect, Long> source, boolean copyKeys, Aspect[] srcKeys, int srcKeyCount) {
        if (totals.isEmpty()) {
            totals.putAll(source);
            if (copyKeys && srcKeyCount > 0) {
                if (uniqueKeys.length < srcKeyCount) {
                    uniqueKeys = new Aspect[srcKeyCount];
                }
                System.arraycopy(srcKeys, 0, uniqueKeys, 0, srcKeyCount);
                uniqueCount = srcKeyCount;
            }
        } else {
            for (Map.Entry<Aspect, Long> entry : source.entrySet()) {
                addToTotals(entry.getKey(), entry.getValue(), copyKeys);
            }
        }
    }

    @Override
    public boolean tryDeduct(Cost cost, int parallel) {
        if (shared != null) {
            AspectLedger suffix = shared;
            shared = null;
            mergeLedger(suffix);
        }
        long n = ResourceAmounts.required(cost.amount(), parallel), have = totals.getOrDefault(cost.aspect, 0L);
        if (n < 0 || n > have) {
            return false;
        }
        totals.put(cost.aspect, have - n);
        return true;
    }
}
