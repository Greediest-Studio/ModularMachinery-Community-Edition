package com.shiver.mmceu.compat.ae2.wireless;

import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

public interface AE2WirelessEndpoint {
    @Nullable
    Link connect(boolean insert);

    interface Link {
        boolean bound();

        boolean powered();

        boolean inRange();

        boolean crossDimensional();

        int item(ItemStack template, int count, boolean simulate);

        int fluid(FluidStack template, int amount, boolean simulate);
    }
}
