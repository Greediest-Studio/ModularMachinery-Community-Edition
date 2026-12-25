package com.shiver.mmceu.api.event;

import com.shiver.mmceu.api.machine.ExecutionSlotView;
import com.shiver.mmceu.api.machine.MachineHandle;
import java.util.Objects;
import javax.annotation.Nullable;

public class InternalMachineEvent {
    public final MachineEventType type;
    public final MachineHandle machine;

    @Nullable
    public final ExecutionSlotView slot;

    public final long tick;
    private boolean cancelled;
    private String failureReason;

    public InternalMachineEvent(
            MachineEventType type, MachineHandle machine, @Nullable ExecutionSlotView slot, long tick) {
        this.type = Objects.requireNonNull(type);
        this.machine = Objects.requireNonNull(machine);
        this.slot = slot;
        this.tick = tick;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancel() {
        cancelled = true;
    }

    @Nullable
    public String failureReason() {
        return failureReason;
    }

    public void fail(String reason) {
        failureReason = Objects.requireNonNull(reason);
        cancelled = true;
    }
}
