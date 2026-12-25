package com.shiver.mmceu.api.resource;

@FunctionalInterface
public interface ResourceJeiRenderer<S> {
    void render(S stack, int x, int y, Context context);

    interface Context {
        void drawText(String text, int x, int y, int color);
    }
}
