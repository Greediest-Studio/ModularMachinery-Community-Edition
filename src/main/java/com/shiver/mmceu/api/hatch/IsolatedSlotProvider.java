package com.shiver.mmceu.api.hatch;

import com.shiver.mmceu.api.resource.ResourceType;
import java.util.List;

public interface IsolatedSlotProvider extends HatchBehavior {
    boolean isIsolatedMode();

    int isolatedSlotCount();

    boolean hasIsolatedSlotContent(int slot);

    long isolatedOccupancySignature();

    <H> void collectIsolatedSlotHandlers(int slot, ResourceType<?, ?, H> type, List<H> out);

    default void onControllerRecipeStarted(int isolatedSlot) {}

    default void onControllerRecipeFinished(int isolatedSlot) {}

    default void onControllerIdle() {}
}
