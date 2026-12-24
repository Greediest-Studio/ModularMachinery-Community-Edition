package com.shiver.mmceu.structure;

import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;

import javax.annotation.Nullable;

public final class MachineVisualSpec {
    @Nullable public final ResourceLocation modelId;
    public final boolean hideStructure;
    @Nullable public final AxisAlignedBB controllerBounds;
    public final int displayColor;

    public MachineVisualSpec(@Nullable ResourceLocation modelId, boolean hideStructure,
                             @Nullable AxisAlignedBB controllerBounds, int displayColor) {
        if ((displayColor & 0xff000000) != 0) throw new IllegalArgumentException("Expected RGB");
        this.modelId = modelId;
        this.hideStructure = hideStructure;
        this.controllerBounds = controllerBounds;
        this.displayColor = displayColor;
    }
}
