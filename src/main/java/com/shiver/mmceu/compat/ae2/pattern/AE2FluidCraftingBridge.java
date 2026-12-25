package com.shiver.mmceu.compat.ae2.pattern;

import com.glodblock.github.common.item.fake.FakeFluids;
import com.glodblock.github.common.item.fake.FakeItemRegister;
import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

final class AE2FluidCraftingBridge {
    private AE2FluidCraftingBridge() {}

    @Nullable
    static FluidStack unpack(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        try {
            if (!FakeFluids.isFluidFakeItem(stack)) {
                return null;
            }
            FluidStack fluid = FakeItemRegister.getStack(stack);
            if (fluid == null || fluid.amount <= 0) {
                return null;
            }
            return fluid.copy();
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
}
