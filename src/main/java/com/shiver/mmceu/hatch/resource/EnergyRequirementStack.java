package com.shiver.mmceu.hatch.resource;

public final class EnergyRequirementStack {
    private final long amount;
    private final boolean perTick;

    public EnergyRequirementStack(long amount, boolean perTick) {
        this.amount = ResourceAmounts.nonNegative(amount);
        this.perTick = perTick;
    }

    public long amount() { return amount; }
    public boolean perTick() { return perTick; }
}
