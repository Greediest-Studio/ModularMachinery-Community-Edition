package com.shiver.mmceu.compat.ae2;

import com.glodblock.github.common.item.fake.FakeItemRegister;
import com.glodblock.github.integration.mek.FakeGases;
import mekanism.api.gas.GasStack;
import net.minecraft.item.ItemStack;

import javax.annotation.Nullable;

/**
 * Isolated AE2FC + Mekanism Energistics helper for unpacking fake gas pattern items into {@link GasStack}.
 * Only loaded when both AE2FC and MekEng/Mekanism are available.
 */
final class AE2MekGasFakeBridge {
    private AE2MekGasFakeBridge() {}

    @Nullable
    static Object unpackGas(ItemStack stack) {
        if (stack.isEmpty()) return null;
        try {
            if (!FakeGases.isGasFakeItem(stack)) return null;
            GasStack gas = FakeItemRegister.getStack(stack);
            if (gas == null || gas.getGas() == null || gas.amount <= 0) return null;
            GasStack copy = gas.copy();
            long total = (long) copy.amount * stack.getCount();
            copy.amount = (int) Math.min(Integer.MAX_VALUE, total);
            return copy;
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
}
