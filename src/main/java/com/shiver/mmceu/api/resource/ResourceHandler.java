package com.shiver.mmceu.api.resource;

/** Only opt in to concurrent access when the implementation can actually guarantee it. */
public interface ResourceHandler {
    /** Optional scalar readout for single-reservoir handlers, independent of client libraries. */
    interface Gauge {
        long amount();
        long capacity();
        String unit();
    }

    default long getRevision() { return 0L; }

    default boolean isNativeThreadSafe() { return false; }
}
