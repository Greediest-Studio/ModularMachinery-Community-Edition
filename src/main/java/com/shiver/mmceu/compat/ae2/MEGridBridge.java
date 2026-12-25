package com.shiver.mmceu.compat.ae2;

public interface MEGridBridge {
    boolean powered();

    boolean hasChannels();

    void notifyPatternsChanged();
}
