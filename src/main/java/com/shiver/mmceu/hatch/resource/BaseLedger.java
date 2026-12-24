package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.resource.ResourceLedgerView;

import java.util.IdentityHashMap;

/** A controller can expose the same physical handler via more than one hatch. */
public abstract class BaseLedger<K, S> implements ResourceLedgerView<K, S> {
    private final IdentityHashMap<Object, Boolean> sources = new IdentityHashMap<>();

    protected final boolean include(Object handler) { return sources.put(handler, Boolean.TRUE) == null; }

    /** Once aggregation is complete a detached search needs balances only. */
    public final void detachSources() { sources.clear(); }

    @Override public void clear() { sources.clear(); }

    protected final void copySourcesTo(BaseLedger<K, S> scratch) {
        scratch.clear();
        scratch.sources.putAll(sources);
    }
}
