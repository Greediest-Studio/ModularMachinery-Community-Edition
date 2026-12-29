package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.resource.TransactionLog;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Nullable;

public final class SharedWorldMagicBuffer extends MagicBuffer {
    public interface SharedWorldBackend {
        Object location();

        Iterable<String> variants();

        long balance(String key);

        long move(String key, long delta, boolean execute);
    }

    private SharedWorldBackend backend;

    public SharedWorldMagicBuffer(MagicResourceType type, long capacity) {
        super(type, capacity);
    }

    public void attach(SharedWorldBackend live) {
        backend = Objects.requireNonNull(live);
    }

    public boolean hasBackend() {
        return backend != null;
    }

    @Override
    @Nullable
    Object sharedLocation() {
        return backend != null ? backend.location() : null;
    }

    public void sample() {
        if (backend == null) {
            return;
        }
        Map<String, Long> next = new HashMap<>();
        for (String key : backend.variants()) {
            next.put(type.normalize(key), backend.balance(key));
        }
        replaceValues(next);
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
