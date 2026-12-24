package com.shiver.mmceu.api.resource;

/** The client adapter supplies the drawing context without exposing its GUI toolkit. */
@FunctionalInterface
public interface ResourceJeiRenderer<S> {
    void render(S stack, int x, int y, Context context);

    interface Context {
        void drawText(String text, int x, int y, int color);
    }
}
