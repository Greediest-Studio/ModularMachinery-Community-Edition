package com.shiver.mmceu.api.resource;

/** Only opt in to concurrent access when the implementation can actually guarantee it. */
public interface ResourceHandler {
    default long getRevision() { return 0L; }

    default boolean isNativeThreadSafe() { return false; }
}
