package com.shiver.mmceu.assembly.source;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

/** Templates are borrowed. Simulation must be side-effect free. Higher priorities run first. */
public interface MaterialSource {
    int priority();
    default int recoveryPriority() { return priority(); }
    default int extractItem(ItemStack template, int count, boolean simulate) { return 0; }
    default int extractFluid(FluidStack template, int amount, boolean simulate) { return 0; }
    /** Returns the number of items left over. */
    default int insertItem(ItemStack stack, boolean simulate) { return stack.getCount(); }
    /** Returns the number of mB accepted. */
    default int insertFluid(FluidStack stack, boolean simulate) { return 0; }
}
