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
    default long energyPerTick(boolean input) { return 0; }
    default java.util.List<ExecutionPreview> outputPreview() { return java.util.Collections.emptyList(); }
    default java.util.List<net.minecraft.item.ItemStack> dynamicOutputs() { return java.util.Collections.emptyList(); }
}
