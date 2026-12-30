package com.shiver.mmceu.api.hatch;

import com.shiver.mmceu.api.resource.ResourceType;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.capabilities.ICapabilityProvider;

public interface HatchContext {
    HatchSpec spec();

    default int filterLimit(int slot, net.minecraft.item.ItemStack stack) {
        return Integer.MAX_VALUE;
    }

    default HatchRole ioRole() {
        return spec().role();
    }

    long getRevision();

    void notifyContentChanged(int resourceMask);

    default void resetCoalescingWindow() {}

    default void updateFilterTarget(int slot, int target) {}

    default void batchChanges(Runnable operation) {
        operation.run();
    }

    long currentTick();

    void markDirty();

    @Nullable
    World world();

    BlockPos pos();

    @Nullable
    <B extends HatchBehavior> B behavior(Class<B> type);

    default <T> void collectResourceHandlers(ResourceType<?, ?, T> type, List<T> out) {}

    @Nullable
    default ICapabilityProvider neighbor(EnumFacing direction) {
        World world = world();
        BlockPos target = pos().offset(direction);
        return world != null && world.isBlockLoaded(target) ? world.getTileEntity(target) : null;
    }
}
