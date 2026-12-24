package com.shiver.mmceu.api.hatch;

import com.shiver.mmceu.api.resource.ResourceType;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.Capability;

import javax.annotation.Nullable;
import java.util.List;

public interface HatchBehavior {
    /** Stateless instances can be shared. Mutable prototypes must override this or use a supplier. */
    default HatchBehavior newInstance() { return this; }
    default boolean requiresTick() { return false; }
    default void onAttach(HatchContext ctx) {}
    default void onLoad(HatchContext ctx) {}
    default void onPlaced(HatchContext ctx, net.minecraft.entity.EntityLivingBase placer) {}
    default void onTick(HatchContext ctx) {}
    default void onUnload(HatchContext ctx) {}
    /** A configuration template, never an item debit or credit. Empty clears the slot. */
    default void onFilterChanged(int slot, ItemStack template, int target) {}
    default void readFromNbt(HatchContext ctx, NBTTagCompound tag) {}
    default void writeToNbt(HatchContext ctx, NBTTagCompound tag) {}

    default boolean hasCapability(HatchContext ctx, Capability<?> cap, @Nullable EnumFacing facing) {
        return getCapability(ctx, cap, facing) != null;
    }

    @Nullable
    default <T> T getCapability(HatchContext ctx, Capability<T> cap, @Nullable EnumFacing facing) { return null; }

    default <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {}
}
