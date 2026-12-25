package com.shiver.mmceu.api.machine;

import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public interface ExecutionSlotView {
    int slotIndex();

    boolean active();

    int parallelism();

    long startTick();

    long durationTicks();

    long elapsedTicks();

    @Nullable
    ResourceLocation recipeId();

    boolean timedWait();

    default long energyPerTick(boolean input) {
        return 0;
    }

    default java.util.List<ExecutionPreview> outputPreview() {
        return java.util.Collections.emptyList();
    }

    default java.util.List<net.minecraft.item.ItemStack> dynamicOutputs() {
        return java.util.Collections.emptyList();
    }
}
