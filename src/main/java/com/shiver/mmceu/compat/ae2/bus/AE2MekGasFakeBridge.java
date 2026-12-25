package com.shiver.mmceu.compat.ae2.bus;

import com.glodblock.github.common.item.fake.FakeItemRegister;
import com.glodblock.github.integration.mek.FakeGases;
import javax.annotation.Nullable;
import mekanism.api.gas.GasStack;
import net.minecraft.item.ItemStack;

public final class AE2MekGasFakeBridge {
    private AE2MekGasFakeBridge() {}

    @Nullable
    public static Object unpackGas(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        try {
            if (!FakeGases.isGasFakeItem(stack)) {
                return null;
            }
            GasStack gas = FakeItemRegister.getStack(stack);
            if (gas == null || gas.getGas() == null || gas.amount <= 0) {
                return null;
            }
            return gas.copy();
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
}
