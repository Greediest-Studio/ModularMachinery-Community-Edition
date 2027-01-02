package com.shiver.mmceu.compat.magic.thaumcraft;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import com.shiver.mmceu.compat.multichunk.MultiChunkHatchBehavior;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.SoundEvents;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.registry.GameRegistry;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.aura.AuraHelper;
import thaumcraft.common.lib.SoundsTC;

public final class ThaumcraftPlugin extends MagicPlugin {
    public ThaumcraftPlugin() {
        super("thaumcraft");
    }

    public static int defaultOutputCapacity() {
        return Math.max(1, MMCEUConfig.current.hatches.aspectOutputMaxStorage);
    }

    @Override
    public void registerTiles(HatchRegistry hatches) {
        registerTiles();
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
        if (types.ordinalOf(CompatResourceTypes.VIS) < 0) {
            types.register(CompatResourceTypes.VIS);
        }
        if (types.ordinalOf(CompatResourceTypes.FLUX) < 0) {
            types.register(CompatResourceTypes.FLUX);
        }
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        AspectResourceType type = AspectResourceType.INSTANCE;
        StorageBehavior.NbtCodec<AspectList> codec = new StorageBehavior.NbtCodec<AspectList>() {
            @Override
            public void write(AspectList list, NBTTagCompound tag) {
                list.writeToNBT(tag);
            }

            @Override
            public void read(AspectList list, NBTTagCompound tag) {
                list.readFromNBT(tag);
            }
        };
        int capacity = defaultOutputCapacity();
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            boolean output = role == HatchRole.OUTPUT;
            HatchSpec.Builder builder = HatchSpec.builder(output ? "aspect_output" : "aspect_input")
                    .role(role)
                    .fixedRole()
                    .strength(2.0F, 10.0F)
                    .model(output ? "aspectoutputhatch" : "aspectinputhatch")
                    .resource(type)
                    .behavior(StorageBehaviors.custom(type, () -> new Tank(capacity, output), codec))
                    .behavior(GuguAspectBehavior::new)
                    .guiSchema(HatchGuiSchema.none());
            if (!output) {
                GroupInputBehavior.addTo(builder);
            }
            registry.register(builder.build());
        }

        registerAuraMultiChunkPair(registry, "vis", CompatResourceTypes.VIS, true);
        registerAuraMultiChunkPair(registry, "flux", CompatResourceTypes.FLUX, false);
    }

    private static void registerAuraMultiChunkPair(
            HatchRegistry registry, String id, MultiChunkResourceType type, boolean vis) {
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            boolean input = role == HatchRole.INPUT;
            HatchSpec.Builder builder = HatchSpec.builder(id + (input ? "_input" : "_output"))
                    .role(role)
                    .fixedRole()
                    .strength(2.0F, 10.0F)
                    .model("block" + id + "provider" + (input ? "input" : "output"))
                    .resource(type)
                    .guiSchema(HatchGuiSchema.none())
                    .behavior(() -> new MultiChunkHatchBehavior(type, ctx -> new ThaumcraftAuraBackend(ctx, vis)));
            if (input) {
                GroupInputBehavior.addTo(builder);
            }
            registry.register(builder.build());
        }
    }

    private static final class ThaumcraftAuraBackend implements MultiChunkResourceType.Backend {
        private final HatchContext ctx;
        private final boolean vis;
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        ThaumcraftAuraBackend(HatchContext ctx, boolean vis) {
            this.ctx = ctx;
            this.vis = vis;
        }

        @Override
        public Object worldKey() {
            return ctx.world();
        }

        @Override
        public int centerChunkX() {
            return ctx.pos() == null ? 0 : ctx.pos().getX() >> 4;
        }

        @Override
        public int centerChunkZ() {
            return ctx.pos() == null ? 0 : ctx.pos().getZ() >> 4;
        }

        @Override
        public Iterable<String> variants() {
            return Collections.singletonList("");
        }

        @Override
        public boolean isChunkLoaded(int cx, int cz) {
            World world = ctx.world();
            if (world == null) {
                return false;
            }
            net.minecraft.world.chunk.IChunkProvider provider = world.getChunkProvider();
            return provider != null && provider.getLoadedChunk(cx, cz) != null;
        }

        private BlockPos chunkPos(int cx, int cz) {
            return cursor.setPos(cx << 4, 0, cz << 4);
        }

        @Override
        public double readChunk(int cx, int cz, String variant) {
            if (!isChunkLoaded(cx, cz)) {
                return 0.0D;
            }
            World world = ctx.world();
            BlockPos pos = chunkPos(cx, cz);
            return vis ? Math.max(0.0F, AuraHelper.getVis(world, pos)) : Math.max(0.0F, AuraHelper.getFlux(world, pos));
        }

        @Override
        public double drainChunk(int cx, int cz, String variant, double amount) {
            if (!isChunkLoaded(cx, cz) || amount <= 0.0D) {
                return 0.0D;
            }
            World world = ctx.world();
            BlockPos pos = chunkPos(cx, cz);
            return vis
                    ? AuraHelper.drainVis(world, pos, (float) amount, false)
                    : AuraHelper.drainFlux(world, pos, (float) amount, false);
        }

        @Override
        public double addChunk(int cx, int cz, String variant, double amount, double maxPerChunk) {
            return addChunkInternal(cx, cz, variant, amount, maxPerChunk, true);
        }

        @Override
        public double restoreChunk(int cx, int cz, String variant, double amount, double maxPerChunk) {
            return addChunkInternal(cx, cz, variant, amount, maxPerChunk, false);
        }

        private double addChunkInternal(
                int cx, int cz, String variant, double amount, double maxPerChunk, boolean showEffect) {
            if (!isChunkLoaded(cx, cz) || amount <= 0.0D) {
                return 0.0D;
            }
            World world = ctx.world();
            BlockPos pos = chunkPos(cx, cz);
            double curr = readChunk(cx, cz, variant);
            double cap = Math.min(CompatResourceTypes.THAUMCRAFT_CHUNK_CAP, maxPerChunk);
            double add = Math.min(amount, Math.max(0.0D, cap - curr));
            if (add <= 0.0D) {
                return 0.0D;
            }
            if (vis) {
                AuraHelper.addVis(world, pos, (float) add);
            } else {
                AuraHelper.polluteAura(world, pos, (float) add, showEffect);
            }
            return add;
        }
    }

    static final class Tank extends AspectList implements ChangeSource, ResourceHandler, ResourceHandler.Gauge {
        private final Map<Aspect, Integer> observed = new HashMap<>();
        private long revision;
        private final int capacity;
        private final boolean output;
        private transient Runnable listener;
        private transient TileAspectHatch ownerTile;

        Tank(int capacity, boolean output) {
            this.capacity = Math.max(1, capacity);
            this.output = output;
        }

        void bindTile(TileAspectHatch tile) {
            this.ownerTile = tile;
        }

        boolean blocksOnFull() {
            return !output || "halt".equals(MMCEUConfig.current.hatches.aspectOutputFullAction);
        }

        float addOutput(Aspect aspect, int amount) {
            if (amount <= 0) {
                return 0.0F;
            }
            if (output && "spill_all".equals(MMCEUConfig.current.hatches.aspectOutputFullAction)) {
                int space = Math.max(0, capacity - visSize());
                int keep = Math.min(amount, space);
                int overflow = amount - keep;
                if (keep > 0) {
                    add(aspect, keep);
                }
                if (overflow > 0 && ownerTile != null) {
                    return ownerTile.polluteOverflow(aspect, overflow);
                }
                return 0.0F;
            }
            add(aspect, amount);
            return 0.0F;
        }

        void drainPollutedOverflow(float flux) {
            if (flux > 0.0F && ownerTile != null) {
                ownerTile.drainPollutedOverflow(flux);
            }
        }

        void notifyRestored() {
            if (listener != null) {
                listener.run();
            }
        }

        @Override
        public long getRevision() {
            if (!observed.equals(aspects)) {
                observed.clear();
                observed.putAll(aspects);
                revision++;
            }
            return revision;
        }

        @Override
        public void setChangeListener(Runnable sink) {
            listener = sink;
        }

        @Override
        public long amount() {
            return visSize();
        }

        @Override
        public long capacity() {
            return capacity;
        }

        @Override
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

    private static final class GuguAspectBehavior implements HatchBehavior {
        @Override
        public boolean requiresTick() {
            return true;
        }

        @Override
        public void onAttach(HatchContext ctx) {
            if (ctx instanceof TileAspectHatch tile) {
                Tank tank = tile.tank();
                if (tank != null) {
                    tank.bindTile(tile);
                }
            }
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (ctx instanceof TileAspectHatch tile) {
                tile.tickEssentia();
            }
        }

        @Override
        public EnumActionResult onActivated(HatchContext ctx, EntityPlayer player, EnumHand hand) {
            if (!(ctx instanceof TileAspectHatch tile)
                    || !player.isSneaking()
                    || !player.getHeldItem(hand).isEmpty()) {
                return EnumActionResult.PASS;
            }
            if (ctx.world() != null) {
                if (ctx.world().isRemote) {
                    ctx.world().playSound(player, ctx.pos(), SoundsTC.jar, SoundCategory.BLOCKS, 0.4F, 1.0F);
                    ctx.world()
                            .playSound(
                                    player, ctx.pos(), SoundEvents.ITEM_BOTTLE_EMPTY, SoundCategory.BLOCKS, 0.5F, 1.0F);
                } else {
                    tile.spillAll();
                }
            }
            return EnumActionResult.SUCCESS;
        }

        @Override
        public void onBroken(HatchContext ctx) {
            if (ctx instanceof TileAspectHatch tile && ctx.world() != null && !ctx.world().isRemote) {
                tile.spillAll();
            }
        }
    }
}
