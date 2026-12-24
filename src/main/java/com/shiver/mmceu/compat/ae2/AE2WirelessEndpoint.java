package com.shiver.mmceu.compat.ae2;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import javax.annotation.Nullable;

/** Resolve a fresh, permission-checked link for each operation, including simulation. */
public interface AE2WirelessEndpoint {
    @Nullable Link connect(boolean insert);

    interface Link {
        boolean bound();
        boolean powered();
        boolean inRange();
        boolean crossDimensional();
        /** Both operations return the amount transferred. */
        int item(ItemStack template, int count, boolean simulate);
        int fluid(FluidStack template, int amount, boolean simulate);
    }
}
