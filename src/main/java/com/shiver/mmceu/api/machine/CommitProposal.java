package com.shiver.mmceu.api.machine;

import java.util.Objects;

/** Extend with the frozen recipe and its transaction plan. The original search versions travel with it. */
public class CommitProposal {
    public final SearchVersionSnapshot versions;
    public final int slotIndex;
    public final long durationTicks;
    public final boolean hasPerTickRequirement, hasRecipeTickEvent, hasFactoryRecipeTickEvent;

    public CommitProposal(SearchVersionSnapshot versions, int slotIndex, long durationTicks,
                          boolean perTickRequirement, boolean recipeTick, boolean factoryRecipeTick) {
        if (slotIndex < 0 || durationTicks < 1) throw new IllegalArgumentException("Invalid slot or duration");
        this.versions = Objects.requireNonNull(versions);
        this.slotIndex = slotIndex;
        this.durationTicks = durationTicks;
        hasPerTickRequirement = perTickRequirement;
        hasRecipeTickEvent = recipeTick;
        hasFactoryRecipeTickEvent = factoryRecipeTick;
    }

    public boolean timedWait() {
        return !hasPerTickRequirement && !hasRecipeTickEvent && !hasFactoryRecipeTickEvent;
    }
}
