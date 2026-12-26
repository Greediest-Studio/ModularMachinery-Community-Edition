package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.*;
import com.shiver.mmceu.compat.adapter.AspectResourceType;
import com.shiver.mmceu.compat.magic.tile.TileAspectHatch;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.GameRegistry;
import thaumcraft.api.aspects.*;

public final class ThaumcraftPlugin extends MagicPlugin {
    public ThaumcraftPlugin() {
        super("thaumcraft");
    }

    public static int defaultCapacity() {
        return Math.max(1, MMCEUConfig.current.hatches.aspectCapacity);
    }

    public static void registerTiles() {
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "aspect_input"), TileAspectHatch::new);
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "aspect_output"), TileAspectHatch::new);
        GameRegistry.registerTileEntity(TileAspectHatch.class, new ResourceLocation("mmceu", "aspect_hatch"));
    }

    @Override
    public void registerResources(ResourceTypeRegistry types) {
        AspectResourceType type = AspectResourceType.INSTANCE;
        if (types.ordinalOf(type) < 0) {
            types.register(type);
        } else if (types.getById(type.id()) != type) {
            throw new IllegalStateException("Conflicting aspect resource");
        }
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        AspectResourceType type = AspectResourceType.INSTANCE;
        StorageBehavior.NbtCodec<AspectList> codec = new StorageBehavior.NbtCodec<AspectList>() {
            public void write(AspectList list, NBTTagCompound tag) {
                list.writeToNBT(tag);
            }

            public void read(AspectList list, NBTTagCompound tag) {
                list.readFromNBT(tag);
            }
        };
        int capacity = defaultCapacity();
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            HatchSpec.Builder builder = HatchSpec.builder(role == HatchRole.INPUT ? "aspect_input" : "aspect_output")
                    .role(role)
                    .resource(type)
                    .behavior(StorageBehaviors.custom(type, () -> new Tank(capacity), codec))
                    .behavior(Transport::new)
                    .guiSchema(HatchGuiSchema.singleBarWithHeader());
            if (role == HatchRole.INPUT) {
                com.shiver.mmceu.hatch.behavior.GroupInputBehavior.addTo(builder);
            }
            registry.register(builder.build());
        }
    }

    private static final class Tank extends AspectList
            implements ChangeSource, com.shiver.mmceu.api.resource.ResourceHandler.Gauge {
        private final int capacity;
        private transient Runnable listener;

        Tank(int capacity) {
            this.capacity = Math.max(1, capacity);
        }

        public void setChangeListener(Runnable sink) {
            listener = sink;
        }

        public long amount() {
            return visSize();
        }

        public long capacity() {
            return capacity;
        }

        public String unit() {
            return "aspect";
        }

        @Override
        public AspectList add(Aspect a, int n) {
            super.add(a, n);
            if (listener != null && n != 0) {
                listener.run();
            }
            return this;
        }

        @Override
        public boolean reduce(Aspect a, int n) {
            boolean ok = super.reduce(a, n);
            if (ok && getAmount(a) == 0) {
                aspects.remove(a);
            }
            if (ok && n != 0 && listener != null) {
                listener.run();
            }
            return ok;
        }
    }

    private static final class Transport implements HatchBehavior {
        @Override
        public boolean requiresTick() {
            return true;
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (ctx.world() == null || ctx.world().isRemote || ctx.currentTick() % 10 != 0) {
                return;
            }
            Tank tank = (Tank) ctx.behavior(StorageBehavior.class).handler();
            for (EnumFacing side : EnumFacing.values()) {
                if (!(ctx.neighbor(side) instanceof IEssentiaTransport pipe)) {
                    continue;
                }
                EnumFacing face = side.getOpposite();
                if (ctx.ioRole() == HatchRole.INPUT && tank.amount() < tank.capacity() && pipe.canOutputTo(face)) {
                    Aspect aspect = pipe.getEssentiaType(face);
                    if (aspect != null && pipe.takeEssentia(aspect, 1, face) == 1) {
                        tank.add(aspect, 1);
                    }
                } else if (ctx.ioRole() == HatchRole.OUTPUT && pipe.canInputFrom(face)) {
                    for (Aspect aspect : tank.getAspects()) {
                        if (aspect != null && tank.getAmount(aspect) > 0 && pipe.addEssentia(aspect, 1, face) == 1) {
                            tank.reduce(aspect, 1);
                            break;
                        }
                    }
                }
            }
        }
    }
}
