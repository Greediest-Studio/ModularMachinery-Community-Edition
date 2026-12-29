package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.resource.TransactionLog;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.nbt.NBTTagCompound;

public final class StoredMagicBuffer extends MagicBuffer {
    public StoredMagicBuffer(MagicResourceType type, long capacity) {
        super(type, capacity);
    }

    @Override
    public long fill(String variant, long n, boolean simulate) {
        return moveStored(variant, n, true, simulate);
    }

    @Override
    public long drain(String variant, long n, boolean simulate) {
        return moveStored(variant, n, false, simulate);
    }

    @Override
    protected void writeNbt(NBTTagCompound tag) {
        writeBalancesNbt(tag);
    }

    @Override
    protected void readNbt(NBTTagCompound tag) {
        readBalancesNbt(tag);
    }

    @Override
    long reserve(MagicResourceType.Cost cost, long n, boolean output, TransactionLog tx) {
        Pending p = tx.find(this, Pending.class);
        if (p == null) {
            tx.record(p = new Pending());
        }
        String k = cost.variant;
        long old = p.next.getOrDefault(k, 0L);
        long moved;
        long cap = capacity();
        if (output) {
            long ceiling = Math.min(cap, cost.ceiling());
            if (old >= ceiling) {
                return 0;
            }
            moved = Math.min(n, Math.min(Math.max(0L, cap - sum(p.next)), ceiling - old));
            if (old + moved < cost.floor() && cost.min != Integer.MIN_VALUE) {
                return 0;
            }
        } else {
            long input = p.inputs.getOrDefault(k, 0L);
            moved = cost.debit(old, Math.min(n, input), 0);
        }
        long after = output ? old + moved : old - moved;
        put(p.next, k, after);
        if (!output) {
            put(p.inputs, k, p.inputs.getOrDefault(k, 0L) - moved);
        }
        return moved;
    }

    private final class Pending implements TransactionLog.Action {
        final long expected = revision;
        final Map<String, Long> before = values, next = new HashMap<>(values), inputs = new HashMap<>(values);
        boolean installed;

        @Override
        public Object owner() {
            return StoredMagicBuffer.this;
        }

        @Override
        public void validate() {
            if (revision != expected) {
                throw new IllegalStateException("Magic buffer changed during reservation");
            }
        }

        @Override
        public void commit() {
            validate();
            if (before.equals(next)) {
                return;
            }
            installed = true;
            values = next;
            changed();
        }

        @Override
        public void rollback() {
            if (!installed) {
                return;
            }
            values = before;
            changed();
        }
    }
}
