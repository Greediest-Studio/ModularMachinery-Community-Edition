package com.shiver.mmceu.structure;

import java.util.List;
import java.util.Objects;

public final class MachineBehaviorSpec {
    public enum FailurePolicy { RESET, STILL, DECREASE }

    public static final int DEFAULT_MAX_PARALLELISM = 2048;
    public final boolean parallelizable;
    public final int internalParallelism, maxParallelism;
    /** Static ceiling for existing machine metadata consumers. */
    public final int defaultParallelLimit;
    public final FailurePolicy failurePolicy;
    public final List<String> smartInterfacePresets;
    public final java.util.Map<String, String> smartFailures;
    public final boolean ignoreOutputOverflow;
    public final boolean evenParallelismDistribution;

    public MachineBehaviorSpec(int defaultParallelLimit, FailurePolicy failurePolicy,
                               List<String> smartInterfacePresets, boolean ignoreOutputOverflow) {
        this(defaultParallelLimit, failurePolicy, smartInterfacePresets, ignoreOutputOverflow, false);
    }

    public MachineBehaviorSpec(int defaultParallelLimit, FailurePolicy failurePolicy,
                               List<String> smartInterfacePresets, boolean ignoreOutputOverflow,
                               boolean evenParallelismDistribution) {
        this(true, 1, defaultParallelLimit, failurePolicy, smartInterfacePresets, ignoreOutputOverflow, evenParallelismDistribution);
    }

    public MachineBehaviorSpec(boolean parallelizable, int internalParallelism, int maxParallelism,
                               FailurePolicy failurePolicy, List<String> smartInterfacePresets,
                               boolean ignoreOutputOverflow, boolean evenParallelismDistribution) {
        this(parallelizable, internalParallelism, maxParallelism, failurePolicy, smartInterfacePresets,
                ignoreOutputOverflow, evenParallelismDistribution, java.util.Collections.emptyMap());
    }

    public MachineBehaviorSpec(boolean parallelizable, int internalParallelism, int maxParallelism,
                               FailurePolicy failurePolicy, List<String> smartInterfacePresets,
                               boolean ignoreOutputOverflow, boolean evenParallelismDistribution,
                               java.util.Map<String, String> smartFailures) {
        this.smartFailures = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(smartFailures));
        if (internalParallelism < 1 || maxParallelism < 1) throw new IllegalArgumentException("Invalid parallel limit");
        this.parallelizable = parallelizable;
        this.internalParallelism = internalParallelism;
        this.maxParallelism = maxParallelism;
        this.defaultParallelLimit = parallelizable ? maxParallelism : 1;
        this.failurePolicy = Objects.requireNonNull(failurePolicy);
        this.smartInterfacePresets = MachineMeta.immutableStrings(smartInterfacePresets);
        this.ignoreOutputOverflow = ignoreOutputOverflow;
        this.evenParallelismDistribution = evenParallelismDistribution;
    }
}
