package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;

import java.util.List;

/** Upgrades are accessible to automation but never count as crafting ingredients. */
public final class UpgradeBehavior extends StorageBehavior<FlatItemStorage> {
    private final int slots;

    public UpgradeBehavior(int slots) {
        super(BuiltinResources.ITEM, () -> new FlatItemStorage(slots), StorageBehaviors.ITEMS, ResourceMask.UPGRADE);
        if (slots <= 0) throw new IllegalArgumentException("Invalid upgrade slot count");
        this.slots = slots;
    }

    @Override public UpgradeBehavior newInstance() { return new UpgradeBehavior(slots); }
    @Override public <T> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, T> resource, List<T> out) {}
}
