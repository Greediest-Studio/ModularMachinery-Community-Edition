package com.shiver.mmceu.compat.magic.thaumcraft;

import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType.NetworkInput;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.nbt.NBTTagCompound;
import thaumcraft.api.aspects.Aspect;

/** Unreturned debits belong to the bus. Never expose them as network stock or push them into a new grid. */
public final class AspectRefundBuffer {
    private final NetworkInput owner;
    private final Runnable changed;
    private final Map<Aspect, Long> amounts = new HashMap<>();

    public AspectRefundBuffer(NetworkInput owner, Runnable changed) {
        this.owner = owner;
        this.changed = changed;
    }

    public boolean isEmpty() {
        return amounts.isEmpty();
    }

    void forEach(BiConsumer<Aspect, Long> sink) {
        amounts.forEach(sink);
    }

    void credit(Aspect aspect, long amount) {
        amounts.merge(aspect, amount, ResourceAmounts::add);
        changed.run();
    }

    long reserve(Aspect aspect, long requested, TransactionLog tx) {
        long stock = amounts.getOrDefault(aspect, 0L);
        if (stock <= 0) return 0;
        Debit debit = tx.find(this, Debit.class);
        if (debit == null) tx.record(debit = new Debit());
        long reserved = debit.plan.getOrDefault(aspect, 0L);
        long take = Math.min(requested, Math.max(0L, stock - reserved));
        if (take > 0) debit.plan.put(aspect, reserved + take);
        return take;
    }

    private final class Debit implements TransactionLog.Action {
        private final Map<Aspect, Long> plan = new HashMap<>();
        private boolean applied;

        @Override
        public Object owner() {
            return AspectRefundBuffer.this;
        }

        @Override
        public void validate() {
            if (!owner.isNetworkOnline()) throw new TransactionLog.TransferRejected("ME input bus offline");
            plan.forEach((aspect, n) -> {
                if (amounts.getOrDefault(aspect, 0L) < n) {
                    throw new TransactionLog.TransferRejected("Refund balance changed");
                }
            });
        }

        @Override
        public void commit() {
            validate();
            plan.forEach((aspect, n) -> {
                long left = amounts.get(aspect) - n;
                if (left == 0) amounts.remove(aspect);
                else amounts.put(aspect, left);
            });
            applied = true;
            changed.run();
        }

        @Override
        public void rollback() {
            if (!applied) return;
            // A later ME action may already have credited another failed refund.
            plan.forEach((aspect, n) -> amounts.merge(aspect, n, ResourceAmounts::add));
            changed.run();
        }
    }

    public void write(NBTTagCompound tag) {
        if (amounts.isEmpty()) return;
        NBTTagCompound saved = new NBTTagCompound();
        amounts.forEach((aspect, amount) -> saved.setLong(aspect.getTag(), amount));
        tag.setTag("Refunds", saved);
    }

    public void read(NBTTagCompound tag) {
        amounts.clear();
        NBTTagCompound saved = tag.getCompoundTag("Refunds");
        for (String name : saved.getKeySet()) {
            Aspect aspect = Aspect.getAspect(name);
            long amount = saved.getLong(name);
            if (aspect != null && amount > 0) amounts.put(aspect, amount);
        }
    }
}
