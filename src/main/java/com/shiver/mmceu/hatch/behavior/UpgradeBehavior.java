package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import net.minecraft.item.ItemStack;

import java.util.List;
import java.util.function.Predicate;

/** Upgrades (and special item slots such as Blood Orbs) never count as crafting ingredients. */
public final class UpgradeBehavior extends StorageBehavior<FlatItemStorage> {
    private final int slots;
    private final Predicate<ItemStack> validator;

    public UpgradeBehavior(int slots) {
        this(slots, null);
    }

    public UpgradeBehavior(int slots, Predicate<ItemStack> validator) {
        super(BuiltinResources.ITEM, () -> new FlatItemStorage(slots, 64, validator), StorageBehaviors.ITEMS, ResourceMask.UPGRADE);
        if (slots <= 0) throw new IllegalArgumentException("Invalid upgrade slot count");
        this.slots = slots;
        this.validator = validator;
    }

    @Override public UpgradeBehavior newInstance() { return new UpgradeBehavior(slots, validator); }
    @Override public <T> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, T> resource, List<T> out) {}
}
