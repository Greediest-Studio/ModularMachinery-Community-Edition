package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.*;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import java.util.function.Supplier;

public abstract class MagicPlugin implements ICompatPlugin {
    private final String id;
    private final String[] resources;

    MagicPlugin(String id, String... resources) {
        this.id = id;
        this.resources = resources;
    }

    @Override
    public final String modId() {
        return id;
    }

    @Override
    public void registerResources(ResourceTypeRegistry registry) {
        for (String key : resources) {
            registry.register(MagicResourceType.of(key));
        }
    }

    protected final void pair(HatchRegistry registry, String name, long capacity, Supplier<HatchBehavior> behavior) {
        pair(registry, name, capacity, behavior, null);
    }

    protected final void pair(
            HatchRegistry registry,
            String name,
            long capacity,
            Supplier<HatchBehavior> behavior,
            java.util.function.Predicate<net.minecraft.item.ItemStack> itemFilter) {
        MagicResourceType type = MagicResourceType.of(name);
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            if (role == HatchRole.OUTPUT && type.detector) {
                continue;
            }
            String suffix = role == HatchRole.INPUT ? "_input" : "_output";
            HatchSpec.Builder spec = HatchSpec.builder(name + suffix).role(role).resource(type);
            if (name.equals("life_essence")) {
                spec.behavior(new com.shiver.mmceu.hatch.behavior.UpgradeBehavior(1, itemFilter));
            }
            spec.behavior(StorageBehaviors.custom(
                    type, () -> new MagicBuffer(type, Math.multiplyExact(capacity, type.scale)), MagicBuffer.CODEC));
            if (behavior != null) {
                spec.behavior(behavior);
            }
            if (role == HatchRole.INPUT) {
                GroupInputBehavior.addTo(spec);
            }
            registry.register(spec.guiSchema(
                            name.equals("life_essence")
                                    ? HatchGuiSchema.itemSlots(1)
                                    : HatchGuiSchema.singleBarWithHeader())
                    .build());
        }
    }

    public abstract static class Exchange implements HatchBehavior {
        public MagicBuffer buffer;

        @Override
        public final boolean requiresTick() {
            return true;
        }

        @Override
        public void onAttach(HatchContext ctx) {
            for (com.shiver.mmceu.api.resource.ResourceType<?, ?, ?> type :
                    ctx.spec().resources()) {
                if (type instanceof MagicResourceType magic) {
                    java.util.List<MagicBuffer> found = new java.util.ArrayList<>(1);
                    ctx.collectResourceHandlers(magic, found);
                    buffer = found.get(0);
                    break;
                }
            }
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (ctx.world() == null
                    || ctx.world().isRemote
                    || (ctx.currentTick() + ctx.pos().toLong()) % 10 != 0) {
                return;
            }
            ctx.batchChanges(() -> exchange(ctx, ctx.ioRole() == HatchRole.INPUT));
        }

        abstract void exchange(HatchContext ctx, boolean input);
    }
}
