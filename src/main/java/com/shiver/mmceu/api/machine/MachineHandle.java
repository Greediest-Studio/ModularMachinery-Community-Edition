package com.shiver.mmceu.api.machine;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

import java.util.List;

/** Read-only controller surface for events and scripting adapters. */
public interface MachineHandle {
    ResourceLocation machineId();
    MachineState state();
    EnumFacing facing();
    int mode();
    long modeVersion();
    /** Implementations expose an unmodifiable list. */
    List<? extends ExecutionSlotView> slots();
}
