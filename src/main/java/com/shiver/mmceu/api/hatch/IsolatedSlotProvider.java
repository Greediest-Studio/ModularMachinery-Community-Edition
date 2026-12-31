package com.shiver.mmceu.api.hatch;

import com.shiver.mmceu.api.resource.ResourceType;
import java.util.List;

public interface IsolatedSlotProvider extends HatchBehavior {
    boolean isIsolatedMode();

    default net.minecraft.util.math.BlockPos providerPosition() {
        return null;
    }

    default void onCraftCompleted() {}

    int isolatedSlotCount();

    boolean hasIsolatedSlotContent(int slot);

    long isolatedOccupancySignature();

    /** Advances when the handlers of an occupied slot change without changing its occupancy. */
    default long isolatedLayoutVersion() {
        return 0L;
    }

    <H> void collectIsolatedSlotHandlers(int slot, ResourceType<?, ?, H> type, List<H> out);

    default void onControllerRecipeStarted(int isolatedSlot) {}

    default void onControllerRecipeFinished(int isolatedSlot) {}

    default void onControllerIdle() {}
}
