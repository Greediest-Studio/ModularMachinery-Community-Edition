package com.shiver.mmceu.compat.top;

@FunctionalInterface
public interface TopLineSink {
    void line(String text);
    default void item(net.minecraft.item.ItemStack stack) {
        line(stack.getDisplayName() + " ×" + stack.getCount());
    }
    default void progress(long value, long total) { line(value + "/" + total); }
}
