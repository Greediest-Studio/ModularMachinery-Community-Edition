package com.shiver.mmceu.compat.top;

public final class TopContext {
    public final boolean extended, sneaking, client;
    public TopContext(boolean extended, boolean sneaking, boolean client) {
        this.extended = extended;
        this.sneaking = sneaking;
        this.client = client;
    }
    public boolean detailed() { return extended || sneaking; }
}
