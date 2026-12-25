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
            // AE2FC already decodes the full drop count or the packet's stored amount.
            return fluid.copy();
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
}
