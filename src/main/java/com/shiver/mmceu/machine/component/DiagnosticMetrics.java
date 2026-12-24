package com.shiver.mmceu.machine.component;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;

public final class DiagnosticMetrics {
    public enum BlockingReason {
        NONE, UNFORMED, CHUNK_UNLOADED, REDSTONE_DISABLED, MISSING_INPUT, OUTPUT_FULL, ENERGY_INSUFFICIENT, PARALLEL_CAPPED
    }

    private final RollingMicrosWindow window = new RollingMicrosWindow();
    private MachineState state = MachineState.UNFORMED;
    private BlockingReason reason = BlockingReason.UNFORMED;
    private long calls;

    public MachineState state() { return state; }
    public BlockingReason reason() { return reason; }
    public long activeCalls() { return calls; }
    public void recordActive(long nanos) { calls++; window.recordNanos(nanos); }
    public RollingMicrosWindow.Snapshot timings() { return window.snapshot(); }

    public int update(MachineState next, BlockingReason blocking) {
        int mask = state != next ? DeltaSyncTracker.STATE : 0;
        if (reason != blocking) mask |= DeltaSyncTracker.DIAGNOSTIC;
        state = next;
        reason = blocking;
        return mask;
    }
}
