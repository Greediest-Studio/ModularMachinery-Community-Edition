package com.shiver.mmceu.api.machine;

import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;

/** Read-only live view, valid on the controller thread. */
public interface ExecutionSlotView {
    int slotIndex();
    boolean active();
    int parallelism();
    long startTick();
    long durationTicks();
    long elapsedTicks();
    @Nullable ResourceLocation recipeId();
    boolean timedWait();
    default java.util.List<net.minecraft.item.ItemStack> dynamicOutputs() { return java.util.Collections.emptyList(); }
}
