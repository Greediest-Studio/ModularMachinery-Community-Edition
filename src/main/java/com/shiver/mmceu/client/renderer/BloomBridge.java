package com.shiver.mmceu.client.renderer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One lazy optional channel registration. Commands refer only to the current frame. */
public final class BloomBridge {
    private final BooleanSupplier shaders;
    private final Supplier<Consumer<Runnable>> channel;
    private final List<Runnable> draws = new ArrayList<>();
    private boolean registered, unavailable, checked, enabled;

    public BloomBridge(BooleanSupplier shaders, Supplier<Consumer<Runnable>> channel) {
        this.shaders = shaders;
        this.channel = channel;
    }

    public void beginFrame() {
        draws.clear();
        checked = enabled = false;
    }

    public void collect(Runnable draw) {
        if (!checked) {
            checked = true;
            try {
                if (unavailable || shaders.getAsBoolean()) return;
                if (!registered) {
                    Consumer<Runnable> target = channel.get();
                    if (target == null) {
                        unavailable = true;
                        return;
                    }
                    target.accept(this::render);
                    registered = true;
                }
                enabled = true;
            } catch (RuntimeException | LinkageError missingChannel) {
                unavailable = true;
            }
        }
        if (enabled) draws.add(draw);
    }

    private void render() {
        if (!enabled) return;
        for (int i = 0; i < draws.size(); i++) draws.get(i).run();
    }

    public int size() { return draws.size(); }
}
