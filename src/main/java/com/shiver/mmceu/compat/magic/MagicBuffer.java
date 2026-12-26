package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;

public final class MagicBuffer implements ResourceHandler, ResourceHandler.Gauge, ChangeSource {
    static final StorageBehavior.NbtCodec<MagicBuffer> CODEC = new StorageBehavior.NbtCodec<MagicBuffer>() {
        public void write(MagicBuffer b, NBTTagCompound tag) {
            if (b.type.detector || b.backend != null) {
                return;
            }
            NBTTagCompound data = new NBTTagCompound();
            b.values.forEach(data::setLong);
            tag.setTag("Balances", data);
        }

        public void read(MagicBuffer b, NBTTagCompound tag) {
            NBTTagCompound data = tag.getCompoundTag("Balances");
            b.values.clear();
            if (b.backend != null) {
                b.liveKey = null;
                return;
            }
            if (!b.type.detector) {
                for (String key : data.getKeySet()) {
                    b.fill(key, data.getLong(key), false);
                }
            }
        }
    };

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

    void attach(LiveBackend live) {
        backend = java.util.Objects.requireNonNull(live);
    }

    boolean live() {
        return backend != null;
    }

    long minimumBalance() {
        return live() ? backend.minimumBalance() : 0;
    }

    void sample() {
        String key = backend.variant();
        if (key != null) {
            key = type.normalize(key);
        }
        long balance = key == null ? 0 : backend.balance();
        if (java.util.Objects.equals(liveKey, key) && (key == null || stored(key) == balance)) {
            return;
        }
        liveKey = key;
        values = new HashMap<>();
        if (key != null) {
            values.put(key, balance);
        }
        changed();
    }

    public final MagicResourceType type;
    private final long limit;
    private LongSupplier capacityProvider;
    private Map<String, Long> values = new HashMap<>();
    private Runnable listener;
    private long revision;

    public MagicBuffer(MagicResourceType type, long capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid capacity");
        }
        this.type = type;
        limit = capacity;
    }

    public void setCapacityProvider(@Nullable LongSupplier provider) {
        capacityProvider = provider;
    }

    public Map<String, Long> balances() {
        return Collections.unmodifiableMap(values);
    }

    public long stored(String variant) {
        return values.getOrDefault(type.normalize(variant), 0L);
    }

    public long space() {
        return Math.max(0L, capacity() - amount());
    }

    @Override
    public long amount() {
        return sum(values);
    }

    @Override
    public long capacity() {
        return capacityProvider != null ? Math.max(0L, capacityProvider.getAsLong()) : limit;
    }

    @Override
    public String unit() {
        return type.id().getPath() + (type.scale == 1 ? "" : " /" + type.scale);
    }

    @Override
    public long getRevision() {
        return revision;
    }

    @Override
    public void setChangeListener(Runnable callback) {
        listener = callback;
    }

    private static long sum(Map<String, Long> data) {
        long sum = 0;
        for (long n : data.values()) {
            sum += n;
        }
        return sum;
    }

    private void changed() {
        revision++;
        if (listener != null) {
            listener.run();
        }
    }

    private static void put(Map<String, Long> map, String key, long n) {
        if (n == 0) {
            map.remove(key);
        } else {
            map.put(key, n);
        }
    }

    public void detect(Iterable<String> keys) {
        if (!type.detector) {
            throw new IllegalStateException("Expected detector");
        }
        Map<String, Long> next = new HashMap<>();
        for (String key : keys) {
            next.put(type.normalize(key), 1L);
        }
        if (!values.equals(next)) {
            values = next;
            changed();
        }
    }

    public long fill(String variant, long n, boolean simulate) {
        return move(variant, n, true, simulate);
    }

    public long drain(String variant, long n, boolean simulate) {
        return move(variant, n, false, simulate);
    }

    private long move(String key, long n, boolean fill, boolean simulate) {
        if (n <= 0 || type.detector || live()) {
            return 0;
        }
        key = type.normalize(key);
        long old = stored(key), moved = Math.min(n, fill ? space() : old);
        if (!simulate && moved != 0) {
            put(values, key, fill ? old + moved : old - moved);
            changed();
        }
        return moved;
    }

    long reserve(MagicResourceType.Cost cost, long n, boolean output, TransactionLog tx) {
        if (live() && !cost.variant.equals(liveKey)) {
            return 0;
        }
        Pending p = tx.find(this, Pending.class);
        if (p == null) {
            tx.record(p = new Pending());
        }
        String k = cost.variant;
        long old = p.next.getOrDefault(k, 0L);
        if (type.detector) {
            return !output && old > 0 ? n : 0;
        }
        long moved;
        long cap = capacity();
        if (output) {
            long ceiling = live()
                    ? Math.min(backend.maximumBalance(), cost.max)
                    : cost.max == Integer.MAX_VALUE ? cap : Math.min(cap, cost.max);
            if (old >= ceiling) {
                return 0;
            }
            moved = Math.min(n, live() ? ceiling - old : Math.min(Math.max(0L, cap - sum(p.next)), ceiling - old));
            if (old + moved < cost.min) {
                return 0;
            }
        } else {
            long input = p.inputs.getOrDefault(k, 0L);
            moved = live()
                    ? cost.debit(Math.min(old, input), n, minimumBalance())
                    : cost.debit(old, Math.min(n, input), 0);
        }
        long after = output ? old + moved : old - moved;
        if (live()) {
            p.next.put(k, after);
        } else {
            put(p.next, k, after);
        }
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

        public Object owner() {
            return MagicBuffer.this;
        }

        public void validate() {
            if (revision != expected) {
                throw new IllegalStateException("Magic buffer changed during reservation");
            }
            if (backend != null) {
                String variant = backend.variant();
                if (variant == null
                        || !key.equals(type.normalize(variant))
                        || backend.balance() != before.get(key)
                        || next.get(key) < backend.minimumBalance()
                        || next.get(key) > backend.maximumBalance()) {
                    throw new IllegalStateException("Live magic supply changed during reservation");
                }
            }
        }

        public void commit() {
            validate();
            if (before.equals(next)) {
                return;
            }
            if (backend != null) {
                long delta = next.get(key) - before.get(key);
                backend.change(delta);
                applied = delta;
            }
            installed = true;
            values = next;
            changed();
        }

        public void rollback() {
            if (!installed) {
                return;
            }
            if (applied != 0) {
                backend.change(-applied);
            }
            values = before;
            changed();
        }
    }
}
