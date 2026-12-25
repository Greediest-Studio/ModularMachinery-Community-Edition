package com.shiver.mmceu.compat.top;

import java.util.UUID;
import java.util.function.Predicate;

public final class TopContext {
    public final boolean extended, sneaking, client;
    public final UUID viewer;
    public final boolean factory, requiresBlueprint;
    public final Predicate<String> loaded;

    public TopContext(boolean extended, boolean sneaking, boolean client) {
        this(extended, sneaking, client, null, false, false, id -> false);
    }

    public TopContext(
            boolean extended,
            boolean sneaking,
            boolean client,
            UUID viewer,
            boolean factory,
            boolean requiresBlueprint,
            Predicate<String> loaded) {
        this.extended = extended;
        this.sneaking = sneaking;
        this.client = client;
        this.viewer = viewer;
        this.factory = factory;
        this.requiresBlueprint = requiresBlueprint;
        this.loaded = loaded;
    }

    public boolean detailed() {
        return extended || sneaking;
    }
}
