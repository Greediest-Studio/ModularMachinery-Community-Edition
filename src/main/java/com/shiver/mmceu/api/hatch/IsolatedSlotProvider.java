package com.shiver.mmceu.api.hatch;

import com.shiver.mmceu.api.resource.ResourceType;

import java.util.List;

/**
 * Optional hatch behavior exposing per-slot isolated resource scopes and recipe lifecycle callbacks
 * (such as AE2 ME Pattern Providers operating in ISOLATED / BLOCKING / SMART_BLOCKING modes).
 */
public interface IsolatedSlotProvider extends HatchBehavior {
    /** True when this provider currently isolates each pattern slot into its own resource group. */
    boolean isIsolatedMode();

    /** Total number of addressable isolated slots (typically 36). */
    int isolatedSlotCount();

    /** True when the specified slot currently holds non-empty isolated material. */
    boolean hasIsolatedSlotContent(int slot);

    /**
     * Compact O(1) signature encoding {@link #isIsolatedMode()} and slot occupancy so
     * {@code HatchBusIndex} only rebuilds routing buckets when isolated topology changes.
     */
    long isolatedOccupancySignature();

    /** Collect handlers belonging exclusively to the specified isolated slot (excluding shared buffers). */
    <H> void collectIsolatedSlotHandlers(int slot, ResourceType<?, ?, H> type, List<H> out);

    /** Notified on the server thread when a controller commits a recipe using this provider. */
    default void onControllerRecipeStarted(int isolatedSlot) {}

    /** Notified on the server thread when a controller finishes or aborts a recipe using this provider. */
    default void onControllerRecipeFinished(int isolatedSlot) {}

    /** Notified on the server thread when a controller has no remaining running recipe slots. */
    default void onControllerIdle() {}
}
