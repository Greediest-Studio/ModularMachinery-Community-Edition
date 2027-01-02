package com.shiver.mmceu.compat.ae2.bus;

import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import thaumcraft.api.aspects.Aspect;

/**
 * Server-thread state shared by input buses on the same monitor. Only immutable published maps
 * escape to readers. Neither side of the index keeps a disconnected grid or world alive.
 */
final class MEAspectSnapshotCache {
    private static final Map<Object, WeakReference<MEAspectSnapshotCache>> GRIDS = new WeakHashMap<>();

    private final Object key;
    private final List<MEAspectInputBehavior> members = new ArrayList<>();
    private final Map<Aspect, Long> limits = new HashMap<>();
    private Map<Aspect, Long> snapshot = Collections.emptyMap();

    private MEAspectSnapshotCache(Object key) {
        this.key = key;
    }

    static MEAspectSnapshotCache join(MEAspectInputBehavior bus, MEEssentiaEndpoint endpoint) {
        Object key = endpoint.networkIdentity();
        WeakReference<MEAspectSnapshotCache> ref = GRIDS.get(key);
        MEAspectSnapshotCache grid = ref == null ? null : ref.get();
        if (grid == null) {
            grid = new MEAspectSnapshotCache(key);
            grid.refresh(endpoint, false, null, 0L);
            GRIDS.put(key, new WeakReference<>(grid));
        }
        grid.members.add(bus);
        return grid;
    }

    void leave(MEAspectInputBehavior bus) {
        members.remove(bus);
        if (members.isEmpty()) GRIDS.remove(key);
    }

    boolean matches(Object identity) {
        return key.equals(identity);
    }

    void publishTo(MEAspectInputBehavior bus) {
        bus.receive(key, snapshot);
    }

    void refresh(MEEssentiaEndpoint endpoint, boolean retry, @Nullable Aspect rejected, long available) {
        Map<Aspect, Long> fresh = new HashMap<>();
        endpoint.readAvailableEssentia((aspect, n) -> {
            if (aspect != null && n != null && n > 0) fresh.merge(aspect, n, ResourceAmounts::add);
        });
        // A read can include write-only storage. Keep each failed aspect capped across unrelated
        // events and other rejected transactions. The periodic poll retries silent permission changes.
        if (retry) {
            // Keep inaccessible entries hidden even when the recipe search runs less often
            // than the fallback poll. Only probe keys that previously failed.
            limits.entrySet().removeIf(entry -> {
                Aspect aspect = entry.getKey();
                long stored = fresh.getOrDefault(aspect, 0L);
                if (stored == 0) return true;
                long possible = endpoint.extractEssentia(aspect, stored, true);
                if (possible >= stored) return true;
                entry.setValue(Math.max(0L, possible));
                return false;
            });
        }
        if (rejected != null && available < fresh.getOrDefault(rejected, 0L)) {
            limits.put(rejected, Math.max(0L, available));
        }
        limits.forEach((aspect, limit) -> {
            if (limit == 0L) fresh.remove(aspect);
            else fresh.computeIfPresent(aspect, (a, n) -> Math.min(n, limit));
        });
        if (!fresh.equals(snapshot)) snapshot = Collections.unmodifiableMap(fresh);
        for (MEAspectInputBehavior bus : members) {
            if (retry) bus.resetPoll();
            bus.receive(key, snapshot);
        }
    }

    void debit(Map<Aspect, Long> debits) {
        Map<Aspect, Long> next = new HashMap<>(snapshot);
        debits.forEach((aspect, n) -> {
            next.computeIfPresent(aspect, (a, old) -> old > n ? old - n : null);
            limits.computeIfPresent(aspect, (a, limit) -> Math.max(0L, limit - n));
        });
        snapshot = Collections.unmodifiableMap(next);
        for (MEAspectInputBehavior bus : members) bus.receiveDebit(key, snapshot, debits);
    }
}
