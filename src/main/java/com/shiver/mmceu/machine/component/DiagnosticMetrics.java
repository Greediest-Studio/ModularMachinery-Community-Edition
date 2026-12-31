package com.shiver.mmceu.machine.component;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.SlotState;

public final class DiagnosticMetrics {
    public enum BlockingReason {
        NONE,
        UNFORMED,
        CHUNK_UNLOADED,
        REDSTONE_DISABLED,
        MISSING_INPUT,
        OUTPUT_FULL,
        ENERGY_INSUFFICIENT,
        PARALLEL_CAPPED
    }

    private final RollingMicrosWindow window = new RollingMicrosWindow();
    private MachineState state = MachineState.UNFORMED;
    private BlockingReason reason = BlockingReason.UNFORMED;
    private long calls;
    private String recipeFailure;

    private String hatchFailure;

    public void hatchFailure(String key) {
        hatchFailure = key;
    }

    public String recipeFailure() {
        return hatchFailure == null ? recipeFailure : hatchFailure;
    }

    public void recipeFailure(String message) {
        recipeFailure = message;
    }

    public MachineState state() {
        return state;
    }

    public BlockingReason reason() {
        return reason;
    }

    public long activeCalls() {
        return calls;
    }

    public void recordActive(long nanos) {
        calls++;
        window.recordNanos(nanos);
    }

    public RollingMicrosWindow.Snapshot timings() {
        return window.snapshot();
    }

    public int evaluate(StructureState formation, boolean disabled, ExecutionSlotPool pool, boolean machineTick) {
        MachineState next;
        BlockingReason reason = BlockingReason.NONE;
        if (formation == StructureState.PARTIAL_UNLOADED) {
            next = MachineState.PARTIAL_UNLOADED;
            reason = BlockingReason.CHUNK_UNLOADED;
        } else if (formation == StructureState.UNFORMED) {
            next = MachineState.UNFORMED;
            reason = BlockingReason.UNFORMED;
        } else if (disabled) {
            next = MachineState.REDSTONE_DISABLED;
            reason = BlockingReason.REDSTONE_DISABLED;
        } else if (pool.has(SlotState.ACTIVE_TICK) || machineTick) {
            next = MachineState.ACTIVE_TICK;
            reason = pool.stalled();
        } else if (pool.has(SlotState.OUTPUT_BLOCKED)) {
            next = MachineState.OUTPUT_BLOCKED;
            reason = BlockingReason.OUTPUT_FULL;
        } else if (pool.has(SlotState.TIMED_WAIT)) {
            next = MachineState.TIMED_WAIT;
        } else {
            next = MachineState.SLEEP;
            reason = BlockingReason.MISSING_INPUT;
        }
        return update(next, reason);
    }

    public int update(MachineState next, BlockingReason blocking) {
        int mask = state != next ? DeltaSyncTracker.STATE : 0;
        if (reason != blocking) {
            mask |= DeltaSyncTracker.DIAGNOSTIC;
        }
        state = next;
        reason = blocking;
        return mask;
    }
}
