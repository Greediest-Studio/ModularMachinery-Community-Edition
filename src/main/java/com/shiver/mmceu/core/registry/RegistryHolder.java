package com.shiver.mmceu.core.registry;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Publish on the owning server thread. A reader needs only one volatile read per operation. */
public final class RegistryHolder {
    public static final RegistryHolder GLOBAL = new RegistryHolder();
    private static final Logger LOG = Logger.getLogger(RegistryHolder.class.getName());
    private final List<WeakReference<ReloadListener>> listeners = new ArrayList<>();
    private volatile RegistrySnapshot current;
    private boolean notifying;

    public RegistrySnapshot current() { return current; }

    public synchronized void register(ReloadListener listener) {
        Objects.requireNonNull(listener);
        unregister(listener);
        listeners.add(new WeakReference<>(listener));
    }

    public synchronized void unregister(ReloadListener listener) {
        listeners.removeIf(ref -> ref.get() == null || ref.get() == listener);
    }

    /** Returns the displaced snapshot. No previous generation is stored by the holder. */
    public RegistrySnapshot swap(RegistrySnapshot next) {
        return swap(next, () -> {});
    }

    /** The script generation pointer changes only after all publication checks pass. */
    synchronized RegistrySnapshot swap(RegistrySnapshot next, Runnable publishScripts) {
        if (notifying) throw new IllegalStateException("Nested registry publication");
        if (!next.report.valid() || !next.machines.keySet().equals(next.books.keySet()))
            throw new IllegalArgumentException("Invalid registry " + next.report.diagnostics);
        RegistrySnapshot old = current;
        if (old != null && next.snapshotVersion <= old.snapshotVersion)
            throw new IllegalArgumentException("Stale registry generation");
        listeners.removeIf(ref -> ref.get() == null);
        List<WeakReference<ReloadListener>> targets = new ArrayList<>(listeners);
        publishScripts.run();
        current = next;
        notifying = true;
        try {
            for (WeakReference<ReloadListener> ref : targets) {
                ReloadListener listener = ref.get();
                if (listener == null) continue;
                try { listener.onRegistryReloaded(next); }
                catch (RuntimeException | LinkageError e) {
                    LOG.log(Level.SEVERE, "Registry listener failed for generation " + next.snapshotVersion, e);
                }
            }
        } finally { notifying = false; }
        return old;
    }
}
