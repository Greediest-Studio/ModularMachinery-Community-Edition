package com.shiver.mmceu.structure.spec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class MachineBehaviorSpec {
    public enum FailurePolicy {
        RESET,
        STILL,
        DECREASE
    }

    public final boolean parallelizable;
    public final int internalParallelism, maxParallelism;
    public final int defaultParallelLimit;
    public final FailurePolicy failurePolicy;
    private final Set<String> registeredPresets;
    public final List<String> smartInterfacePresets;
    public final Map<String, String> smartFailures;
    public final Map<String, SmartInfo> smartInfo;

    public static final class SmartInfo {
        public final String headerInfo, valueInfo, footerInfo, jeiTooltip;
        public final float defaultValue;
        public final int priority, jeiTooltipArgsCount;

        public SmartInfo(String header, String value, String footer, float defaultValue) {
            this(header, value, footer, defaultValue, 0, "", 2);
        }

        public SmartInfo(String header, String value, String footer, float defaultValue, int priority) {
            this(header, value, footer, defaultValue, priority, "", 2);
        }

        public SmartInfo(
                String header,
                String value,
                String footer,
                float defaultValue,
                int priority,
                String jeiTooltip,
                int jeiTooltipArgsCount) {
            this.priority = priority;
            this.headerInfo = header == null ? "" : header;
            this.valueInfo = value == null ? "" : value;
            this.footerInfo = footer == null ? "" : footer;
            this.defaultValue = defaultValue;
            this.jeiTooltip = jeiTooltip == null ? "" : jeiTooltip;
            this.jeiTooltipArgsCount = jeiTooltipArgsCount;
        }
    }

    public final boolean ignoreOutputOverflow;
    public final boolean evenParallelismDistribution;
    public final boolean maintenance, muffler;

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
                Collections.emptyMap());
    }

    public MachineBehaviorSpec(
            boolean parallelizable,
            int internalParallelism,
            int maxParallelism,
            FailurePolicy failurePolicy,
            List<String> smartInterfacePresets,
            boolean ignoreOutputOverflow,
            boolean evenParallelismDistribution,
            Map<String, String> smartFailures) {
        this(
                parallelizable,
                internalParallelism,
                maxParallelism,
                failurePolicy,
                smartInterfacePresets,
                ignoreOutputOverflow,
                evenParallelismDistribution,
                smartFailures,
                Collections.emptyMap());
    }

    public MachineBehaviorSpec(
            boolean parallelizable,
            int internalParallelism,
            int maxParallelism,
            FailurePolicy failurePolicy,
            List<String> smartInterfacePresets,
            boolean ignoreOutputOverflow,
            boolean evenParallelismDistribution,
            Map<String, String> smartFailures,
            Map<String, SmartInfo> smartInfo) {
        this(
                parallelizable,
                internalParallelism,
                maxParallelism,
                failurePolicy,
                smartInterfacePresets,
                ignoreOutputOverflow,
                evenParallelismDistribution,
                smartFailures,
                smartInfo,
                false,
                false);
    }

    public MachineBehaviorSpec(
            boolean parallelizable,
            int internalParallelism,
            int maxParallelism,
            FailurePolicy failurePolicy,
            List<String> smartInterfacePresets,
            boolean ignoreOutputOverflow,
            boolean evenParallelismDistribution,
            Map<String, String> smartFailures,
            Map<String, SmartInfo> smartInfo,
            boolean maintenance,
            boolean muffler) {
        this.maintenance = maintenance;
        this.muffler = muffler;
        this.smartInfo = Collections.unmodifiableMap(new LinkedHashMap<>(smartInfo));
        this.smartFailures = Collections.unmodifiableMap(new LinkedHashMap<>(smartFailures));
        if (internalParallelism < 0 || maxParallelism < 1) {
            throw new IllegalArgumentException("Invalid parallel limit");
        }
        this.parallelizable = parallelizable;
        this.internalParallelism = internalParallelism;
        this.maxParallelism = maxParallelism;
        this.defaultParallelLimit = parallelizable ? maxParallelism : 1;
        this.failurePolicy = Objects.requireNonNull(failurePolicy);
        LinkedHashSet<String> names = new LinkedHashSet<>(smartInterfacePresets);
        names.addAll(this.smartInfo.keySet());
        names.remove("");
        registeredPresets = Collections.unmodifiableSet(names);
        List<String> ordered = new ArrayList<>(registeredPresets);
        ordered.sort(Comparator.comparingInt(this::priority).reversed());
        this.smartInterfacePresets = Collections.unmodifiableList(ordered);
        this.ignoreOutputOverflow = ignoreOutputOverflow;
        this.evenParallelismDistribution = evenParallelismDistribution;
    }

    private int priority(String type) {
        SmartInfo info = smartInfo.get(type);
        return info == null ? 0 : info.priority;
    }

    public Set<String> registeredPresets() {
        return registeredPresets;
    }
}
