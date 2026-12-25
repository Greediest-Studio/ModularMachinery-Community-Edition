package com.shiver.mmceu.api.machine;

import java.util.List;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

public interface MachineHandle {
    ResourceLocation machineId();

    MachineState state();

    EnumFacing facing();

    int mode();

    long modeVersion();

    List<? extends ExecutionSlotView> slots();
}
