package com.shiver.mmceu.compat.ae2.bus;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

/**
 * Buffers essentia output locally in a revision-tracked NBT-persistent buffer and flushes it into
 * the connected AE2 / Thaumic Energistics ME network whenever online with available storage. Never
 * leaks flux into the world; blocks recipes when full according to {@link MMCEUConfig.HatchConfig}.
 */
public final class MEAspectOutputBehavior implements MEFlushable {
    static final int RETRY_INTERVAL_TICKS = 40;

    private HatchContext host;
    private MEGridNodeBehavior node;
    private Buffer buffer;
    private long lastLocal = -1L;
    private long lastNetwork = -1L;
    private int idleTicks;
    private boolean dirty = true;
    private boolean busy;

    @Override
    public MEAspectOutputBehavior newInstance() {
        return new MEAspectOutputBehavior();
    }

    @Override
    public boolean requiresTick() {
        return true;
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
        node = ctx.behavior(MEGridNodeBehavior.class);
        buffer = (Buffer) ctx.behavior(StorageBehavior.class).handler();
    }

    @Override
    public boolean hasDropNbtData(HatchContext ctx) {
        return buffer != null && buffer.totalAmount() > 0L;
    }

    @Override
    public void onTick(HatchContext ctx) {
        if (busy || node == null || buffer == null || !node.online()) {
            return;
        }
        if (buffer.aspects.isEmpty()) {
            lastLocal = buffer.getRevision();
            lastNetwork = node.version();
            dirty = false;
            idleTicks = 0;
            return;
        }
        long localRev = buffer.getRevision();
        long netVer = node.version();
        boolean changed = dirty || lastLocal != localRev || lastNetwork != netVer;
        if (!changed) {
            if (++idleTicks < RETRY_INTERVAL_TICKS) {
                return;
            }
        }
        idleTicks = 0;
        MENetworkTransferEndpoint raw = node.endpoint();
        if (!(raw instanceof MEEssentiaEndpoint endpoint)) {
            return;
        }
        busy = true;
        try {
            dirty = false;
            ctx.batchChanges(() -> {
                buffer.batchChanges(() -> pushAll(endpoint));
                lastLocal = buffer.getRevision();
                lastNetwork = node.version();
            });
        } catch (RuntimeException ex) {
            dirty = true;
            throw ex;
        } finally {
            busy = false;
        }
    }

    @Override
    public boolean flushResidualsToNetwork() {
        if (busy || node == null || buffer == null || !node.online()) {
            return false;
        }
        if (buffer.aspects.isEmpty()) {
            return true;
        }
        MENetworkTransferEndpoint raw = node.endpoint();
        if (!(raw instanceof MEEssentiaEndpoint endpoint)) {
            return false;
        }
        busy = true;
        try {
            host.batchChanges(() -> {
                buffer.batchChanges(() -> pushAll(endpoint));
                lastLocal = buffer.getRevision();
                lastNetwork = node.version();
            });
            dirty = !buffer.aspects.isEmpty();
            return !dirty;
        } finally {
            busy = false;
        }
    }

    private void pushAll(MEEssentiaEndpoint endpoint) {
        List<Map.Entry<Aspect, Integer>> entries = new ArrayList<>(buffer.aspects.entrySet());
        for (int i = 0; i < entries.size(); i++) {
            Map.Entry<Aspect, Integer> entry = entries.get(i);
            Aspect aspect = entry.getKey();
            Integer stored = entry.getValue();
            if (aspect == null || stored == null || stored <= 0) {
                continue;
            }
            int amount = stored;
            long moved = endpoint.injectEssentia(aspect, amount, false);
            if (moved < 0L || moved > amount) {
                throw new IllegalStateException("Invalid ME essentia transfer amount: " + moved);
            }
            if (moved > 0L) {
                buffer.reduce(aspect, (int) moved);
            }
        }
    }

    public static final class Buffer extends AspectList implements AspectResourceType.ManagedOutput {
        private final IntSupplier capacitySupplier;
        private final BooleanSupplier blockOnFullSupplier;
        private final Map<Aspect, Integer> observed = new HashMap<>();
        private long revision;
        private long total;
        private int batchDepth;
        private boolean pending;
        private transient Runnable listener;

        public Buffer() {
            this(
                    () -> Math.max(1, MMCEUConfig.current.hatches.meAspectBusCapacity),
                    () -> MMCEUConfig.current.hatches.meAspectOutputBlockOnFull);
        }

        public Buffer(IntSupplier capacitySupplier, BooleanSupplier blockOnFullSupplier) {
            this.capacitySupplier = capacitySupplier;
            this.blockOnFullSupplier = blockOnFullSupplier;
        }

        public long totalAmount() {
            getRevision();
            return total;
        }

        @Override
        public boolean blocksOnFull() {
            return blockOnFullSupplier.getAsBoolean();
        }

        @Override
        public void batchChanges(Runnable action) {
            batchDepth++;
            try {
                action.run();
            } finally {
                if (--batchDepth == 0 && pending) publish();
            }
        }

        private void publish() {
            pending = false;
            revision++;
            if (listener != null) listener.run();
        }

        private void changed(Aspect aspect) {
            int old = observed.getOrDefault(aspect, 0);
            int now = getAmount(aspect);
            if (old == now) return;
            if (now == 0) observed.remove(aspect);
            else observed.put(aspect, now);
            total += (long) now - old;
            pending = true;
            if (batchDepth == 0) publish();
        }

        private void rebuild() {
            sanitize();
            observed.clear();
            observed.putAll(aspects);
            total = 0;
            for (int n : aspects.values()) total += n;
        }

        @Override
        public void notifyRestored() {
            rebuild();
            publish();
        }

        @Override
        public long getRevision() {
            // AspectList exposes a public map, so detect changes made outside add/reduce.
            if (!observed.equals(aspects)) {
                rebuild();
                revision++;
            }
            return revision;
        }

        @Override
        public void setChangeListener(@Nullable Runnable callback) {
            this.listener = callback;
        }

        @Override
        public long amount() {
            return totalAmount();
        }

        @Override
        public long capacity() {
            return Math.max(1, capacitySupplier.getAsInt());
        }

        @Override
        public String unit() {
            return "aspect";
        }

        @Override
        public AspectList add(Aspect a, int n) {
            if (a == null || n == 0) {
                return this;
            }
            long next = (long) getAmount(a) + n;
            if (next <= 0L) {
                aspects.remove(a);
            } else {
                aspects.put(a, (int) Math.min(Integer.MAX_VALUE, next));
            }
            changed(a);
            return this;
        }

        @Override
        public boolean reduce(Aspect a, int n) {
            if (a == null || n < 0) {
                return false;
            }
            boolean ok = super.reduce(a, n);
            if (ok && getAmount(a) <= 0) {
                aspects.remove(a);
            }
            if (ok && n != 0) {
                changed(a);
            }
            return ok;
        }

        void writeBufferToNbt(NBTTagCompound tag) {
            if (totalAmount() > 0L) {
                writeToNBT(tag);
            }
        }

        void readBufferFromNbt(NBTTagCompound tag) {
            aspects.clear();
            if (tag != null && !tag.isEmpty()) {
                AspectList parsed = new AspectList();
                parsed.readFromNBT(tag);
                for (Map.Entry<Aspect, Integer> entry : parsed.aspects.entrySet()) {
                    Aspect aspect = entry.getKey();
                    Integer value = entry.getValue();
                    if (aspect != null && value != null && value > 0) {
                        aspects.put(aspect, value);
                    }
                }
            }
            rebuild();
            revision++;
        }

        private void sanitize() {
            Iterator<Map.Entry<Aspect, Integer>> it = aspects.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Aspect, Integer> entry = it.next();
                if (entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0) {
                    it.remove();
                }
            }
        }
    }
}
