package com.shiver.mmceu.api.resource;

public interface ResourceHandler {
    interface Gauge {
        long amount();

        long capacity();

        String unit();
    }

    default long getRevision() {
        return 0L;
    }

    default boolean isNativeThreadSafe() {
        return false;
    }
}
