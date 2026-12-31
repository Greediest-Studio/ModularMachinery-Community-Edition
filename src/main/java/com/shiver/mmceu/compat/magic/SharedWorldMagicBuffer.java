package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.resource.TransactionLog;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;

public final class SharedWorldMagicBuffer extends MagicBuffer {
    public interface SharedWorldBackend {
        Object location();

        Iterable<String> variants();

        long balance(String key);

        long move(String key, long delta, boolean execute);
    }

    private SharedWorldBackend backend;
    private Object sampledLocation;
    private String[] fixedKeys;

    public SharedWorldMagicBuffer(MagicResourceType type, long capacity) {
        super(type, capacity);
    }

    public void attach(SharedWorldBackend live) {
        attach(live, null);
    }

    /** A backend with a fixed set of canonical variant names can supply them once at attachment. */
    public void attach(SharedWorldBackend live, @Nullable Collection<String> canonicalKeys) {
        Objects.requireNonNull(live);
        String[] keys = canonicalKeys == null ? null : canonicalKeys.toArray(new String[0]);
        if (backend == live && Arrays.equals(fixedKeys, keys)) return;
        backend = live;
        fixedKeys = keys;
        clearSample();
    }

    public boolean hasBackend() {
        return backend != null;
    }

    @Override
    @Nullable
    Object sharedLocation() {
        return sampledLocation;
    }

    @Override
    protected void readNbt(NBTTagCompound tag) {
        clearSample();
    }

    private void clearSample() {
        if (sampledLocation == null && values.isEmpty()) return;
        sampledLocation = null;
        values = new HashMap<>();
        changed();
    }

    public void sample() {
        if (backend == null) {
            return;
        }
        // Keep previously published balances intact. The fixed variant path only allocates
        // a replacement map and boxes amounts when a balance actually changes.
        Map<String, Long> next = values;
        if (fixedKeys != null) {
            for (String key : fixedKeys) {
                long balance = backend.balance(key);
                Long previous = values.get(key);
                if (previous != null && previous == balance) continue;
                if (next == values) next = new HashMap<>(values);
                next.put(key, balance);
            }
        } else {
            next = new HashMap<>();
            for (String key : backend.variants()) next.put(type.normalize(key), backend.balance(key));
        }
        // Equal balances in different chunks no longer refer to the same pool.
        Object location = backend.location();
        if (Objects.equals(sampledLocation, location) && values.equals(next)) return;
        sampledLocation = location;
        values = next;
        changed();
    }

    @Override
    long reserve(MagicResourceType.Cost cost, long n, boolean output, TransactionLog tx) {
        if (backend == null) {
            return 0;
        }
        Object address = Arrays.asList(type.id(), backend.location(), cost.variant);
        SharedChange change = tx.findShared(address, SharedChange.class);
        if (change == null) {
            tx.record(change = new SharedChange(address, cost.variant));
        }
        long old = change.before + change.delta;
        long moved = output ? Math.min(n, Math.max(0L, cost.ceiling() - old)) : cost.debit(old, n, 0);
        if (moved == 0) {
            return 0;
        }
        long next = change.delta + (output ? moved : -moved);
        if (backend.move(cost.variant, next, false) != next) {
            return 0;
        }
        change.delta = next;
        return moved;
    }

    private final class SharedChange implements TransactionLog.Action {
        final Object address;
        final String key;
        final long before;
        long delta, applied;

        SharedChange(Object address, String key) {
            this.address = address;
            this.key = key;
            this.before = backend.balance(key);
        }

        @Override
        public Object owner() {
            return address;
        }

        @Override
        public void validate() {
            if (delta != 0 && (backend.balance(key) != before || backend.move(key, delta, false) != delta)) {
                throw new TransactionLog.TransferRejected("Will supply changed");
            }
        }

        @Override
        public void commit() {
            if (delta == 0) {
                return;
            }
            validate();
            applied = backend.move(key, delta, true);
            if (applied != delta) {
                throw new TransactionLog.TransferRejected("Incomplete will transfer");
            }
            sample();
        }

        @Override
        public void rollback() {
            if (applied != 0) {
                long restored = backend.move(key, -applied, true);
                sample();
                if (restored != -applied) {
                    throw new IllegalStateException("Incomplete will rollback");
                }
            }
        }
    }
}
