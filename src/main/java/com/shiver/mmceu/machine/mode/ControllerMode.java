package com.shiver.mmceu.machine.mode;

import java.util.Objects;

public final class ControllerMode {
    public final String id, displayName;
    public final int bitIndex;

    public ControllerMode(String id, int bitIndex, String displayName) {
        if (id.isEmpty() || bitIndex < 0 || bitIndex >= Integer.SIZE) throw new IllegalArgumentException("Invalid mode");
        this.id = id;
        this.bitIndex = bitIndex;
        this.displayName = Objects.requireNonNull(displayName);
    }
}
