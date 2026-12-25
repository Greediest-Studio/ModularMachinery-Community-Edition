package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import net.minecraft.util.ResourceLocation;

public final class EnergyLedger extends BaseLedger<ResourceLocation, EnergyRequirementStack> {
    private final ResourceLocation resourceId;
    private long balance;

    public EnergyLedger() {
        this(BuiltinResources.ENERGY.id());
    }

    EnergyLedger(ResourceLocation resourceId) {
        this.resourceId = resourceId;
    }

    void requireKey(ResourceLocation key) {
        if (!resourceId.equals(key)) {
            throw new IllegalArgumentException("Ledger for " + resourceId + " cannot hold " + key);
        }
    }

    void add(long amount) {
        balance = ResourceAmounts.add(balance, amount);
    }

    @Override
    public void clear() {
        super.clear();
        balance = 0;
    }

    @Override
    public boolean isEmpty() {
        return balance == 0;
    }

    @Override
    public long available(ResourceLocation key) {
        return resourceId.equals(key) ? balance : 0;
    }

    @Override
    public void copyResidualsTo(ResourceLedgerView<ResourceLocation, EnergyRequirementStack> scratch) {
        if (scratch == this) {
            return;
        }
        EnergyLedger other = (EnergyLedger) scratch;
        other.requireKey(resourceId);
        copySourcesTo(other);
        other.balance = balance;
    }

    @Override
    public boolean tryDeduct(EnergyRequirementStack cost, int parallel) {
        long required = ResourceAmounts.required(cost.amount(), parallel);
        if (required < 0 || balance < required) {
            return false;
        }
        balance -= required;
        return true;
    }
}
