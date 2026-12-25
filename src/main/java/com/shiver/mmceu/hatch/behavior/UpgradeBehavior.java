package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.Capability;

public final class UpgradeBehavior extends StorageBehavior<FlatItemStorage> {
    private static volatile Predicate<ItemStack> defaultValidator;
    private HatchContext host;
    private final int slots;
    private final Predicate<ItemStack> validator;

    public static void setDefaultUpgradeValidator(Predicate<ItemStack> validator) {
        defaultValidator = validator;
    }

    public static UpgradeBehavior upgradeBus(int slots) {
        return new UpgradeBehavior(slots, stack -> {
            Predicate<ItemStack> validator = defaultValidator;
            return validator == null || validator.test(stack);
        });
    }

    public UpgradeBehavior(int slots) {
        this(slots, null);
    }

    public UpgradeBehavior(int slots, Predicate<ItemStack> validator) {
        super(
                BuiltinResources.ITEM,
                () -> new FlatItemStorage(slots, 64, validator),
                StorageBehaviors.ITEMS,
                ResourceMask.UPGRADE);
        if (slots <= 0) {
            throw new IllegalArgumentException("Invalid upgrade slot count");
        }
        this.slots = slots;
        this.validator = validator;
    }

    @Override
    public void onAttach(HatchContext ctx) {
        super.onAttach(ctx);
        host = ctx;
    }

    public long busPosition() {
        return host.pos().toLong();
    }

    @Override
    public UpgradeBehavior newInstance() {
        return new UpgradeBehavior(slots, validator);
    }

    @Override
    public boolean hasCapability(HatchContext ctx, Capability<?> cap, EnumFacing side) {
        return false;
    }

    @Override
    public <T> T getCapability(HatchContext ctx, Capability<T> cap, EnumFacing side) {
        return null;
    }

    @Override
    public <T> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, T> resource, List<T> out) {}
}
