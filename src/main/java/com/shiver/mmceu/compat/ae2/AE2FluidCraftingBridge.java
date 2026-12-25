package com.shiver.mmceu.compat.ae2;

import com.glodblock.github.common.item.fake.FakeFluids;
import com.glodblock.github.common.item.fake.FakeItemRegister;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import javax.annotation.Nullable;

/**
 * Isolated AE2 Fluid Crafting (ae2fc) helper. Only referenced after checking mod/class availability
 * so missing AE2FC never causes {@link NoClassDefFoundError} during class loading.
 */
final class AE2FluidCraftingBridge {
    private AE2FluidCraftingBridge() {}

    @Nullable
    static FluidStack unpack(ItemStack stack) {
        if (stack.isEmpty()) return null;
        try {
            if (!FakeFluids.isFluidFakeItem(stack)) return null;
            FluidStack fluid = FakeItemRegister.getStack(stack);
            if (fluid == null || fluid.amount <= 0) return null;
            FluidStack copy = fluid.copy();
            long total = (long) copy.amount * stack.getCount();
            copy.amount = (int) Math.min(Integer.MAX_VALUE, total);
            return copy;
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
}
