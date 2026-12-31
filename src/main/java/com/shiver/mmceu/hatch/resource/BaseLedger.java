package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import java.util.IdentityHashMap;

public abstract class BaseLedger<K, S> implements ResourceLedgerView<K, S> {
    private Object first;
    private IdentityHashMap<Object, Boolean> others;
    private boolean sharedSource;

    public final boolean isSharedSource() {
        return sharedSource;
    }

    public final void markSharedSource() {
        sharedSource = true;
    }

    public boolean supportsSharedInputs() {
        return false;
    }

    public BaseLedger<K, S> sharedInputs() {
        return null;
    }

    public void shareInputs(BaseLedger<K, S> suffix) {
        throw new UnsupportedOperationException(getClass().getName() + " does not support shared inputs");
    }

    public void copyLocalTo(BaseLedger<K, S> target) {
        throw new UnsupportedOperationException(getClass().getName() + " does not support local copy");
    }

    /** Number of distinct positive local keys (excluding shared suffix), or -1 if not supported. */
    public int localKeyCount() {
        return -1;
    }

    public K localKey(int index) {
        throw new UnsupportedOperationException(getClass().getName() + " does not expose indexed local keys");
    }

    protected final boolean include(Object handler) {
        if (first == handler) return false;
        if (first == null) {
            first = handler;
            return true;
        }
        if (others == null) others = new IdentityHashMap<>(4);
        return others.put(handler, Boolean.TRUE) == null;
    }

    public final void detachSources() {
        first = null;
        if (others != null) others.clear();
    }

    @Override
    public void clear() {
        detachSources();
    }

    protected final void copySourcesTo(BaseLedger<K, S> scratch) {
        scratch.clear();
        scratch.first = first;
        if (others != null && !others.isEmpty()) {
            if (scratch.others == null) scratch.others = new IdentityHashMap<>(others.size());
            scratch.others.putAll(others);
        }
    }
}
