package com.shiver.mmceu.api.hatch;

import com.shiver.mmceu.api.resource.ResourceType;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.capabilities.ICapabilityProvider;

import javax.annotation.Nullable;
import java.util.List;

public interface HatchContext {
    HatchSpec spec();
    default int filterLimit(int slot, net.minecraft.item.ItemStack stack) { return Integer.MAX_VALUE; }
    default HatchRole ioRole() { return spec().role(); }
    long getRevision();
    void notifyContentChanged(int resourceMask);
    /** Group the writes of a single logical operation into one revision, including all changed bits. */
    default void batchChanges(Runnable operation) { operation.run(); }
    long currentTick();
    void markDirty();
    @Nullable World world();
    BlockPos pos();
    @Nullable <B extends HatchBehavior> B behavior(Class<B> type);

    default <T> void collectResourceHandlers(ResourceType<?, ?, T> type, List<T> out) {}

    /** Never load a neighboring chunk for automation. */
    @Nullable
    default ICapabilityProvider neighbor(EnumFacing direction) {
        World world = world();
        BlockPos target = pos().offset(direction);
        return world != null && world.isBlockLoaded(target) ? world.getTileEntity(target) : null;
    }
}
