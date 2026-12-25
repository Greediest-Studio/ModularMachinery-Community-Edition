package com.shiver.mmceu.compat.mekanism;

import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import java.util.Objects;
import mekanism.api.gas.Gas;

public final class GasRequirementStack implements com.shiver.mmceu.api.recipe.RecipeStack<GasRequirementStack> {
    private final Gas gas;
    private final long amount;

    public GasRequirementStack(Gas gas, long amount) {
        this.gas = Objects.requireNonNull(gas);
        this.amount = ResourceAmounts.nonNegative(amount);
    }

    public Gas gas() {
        return gas;
    }

    @Override
    public String diagnosticName() {
        return gas.getTranslationKey();
    }

    @Override
    public String displayKey() {
        return gas.getName();
    }

    public long amount() {
        return amount;
    }

    @Override
    public boolean sameKey(GasRequirementStack other) {
        return gas == other.gas;
    }

    @Override
    public GasRequirementStack withAmount(long count) {
        return new GasRequirementStack(gas, count);
    }
}
