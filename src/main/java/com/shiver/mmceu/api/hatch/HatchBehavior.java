package com.shiver.mmceu.api.hatch;

import com.shiver.mmceu.api.resource.ResourceType;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.capabilities.Capability;

public interface HatchBehavior {
    default HatchBehavior newInstance() {
        return this;
    }

    default boolean requiresTick() {
        return false;
    }

    default void onAttach(HatchContext ctx) {}

    default void onLoad(HatchContext ctx) {}

    default void onPlaced(HatchContext ctx, net.minecraft.entity.EntityLivingBase placer) {}

    default void onTick(HatchContext ctx) {}

    default void onClientTick(HatchContext ctx) {}

    /** PASS delegates to the remaining behaviors and normal block interaction. */
    default EnumActionResult onActivated(HatchContext ctx, EntityPlayer player, EnumHand hand) {
        return EnumActionResult.PASS;
    }

    default void onNeighborChanged(HatchContext ctx, BlockPos from) {}

    default void onBlockStateChanged(HatchContext ctx, IBlockState before, IBlockState after) {}

    default void onUnload(HatchContext ctx) {}

    default void onBroken(HatchContext ctx) {}

    default void onFilterChanged(int slot, ItemStack template, int target) {}

    default void readFromNbt(HatchContext ctx, NBTTagCompound tag) {}

    default void writeToNbt(HatchContext ctx, NBTTagCompound tag) {}

    default boolean hasCapability(HatchContext ctx, Capability<?> cap, @Nullable EnumFacing facing) {
        return getCapability(ctx, cap, facing) != null;
    }

    @Nullable
    default <T> T getCapability(HatchContext ctx, Capability<T> cap, @Nullable EnumFacing facing) {
        return null;
    }

    default <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {}

    default void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {}

    default boolean handleGuiAction(HatchContext ctx, @Nullable EntityPlayerMP player, HatchGuiAction action) {
        return false;
    }

    default boolean hasDropNbtData(HatchContext ctx) {
        return false;
    }
}
