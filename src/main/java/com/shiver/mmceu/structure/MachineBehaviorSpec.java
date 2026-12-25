package com.shiver.mmceu.structure;

import java.util.List;
import java.util.Objects;

public final class MachineBehaviorSpec {
    public enum FailurePolicy { RESET, STILL, DECREASE }

    public final int defaultParallelLimit;
    public final FailurePolicy failurePolicy;
    public final List<String> smartInterfacePresets;
    public final boolean ignoreOutputOverflow;
    public final boolean evenParallelismDistribution;

    public MachineBehaviorSpec(int defaultParallelLimit, FailurePolicy failurePolicy,
                               List<String> smartInterfacePresets, boolean ignoreOutputOverflow) {
        this(defaultParallelLimit, failurePolicy, smartInterfacePresets, ignoreOutputOverflow, false);
    }

    public MachineBehaviorSpec(int defaultParallelLimit, FailurePolicy failurePolicy,
                               List<String> smartInterfacePresets, boolean ignoreOutputOverflow,
                               boolean evenParallelismDistribution) {
        if (defaultParallelLimit < 1) throw new IllegalArgumentException("Invalid parallel limit");
        this.defaultParallelLimit = defaultParallelLimit;
        this.failurePolicy = Objects.requireNonNull(failurePolicy);
        this.smartInterfacePresets = MachineMeta.immutableStrings(smartInterfacePresets);
        this.ignoreOutputOverflow = ignoreOutputOverflow;
        this.evenParallelismDistribution = evenParallelismDistribution;
    }
}
