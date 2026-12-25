package com.shiver.mmceu.structure.spec;

import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;

public final class MachineVisualSpec {
    @Nullable
    public final ResourceLocation modelId;

    public final boolean hideStructure;

    @Nullable
    public final AxisAlignedBB controllerBounds;

    public final int displayColor;

    @Nullable
    public final ResourceLocation controllerGuiBackground;

    @Nullable
    public final ResourceLocation factoryGuiBackground;

    public MachineVisualSpec(
            @Nullable ResourceLocation modelId,
            boolean hideStructure,
            @Nullable AxisAlignedBB controllerBounds,
            int displayColor) {
        this(modelId, hideStructure, controllerBounds, displayColor, null, null);
    }

    public MachineVisualSpec(
            @Nullable ResourceLocation modelId,
            boolean hideStructure,
            @Nullable AxisAlignedBB controllerBounds,
            int displayColor,
            @Nullable ResourceLocation controllerGuiBackground,
            @Nullable ResourceLocation factoryGuiBackground) {
        if ((displayColor & 0xff000000) != 0) {
            throw new IllegalArgumentException("Expected RGB");
        }
        this.modelId = modelId;
        this.hideStructure = hideStructure;
        this.controllerBounds = controllerBounds;
        this.displayColor = displayColor;
        this.controllerGuiBackground = controllerGuiBackground;
        this.factoryGuiBackground = factoryGuiBackground;
    }
}
