package com.shiver.mmceu.compat.ae2;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import javax.annotation.Nullable;

/** Main-thread transfers. Push returns accepted units. A pull may return less than requested. */
public interface MENetworkTransferEndpoint {
    ItemStack pullItem(ItemStack request);
    int pushItem(ItemStack offer);
    @Nullable FluidStack pullFluid(FluidStack request);
    int pushFluid(FluidStack offer);
    @Nullable default Object pullGas(Object request) { return null; }
    default int pushGas(Object offer) { return 0; }

    default void setChangeListener(@Nullable Runnable listener) {}
}
