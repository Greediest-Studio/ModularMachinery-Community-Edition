package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;

public abstract class MagicBuffer implements ResourceHandler, ResourceHandler.Gauge, ChangeSource {
    static final StorageBehavior.NbtCodec<MagicBuffer> CODEC = new StorageBehavior.NbtCodec<MagicBuffer>() {
        @Override
        public void write(MagicBuffer b, NBTTagCompound tag) {
            b.writeNbt(tag);
        }

        @Override
        public void read(MagicBuffer b, NBTTagCompound tag) {
            b.readNbt(tag);
        }
    };

    public final MagicResourceType type;
    private final long limit;
    private LongSupplier capacityProvider;
    protected Map<String, Long> values = new HashMap<>();
    private Runnable listener;
    protected long revision;

    protected MagicBuffer(MagicResourceType type, long capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid capacity");
        }
        this.type = Objects.requireNonNull(type);
        this.limit = capacity;
    }

    public static MagicBuffer create(MagicResourceType type, long capacity) {
        return type.createBuffer(capacity);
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

    public long fill(String variant, long n, boolean simulate) {
        return 0;
    }

    public long drain(String variant, long n, boolean simulate) {
        return 0;
    }

    boolean isLive() {
        return false;
    }

    long minimumBalance() {
        return 0;
    }

    @Nullable
    Object sharedLocation() {
        return null;
    }

    protected void writeNbt(NBTTagCompound tag) {}

    protected void readNbt(NBTTagCompound tag) {
        replaceValues(new HashMap<>());
    }

    abstract long reserve(MagicResourceType.Cost cost, long n, boolean output, TransactionLog tx);

    protected final long moveStored(String key, long n, boolean fill, boolean simulate) {
        if (n <= 0) {
            return 0;
        }
        key = type.normalize(key);
        long old = values.getOrDefault(key, 0L);
        long moved = Math.min(n, fill ? space() : old);
        if (!simulate && moved != 0) {
            put(values, key, fill ? old + moved : old - moved);
            changed();
        }
        return moved;
    }

    protected final void writeBalancesNbt(NBTTagCompound tag) {
        NBTTagCompound data = new NBTTagCompound();
        values.forEach(data::setLong);
        tag.setTag("Balances", data);
    }

    protected final void readBalancesNbt(NBTTagCompound tag) {
        Map<String, Long> restored = new HashMap<>();
        long space = capacity();
        NBTTagCompound data = tag.getCompoundTag("Balances");
        for (String key : data.getKeySet()) {
            long amount = data.getLong(key);
            if (amount <= 0) {
                continue;
            }
            long moved = Math.min(amount, space);
            if (moved != 0) {
                restored.put(key, moved);
                space -= moved;
            }
        }
        replaceValues(restored);
    }

    protected final void replaceValues(Map<String, Long> next) {
        if (!values.equals(next)) {
            values = next;
            changed();
        }
    }

    protected final void changed() {
        revision++;
        if (listener != null) {
            listener.run();
        }
    }

    protected static long sum(Map<String, Long> data) {
        long sum = 0;
        for (long n : data.values()) {
            sum += n;
        }
        return sum;
    }

    protected static void put(Map<String, Long> map, String key, long n) {
        if (n == 0) {
            map.remove(key);
        } else {
            map.put(key, n);
        }
    }
}
