package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.*;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public abstract class MagicPlugin implements ICompatPlugin {
    private final String id;
    private final String[] resources;
    private final MagicResourceType.Spec[] specs;
    private final Map<String, MagicResourceType> stagedTypes = new LinkedHashMap<>();

    protected MagicPlugin(String id) {
        this.id = id;
        this.resources = new String[0];
        this.specs = new MagicResourceType.Spec[0];
    }

    protected MagicPlugin(String id, String... resources) {
        this.id = id;
        this.resources = resources;
        this.specs = new MagicResourceType.Spec[0];
    }

    protected MagicPlugin(String id, MagicResourceType.Spec... specs) {
        this.id = id;
        this.resources = new String[0];
        this.specs = specs;
    }

    @Override
    public final String modId() {
        return id;
    }

    @Override
    public void registerResources(ResourceTypeRegistry registry) {
        stagedTypes.clear();
        for (String key : resources) {
            MagicResourceType type = MagicResourceType.of(key);
            stagedTypes.put(key, type);
            registry.register(type);
        }
        for (MagicResourceType.Spec spec : specs) {
            MagicResourceType type = MagicResourceType.create(spec);
            stagedTypes.put(spec.id, type);
            registry.register(type);
        }
    }

    protected final MagicResourceType magicType(String name) {
        MagicResourceType staged = stagedTypes.get(name);
        return staged != null ? staged : MagicResourceType.of(name);
    }

    protected final void pair(HatchRegistry registry, String name, long capacity, Supplier<HatchBehavior> behavior) {
        pair(registry, name, capacity, role -> behavior.get(), spec -> {});
    }

    protected final void pair(
            HatchRegistry registry,
            String name,
            long capacity,
            Function<HatchRole, HatchBehavior> behavior,
            Consumer<HatchSpec.Builder> configure) {
        MagicResourceType type = magicType(name);
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            if (role == HatchRole.OUTPUT && type.detector) {
                continue;
            }
            String suffix = role == HatchRole.INPUT ? "_input" : "_output";
            String modelName = "block" + name.replace("_", "") + "provider"
                    + (type.detector ? "" : (role == HatchRole.INPUT ? "input" : "output"));
            HatchSpec.Builder spec = HatchSpec.builder(name + suffix)
                    .role(role)
                    .resource(type)
                    .model(modelName)
                    .guiSchema(HatchGuiSchema.singleBarWithHeader());
            configure.accept(spec);
            spec.behavior(StorageBehaviors.custom(
                    type, () -> type.createBuffer(Math.multiplyExact(capacity, type.scale)), MagicBuffer.CODEC));
            spec.behavior(() -> behavior.apply(role));
            if (role == HatchRole.INPUT) {
                GroupInputBehavior.addTo(spec);
            }
            registry.register(spec.build());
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

        protected abstract void exchange(HatchContext ctx, boolean input);
    }
}
