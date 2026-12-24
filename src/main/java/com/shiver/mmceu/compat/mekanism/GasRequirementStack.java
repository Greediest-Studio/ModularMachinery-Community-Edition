package com.shiver.mmceu.compat.mekanism;

import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import mekanism.api.gas.Gas;

import java.util.Objects;

public final class GasRequirementStack {
    private final Gas gas;
    private final long amount;

    public GasRequirementStack(Gas gas, long amount) {
        this.gas = Objects.requireNonNull(gas);
        this.amount = ResourceAmounts.nonNegative(amount);
    }

    public Gas gas() { return gas; }
    public long amount() { return amount; }
}
