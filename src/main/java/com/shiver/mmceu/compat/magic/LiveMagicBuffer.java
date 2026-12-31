package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.resource.TransactionLog;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.nbt.NBTTagCompound;

public final class LiveMagicBuffer extends MagicBuffer {
    public interface LiveBackend {
        String variant();

        long balance();

        default long minimumBalance() {
            return Integer.MIN_VALUE;
        }

        default long maximumBalance() {
            return Integer.MAX_VALUE;
        }

        void change(long delta);
    }

    private LiveBackend backend;
    private String liveKey;
    private long sampledFloor;

    public LiveMagicBuffer(MagicResourceType type, long capacity) {
        super(type, capacity);
    }

    public void attach(LiveBackend live) {
        Objects.requireNonNull(live);
        if (backend == live) return;
        backend = live;
        clearSample();
    }

    @Override
    boolean isLive() {
        return backend != null;
    }

    @Override
    long minimumBalance() {
        return sampledFloor;
    }

    public void sample() {
        if (backend == null) {
            return;
        }
        String key = backend.variant();
        if (key != null) {
            key = type.normalize(key);
        }
        long balance = key == null ? 0 : backend.balance();
        long floor = key == null ? 0 : backend.minimumBalance();
        if (Objects.equals(liveKey, key)
                && sampledFloor == floor
                && (key == null || values.getOrDefault(key, 0L) == balance)) {
            return;
        }
        liveKey = key;
        sampledFloor = floor;
        values = new HashMap<>();
        if (key != null) {
            values.put(key, balance);
        }
        changed();
    }

    @Override
    protected void readNbt(NBTTagCompound tag) {
        clearSample();
    }

    private void clearSample() {
        liveKey = null;
        sampledFloor = 0;
        if (!values.isEmpty()) replaceValues(new HashMap<>());
    }

    @Override
    long reserve(MagicResourceType.Cost cost, long n, boolean output, TransactionLog tx) {
        if (backend == null || !cost.variant.equals(liveKey)) {
            return 0;
        }
        Pending p = tx.find(this, Pending.class);
        if (p == null) {
            tx.record(p = new Pending());
        }
        String k = cost.variant;
        long old = p.next.getOrDefault(k, 0L);
        long moved;
        if (output) {
            long ceiling = Math.min(backend.maximumBalance(), cost.ceiling());
            if (old >= ceiling) {
                return 0;
            }
            moved = Math.min(n, ceiling - old);
            if (old + moved < cost.floor() && cost.min != Integer.MIN_VALUE) {
                return 0;
            }
        } else {
            long input = p.inputs.getOrDefault(k, 0L);
            moved = cost.debit(Math.min(old, input), n, minimumBalance());
        }
        long after = output ? old + moved : old - moved;
        p.next.put(k, after);
        if (!output) {
            put(p.inputs, k, p.inputs.getOrDefault(k, 0L) - moved);
        }
        return moved;
    }

    private final class Pending implements TransactionLog.Action {
        final long expected = revision;
        final Map<String, Long> before = values, next = new HashMap<>(values), inputs = new HashMap<>(values);
        final String key = liveKey;
        boolean installed;
        long applied;

        @Override
        public Object owner() {
            return LiveMagicBuffer.this;
        }

        @Override
        public void validate() {
            if (revision != expected) {
                throw new IllegalStateException("Magic buffer changed during reservation");
            }
            String variant = backend.variant();
            if (variant == null
                    || !key.equals(type.normalize(variant))
                    || backend.balance() != before.get(key)
                    || next.get(key) < backend.minimumBalance()
                    || next.get(key) > backend.maximumBalance()) {
                throw new IllegalStateException("Live magic supply changed during reservation");
            }
        }

        @Override
        public void commit() {
            validate();
            if (before.equals(next)) {
                return;
            }
            long delta = next.get(key) - before.get(key);
            backend.change(delta);
            applied = delta;
            installed = true;
            values = next;
            sampledFloor = backend.minimumBalance();
            changed();
        }

        @Override
        public void rollback() {
            if (!installed) {
                return;
            }
            if (applied != 0) {
                backend.change(-applied);
            }
            values = before;
            sampledFloor = backend.minimumBalance();
            changed();
        }
    }
}
