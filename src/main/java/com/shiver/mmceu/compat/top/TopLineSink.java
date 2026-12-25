package com.shiver.mmceu.compat.top;

import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

/** Text-only consumers can use a method reference. The TOP adapter also preserves layout and icons. */
@FunctionalInterface
public interface TopLineSink {
    void line(String text);
    default TopLineSink box() { return this; }
    default void item(ItemStack stack) { item(stack, Integer.toString(stack.getCount())); }
    default void progress(long elapsed, long total) { line(elapsed + "/" + total); }
    default void item(ItemStack icon, String amount) { line(icon.getDisplayName() + " ×" + amount); }
    default void material(ResourceLocation texture, int tint, String label, String amount) {
        line(label + " ×" + amount);
    }
    default void progress(long elapsed, long total, String label, boolean failed) {
        line(TopLang.loc("top.recipe.progress") + ":  " + label);
    }
}
