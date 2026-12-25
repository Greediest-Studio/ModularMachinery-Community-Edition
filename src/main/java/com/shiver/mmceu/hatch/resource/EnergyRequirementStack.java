package com.shiver.mmceu.hatch.resource;

public final class EnergyRequirementStack implements com.shiver.mmceu.api.recipe.RecipeStack<EnergyRequirementStack> {
    private final long amount;
    private final boolean perTick;

    public EnergyRequirementStack(long amount, boolean perTick) {
        this.amount = ResourceAmounts.nonNegative(amount);
        this.perTick = perTick;
    }

    public long amount() {
        return amount;
    }

    public boolean perTick() {
        return perTick;
    }

    @Override
    public boolean sameKey(EnergyRequirementStack other) {
        return perTick == other.perTick;
    }

    @Override
    public EnergyRequirementStack withAmount(long count) {
        return new EnergyRequirementStack(count, perTick);
    }
}
