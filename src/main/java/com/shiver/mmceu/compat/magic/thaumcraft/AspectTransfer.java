package com.shiver.mmceu.compat.magic.thaumcraft;

import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType.ManagedOutput;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import java.util.HashMap;
import java.util.Map;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

/** Local changes for a single jar or output bus. Only stored amounts occupy capacity. */
final class AspectTransfer implements TransactionLog.Action {
    private final AspectList list;
    private final Map<Aspect, Integer> before, after, inputs;
    private Map<Aspect, Long> spills;
    private long total;
    private boolean changed;
    private float pollutedFlux;

    static AspectTransfer of(AspectList list, TransactionLog tx) {
        AspectTransfer action = tx.find(list, AspectTransfer.class);
        if (action == null) tx.record(action = new AspectTransfer(list));
        return action;
    }

    private AspectTransfer(AspectList list) {
        this.list = list;
        before = new HashMap<>(list.aspects);
        after = new HashMap<>(before);
        inputs = new HashMap<>(before);
        for (int n : before.values()) total += n;
    }

    long stage(Aspect aspect, long requested, boolean output) {
        int old = after.getOrDefault(aspect, 0);
        long limit = output ? Integer.MAX_VALUE - (long) old : inputs.getOrDefault(aspect, 0);
        if (output && list instanceof ResourceHandler.Gauge gauge) {
            limit = Math.min(limit, gauge.capacity() - total);
        }
        int n = (int) Math.min(requested, Math.max(0, limit));
        if (n > 0) {
            if (!output) inputs.put(aspect, inputs.get(aspect) - n);
            after.put(aspect, output ? old + n : old - n);
            total += output ? n : -n;
        }
        return n;
    }

    long overflow(ManagedOutput managed, Aspect aspect, long requested) {
        if (managed.buffersOverflow()) {
            // Thaumcraft spill_random keeps excess in its int-backed tank until tickEssentia releases it.
            int old = after.getOrDefault(aspect, 0);
            int keep = (int) Math.min(requested, Math.max(0L, Integer.MAX_VALUE - total));
            if (keep > 0) {
                after.put(aspect, old + keep);
                total += keep;
            }
            return keep;
        }
        if (spills == null) spills = new HashMap<>();
        spills.merge(aspect, requested, ResourceAmounts::add);
        return requested;
    }

    @Override
    public Object owner() {
        return list;
    }

    @Override
    public void validate() {
        if (!list.aspects.equals(before)) throw new TransactionLog.TransferRejected("Aspect supply changed");
    }

    @Override
    public void commit() {
        validate();
        if (list instanceof ManagedOutput managed) {
            managed.batchChanges(this::apply);
            if (spills != null) {
                for (Map.Entry<Aspect, Long> entry : spills.entrySet()) {
                    pollutedFlux += managed.spill(entry.getKey(), entry.getValue());
                }
            }
        } else {
            apply();
        }
    }

    private void apply() {
        after.forEach((aspect, n) -> {
            int delta = n - list.getAmount(aspect);
            if (delta == 0) return;
            changed = true;
            if (delta > 0) {
                list.add(aspect, delta);
            } else if (!list.reduce(aspect, -delta)) {
                throw new TransactionLog.TransferRejected("Aspect debit failed");
            }
        });
    }

    @Override
    public void rollback() {
        if (changed) {
            list.aspects.clear();
            list.aspects.putAll(before);
            if (list instanceof ManagedOutput managed) managed.notifyRestored();
        }
        if (pollutedFlux > 0.0F && list instanceof ManagedOutput managed) {
            managed.drainPollutedOverflow(pollutedFlux);
        }
    }
}
