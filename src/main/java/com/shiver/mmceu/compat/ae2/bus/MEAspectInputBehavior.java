package com.shiver.mmceu.compat.ae2.bus;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectRefundBuffer;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Nullable;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

/**
 * Synchronizes all available essentia from an online AE2 / Thaumic Energistics ME network into a
 * revision-tracked snapshot exposed to {@link AspectResourceType#INSTANCE}. Requires no manual
 * filters; actual extraction happens via live SIMULATE/MODULATE during transaction commit.
 */
public final class MEAspectInputBehavior implements HatchBehavior {
    static final int PASSIVE_SYNC_COOLDOWN_TICKS = 4;
    static final int FALLBACK_SYNC_INTERVAL_TICKS = 60;

    private HatchContext host;
    private MEGridNodeBehavior node;
    private Buffer buffer;
    private long lastNetwork = -1L;
    private long lastSyncTick = Long.MIN_VALUE;
    private int pollTicks;
    private MEAspectSnapshotCache grid;
    private MEEssentiaEndpoint attached;

    @Override
    public MEAspectInputBehavior newInstance() {
        return new MEAspectInputBehavior();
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
        buffer.bindOwner(this);
    }

    @Override
    public boolean hasDropNbtData(HatchContext ctx) {
        return buffer != null && !buffer.refunds().isEmpty();
    }

    @Override
    public void onUnload(HatchContext ctx) {
        detach(false);
    }

    private void detach(boolean notify) {
        if (grid != null) grid.leave(this);
        grid = null;
        attached = null;
        if (buffer != null) buffer.replaceSnapshot(Collections.emptyMap(), null, notify);
    }

    private void attach(MEEssentiaEndpoint endpoint) {
        if (grid != null) grid.leave(this);
        grid = null;
        attached = null;
        grid = MEAspectSnapshotCache.join(this, endpoint);
        attached = endpoint;
        pollTicks = 0;
        grid.publishTo(this);
    }

    @Override
    public void onTick(HatchContext ctx) {
        MEEssentiaEndpoint endpoint = activeEndpoint();
        if (endpoint == null) {
            if (grid != null) detach(true);
            return;
        }
        if (endpoint != attached || !grid.matches(endpoint.networkIdentity())) {
            attach(endpoint);
            return;
        }
        if (++pollTicks >= FALLBACK_SYNC_INTERVAL_TICKS) {
            grid.refresh(endpoint, true, null, 0L);
        } else if (lastNetwork != node.version()) {
            long elapsed = ctx.currentTick() - lastSyncTick;
            if (ctx.world() == null || elapsed < 0 || elapsed >= PASSIVE_SYNC_COOLDOWN_TICKS) {
                grid.refresh(endpoint, false, null, 0L);
            }
        }
    }

    public void syncNow() {
        MEEssentiaEndpoint endpoint = activeEndpoint();
        if (endpoint == null) detach(true);
        else if (attached != endpoint || !grid.matches(endpoint.networkIdentity())) attach(endpoint);
        else grid.refresh(endpoint, false, null, 0L);
    }

    private boolean connectedTo(Object key) {
        return attached != null && attached == activeEndpoint() && key.equals(attached.networkIdentity());
    }

    void receive(Object key, Map<Aspect, Long> snapshot) {
        if (!connectedTo(key)) return;
        lastNetwork = node.version();
        lastSyncTick = host.currentTick();
        buffer.replaceSnapshot(snapshot, key, true);
    }

    void receiveDebit(Object key, Map<Aspect, Long> snapshot, Map<Aspect, Long> debits) {
        if (!connectedTo(key)) return;
        // The shared long map is immutable. Update only affected entries in the legacy int view.
        buffer.snapshot = snapshot;
        for (Aspect aspect : debits.keySet()) {
            long left = snapshot.getOrDefault(aspect, 0L);
            if (left == 0L) buffer.aspects.remove(aspect);
            else buffer.aspects.put(aspect, (int) Math.min(Integer.MAX_VALUE, left));
        }
        buffer.changed();
    }

    void resetPoll() {
        pollTicks = 0;
    }

    @Nullable
    MEEssentiaEndpoint activeEndpoint() {
        if (node == null || !node.online()) {
            return null;
        }
        MENetworkTransferEndpoint raw = node.endpoint();
        return raw instanceof MEEssentiaEndpoint essentia ? essentia : null;
    }

    public static final class Buffer extends AspectList implements AspectResourceType.NetworkInput {
        private final AspectRefundBuffer refunds = new AspectRefundBuffer(this, this::changed);
        private volatile Map<Aspect, Long> snapshot = Collections.emptyMap();
        private Object lastSupplyKey;
        private long revision;
        private transient Runnable listener;
        private transient MEAspectInputBehavior owner;

        void bindOwner(MEAspectInputBehavior owner) {
            this.owner = owner;
        }

        private void changed() {
            revision++;
            if (listener != null) listener.run();
        }

        private void replaceSnapshot(Map<Aspect, Long> next, @Nullable Object key, boolean notify) {
            if (snapshot == next && Objects.equals(lastSupplyKey, key)) return;
            snapshot = next;
            lastSupplyKey = key;
            aspects.clear();
            next.forEach((aspect, n) -> aspects.put(aspect, (int) Math.min(Integer.MAX_VALUE, n)));
            if (notify) changed();
            else revision++;
        }

        @Override
        public AspectRefundBuffer refunds() {
            return refunds;
        }

        @Override
        public boolean isNetworkOnline() {
            return owner != null
                    && owner.attached != null
                    && owner.attached == owner.activeEndpoint()
                    && owner.grid.matches(owner.attached.networkIdentity());
        }

        @Override
        public Object sharedSupplyKey() {
            return lastSupplyKey == null ? this : lastSupplyKey;
        }

        @Override
        public long snapshotAmount(Aspect aspect) {
            return aspect == null ? 0L : snapshot.getOrDefault(aspect, 0L);
        }

        @Override
        public Map<Aspect, Long> networkSnapshot() {
            return snapshot;
        }

        @Override
        public long simulateExtract(Aspect aspect, long amount) {
            MEEssentiaEndpoint endpoint = isNetworkOnline() ? owner.attached : null;
            return endpoint == null ? 0L : endpoint.extractEssentia(aspect, amount, true);
        }

        @Override
        public long modulateExtract(Aspect aspect, long amount) {
            MEEssentiaEndpoint endpoint = isNetworkOnline() ? owner.attached : null;
            return endpoint == null ? 0L : endpoint.extractEssentia(aspect, amount, false);
        }

        @Override
        public long modulateRestore(Aspect aspect, long amount) {
            MEEssentiaEndpoint endpoint = isNetworkOnline() ? owner.attached : null;
            return endpoint == null ? 0L : endpoint.injectEssentia(aspect, amount, false);
        }

        @Override
        public void applyDebits(Object key, Map<Aspect, Long> debits) {
            if (isNetworkOnline() && owner.grid.matches(key)) owner.grid.debit(debits);
        }

        @Override
        public void reconcile(Object key, @Nullable Aspect rejected, long maxExtractable) {
            if (isNetworkOnline() && owner.grid.matches(key)) {
                owner.grid.refresh(owner.attached, false, rejected, maxExtractable);
            }
        }

        @Override
        public long getRevision() {
            return revision;
        }

        @Override
        public void setChangeListener(@Nullable Runnable callback) {
            this.listener = callback;
        }
    }
}
