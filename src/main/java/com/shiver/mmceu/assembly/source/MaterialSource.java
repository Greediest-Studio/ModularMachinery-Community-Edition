package com.shiver.mmceu.assembly.source;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

public interface MaterialSource {
    int priority();

    default int recoveryPriority() {
        return priority();
    }

    default int extractItem(ItemStack template, int count, boolean simulate) {
        return 0;
    }

    default int extractFluid(FluidStack template, int amount, boolean simulate) {
        return 0;
    }

    default int insertItem(ItemStack stack, boolean simulate) {
        return stack.getCount();
    }

    default int insertFluid(FluidStack stack, boolean simulate) {
        return 0;
    }
}
