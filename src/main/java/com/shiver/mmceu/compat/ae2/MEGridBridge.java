package com.shiver.mmceu.compat.ae2;

/** Snapshot queries run when a node is attached or its topology changes. */
public interface MEGridBridge {
    boolean powered();
    boolean hasChannels();
    void notifyPatternsChanged();
}
