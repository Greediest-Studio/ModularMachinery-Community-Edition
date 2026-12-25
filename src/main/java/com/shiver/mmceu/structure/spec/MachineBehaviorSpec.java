package com.shiver.mmceu.structure.spec;

import java.util.List;
import java.util.Objects;

public final class MachineBehaviorSpec {
    public enum FailurePolicy {
        RESET,
        STILL,
        DECREASE
    }

    public static final int DEFAULT_MAX_PARALLELISM = 2048;
    public final boolean parallelizable;
    public final int internalParallelism, maxParallelism;
    public final int defaultParallelLimit;
    public final FailurePolicy failurePolicy;
    public final List<String> smartInterfacePresets;
    public final java.util.Map<String, String> smartFailures;
    public final java.util.Map<String, SmartInfo> smartInfo;

    public static final class SmartInfo {
        public final String headerInfo, valueInfo, footerInfo;
        public final float defaultValue;

        public SmartInfo(String header, String value, String footer, float defaultValue) {
            this.headerInfo = header == null ? "" : header;
            this.valueInfo = value == null ? "" : value;
            this.footerInfo = footer == null ? "" : footer;
            this.defaultValue = defaultValue;
        }
    }

    public final boolean ignoreOutputOverflow;
    public final boolean evenParallelismDistribution;

    public MachineBehaviorSpec(
            int defaultParallelLimit,
            FailurePolicy failurePolicy,
            List<String> smartInterfacePresets,
            boolean ignoreOutputOverflow) {
        this(defaultParallelLimit, failurePolicy, smartInterfacePresets, ignoreOutputOverflow, false);
    }

    public MachineBehaviorSpec(
            int defaultParallelLimit,
            FailurePolicy failurePolicy,
            List<String> smartInterfacePresets,
            boolean ignoreOutputOverflow,
            boolean evenParallelismDistribution) {
        this(
                true,
                1,
                defaultParallelLimit,
                failurePolicy,
                smartInterfacePresets,
                ignoreOutputOverflow,
                evenParallelismDistribution);
    }

    public MachineBehaviorSpec(
            boolean parallelizable,
            int internalParallelism,
            int maxParallelism,
            FailurePolicy failurePolicy,
            List<String> smartInterfacePresets,
            boolean ignoreOutputOverflow,
            boolean evenParallelismDistribution) {
        this(
                parallelizable,
                internalParallelism,
                maxParallelism,
                failurePolicy,
                smartInterfacePresets,
                ignoreOutputOverflow,
                evenParallelismDistribution,
                java.util.Collections.emptyMap());
    }

    public MachineBehaviorSpec(
            boolean parallelizable,
            int internalParallelism,
            int maxParallelism,
            FailurePolicy failurePolicy,
            List<String> smartInterfacePresets,
            boolean ignoreOutputOverflow,
            boolean evenParallelismDistribution,
            java.util.Map<String, String> smartFailures) {
        this(
                parallelizable,
                internalParallelism,
                maxParallelism,
                failurePolicy,
                smartInterfacePresets,
                ignoreOutputOverflow,
                evenParallelismDistribution,
                smartFailures,
                java.util.Collections.emptyMap());
    }

    public MachineBehaviorSpec(
            boolean parallelizable,
            int internalParallelism,
            int maxParallelism,
            FailurePolicy failurePolicy,
            List<String> smartInterfacePresets,
            boolean ignoreOutputOverflow,
            boolean evenParallelismDistribution,
            java.util.Map<String, String> smartFailures,
            java.util.Map<String, SmartInfo> smartInfo) {
        this.smartInfo = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(smartInfo));
        this.smartFailures = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(smartFailures));
        if (internalParallelism < 1 || maxParallelism < 1) {
            throw new IllegalArgumentException("Invalid parallel limit");
        }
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
