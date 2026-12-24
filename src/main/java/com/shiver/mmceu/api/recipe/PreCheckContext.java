package com.shiver.mmceu.api.recipe;

import com.shiver.mmceu.api.resource.ResourceType;

/** Supplements are additional real sources, debited only if this attempt wins and commits. */
public interface PreCheckContext {
    ConditionContext conditions();
    int groupId();
    void cancel(String reasonKey);
    String cancellation();
    <H> void supply(ResourceType<?, ?, H> type, String selector, H source);
    void multiply(ResourceType<?, ?, ?> type, double input, double output, double duration);
    boolean inputsMutated();
    boolean modifiersMutated();
}
