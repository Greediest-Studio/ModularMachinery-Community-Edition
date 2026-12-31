package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.resource.TransactionLog;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.nbt.NBTTagCompound;

public final class PulseMagicBuffer extends MagicBuffer {
    private int hold;
    private boolean source;

    public PulseMagicBuffer(MagicResourceType type, long capacity) {
        super(type, capacity);
    }

    public void markSource() {
        source = true;
    }

    public void updateSource() {
        if (hold > 0) {
            hold--;
        } else if (source && !values.isEmpty()) {
            values.clear();
            changed();
        }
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
        if (!source) {
            writeBalancesNbt(tag);
        }
    }

    @Override
    protected void readNbt(NBTTagCompound tag) {
        if (source) {
            super.readNbt(tag);
        } else {
            readBalancesNbt(tag);
        }
    }

    @Override
    long reserve(MagicResourceType.Cost cost, long n, boolean output, TransactionLog tx) {
        if (!output) {
            // The solver checks the threshold once at start.
            return n;
        }
        PulsePending pulse = tx.find(this, PulsePending.class);
        if (pulse == null) {
            tx.record(pulse = new PulsePending());
        }
        pulse.next.put(cost.variant, n);
        return n;
    }

    private final class PulsePending implements TransactionLog.Action {
        final long expected = revision;
        final Map<String, Long> before = values, next = new HashMap<>(values);
        final int previousHold = hold;
        final boolean previousSource = source;
        boolean installed;

        @Override
        public Object owner() {
            return PulseMagicBuffer.this;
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
            hold = 2;
            source = true;
            installed = true;
            values = next;
            changed();
        }

        @Override
        public void rollback() {
            if (!installed) {
                return;
            }
            hold = previousHold;
            source = previousSource;
            values = before;
            changed();
        }
    }
}
