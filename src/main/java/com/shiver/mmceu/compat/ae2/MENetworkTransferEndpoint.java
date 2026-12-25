package com.shiver.mmceu.compat.ae2;

import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

public interface MENetworkTransferEndpoint {
    ItemStack pullItem(ItemStack request);

    int pushItem(ItemStack offer);

    @Nullable
    FluidStack pullFluid(FluidStack request);

    int pushFluid(FluidStack offer);

    @Nullable
    default Object pullGas(Object request) {
        return null;
    }

    default int pushGas(Object offer) {
        return 0;
    }

    default void setChangeListener(@Nullable Runnable listener) {}
}
