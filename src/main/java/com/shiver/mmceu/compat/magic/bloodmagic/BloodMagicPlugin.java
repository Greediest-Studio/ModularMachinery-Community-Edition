package com.shiver.mmceu.compat.magic.bloodmagic;

import WayofTime.bloodmagic.core.data.Binding;
import WayofTime.bloodmagic.core.data.SoulNetwork;
import WayofTime.bloodmagic.core.data.SoulTicket;
import WayofTime.bloodmagic.demonAura.WorldDemonWillHandler;
import WayofTime.bloodmagic.item.ItemBindableBase;
import WayofTime.bloodmagic.orb.BloodOrb;
import WayofTime.bloodmagic.orb.IBloodOrb;
import WayofTime.bloodmagic.soul.EnumDemonWillType;
import WayofTime.bloodmagic.util.helper.NetworkHelper;
import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.compat.multichunk.CompatResourceTypes;
import com.shiver.mmceu.compat.multichunk.MultiChunkHatchBehavior;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.registry.EntityRegistry;
import net.minecraftforge.fml.common.registry.GameRegistry;

public final class BloodMagicPlugin extends MagicPlugin {
    public BloodMagicPlugin() {
        super("bloodmagic", "life_essence");
    }

    public static boolean isBloodOrb(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof IBloodOrb;
    }

    @Override
    public void registerResources(ResourceTypeRegistry registry) {
        super.registerResources(registry);
        if (registry.ordinalOf(CompatResourceTypes.WILL) < 0) {
            registry.register(CompatResourceTypes.WILL);
        }
        if (registry.ordinalOf(MeteorResourceType.INSTANCE) < 0) {
            registry.register(MeteorResourceType.INSTANCE);
        }
    }

    @Override
    public void init() {
        if (net.minecraft.launchwrapper.Launch.classLoader != null && MMCEUMod.instance != null) {
            EntityRegistry.registerModEntity(
                    new ResourceLocation(MMCEUConstants.MODID, "improved_meteor"),
                    EntityImprovedMeteor.class,
                    "improved_meteor",
                    1,
                    MMCEUMod.instance,
                    64,
                    3,
                    true);
        }
    }

    @Override
    public void registerTiles(HatchRegistry hatches) {
        registerTiles();
    }

    @Override
    public void registerClient() {
        ClientHooks.register();
    }

    private static final class ClientHooks {
        static void register() {
            net.minecraftforge.fml.client.registry.ClientRegistry.bindTileEntitySpecialRenderer(
                    TileLifeEssenceHatch.class,
                    new com.shiver.mmceu.client.renderer.magic.TileLifeEssentiaHatchRenderer());
            com.shiver.mmceu.client.gui.HatchGuiRegistry.register(
                    "life_essence", com.shiver.mmceu.client.gui.hatch.GuiContainerLifeEssence::new);
            net.minecraftforge.fml.client.registry.RenderingRegistry.registerEntityRenderingHandler(
                    EntityImprovedMeteor.class, com.shiver.mmceu.client.renderer.magic.RenderImprovedMeteor::new);
        }
    }

    public static void registerTiles() {
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "life_essence_input"), TileLifeEssenceHatch::new);
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "life_essence_output"), TileLifeEssenceHatch::new);
        GameRegistry.registerTileEntity(
                TileLifeEssenceHatch.class, new ResourceLocation("mmceu", "life_essence_hatch"));
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        MMCEUConfig.HatchConfig cfg = MMCEUConfig.current.hatches;
        int override = Math.max(0, cfg.lifeEssenceCapacityOverride);
        int divisor = Math.max(1, cfg.lifeEssenceOrbCacheDivisor);
        pair(
                registry,
                "life_essence",
                override > 0 ? override : 1,
                role -> new Orb(override, divisor),
                spec -> spec.guiSchema(HatchGuiSchema.itemSlots(1))
                        .guiFactoryKey("life_essence")
                        .behavior(new UpgradeBehavior(1, BloodMagicPlugin::isBloodOrb)));

        // Multi-chunk Demon Will merged directly into will_input / will_output
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            boolean input = role == HatchRole.INPUT;
            HatchSpec.Builder will = HatchSpec.builder(input ? "will_input" : "will_output")
                    .role(role)
                    .fixedRole()
                    .strength(2.0F, 10.0F)
                    .model(input ? "blockwillproviderinput" : "blockwillprovideroutput")
                    .resource(CompatResourceTypes.WILL)
                    .guiSchema(HatchGuiSchema.none())
                    .behavior(() -> new MultiChunkHatchBehavior(CompatResourceTypes.WILL, WillBackend::new));
            if (input) {
                GroupInputBehavior.addTo(will);
            }
            registry.register(will.build());
        }

        // Blood Magic Meteor Output Hatch
        registry.register(HatchSpec.builder("meteor_output")
                .role(HatchRole.OUTPUT)
                .fixedRole()
                .strength(2.0F, 10.0F)
                .model("blockmeteorprovideroutput")
                .resource(MeteorResourceType.INSTANCE)
                .guiSchema(HatchGuiSchema.none())
                .behavior(MeteorBehavior::new)
                .build());
    }

    private static final class Orb extends Exchange {
        private final int capacityOverride;
        private final int orbCacheDivisor;

        Orb(int capacityOverride, int orbCacheDivisor) {
            this.capacityOverride = capacityOverride;
            this.orbCacheDivisor = Math.max(1, orbCacheDivisor);
        }

        @Override
        public void onAttach(HatchContext ctx) {
            super.onAttach(ctx);
            if (capacityOverride <= 0) {
                UpgradeBehavior orbSlot = ctx.behavior(UpgradeBehavior.class);
                buffer.setCapacityProvider(() -> orbCapacity(orbSlot, orbCacheDivisor));
            }
        }

        private static long orbCapacity(UpgradeBehavior orbSlot, int divisor) {
            if (orbSlot == null) {
                return 0L;
            }
            ItemStack stack = orbSlot.handler().getStackInSlot(0);
            if (stack.isEmpty() || !(stack.getItem() instanceof IBloodOrb item)) {
                return 0L;
            }
            BloodOrb orb = item.getOrb(stack);
            if (orb == null || orb.getCapacity() <= 0) {
                return 0L;
            }
            return Math.max(1L, orb.getCapacity() / Math.max(1, divisor));
        }

        @Override
        protected void exchange(HatchContext ctx, boolean input) {
            ItemStack stack = ctx.behavior(UpgradeBehavior.class).handler().getStackInSlot(0);
            if (!(stack.getItem() instanceof IBloodOrb item) || !(stack.getItem() instanceof ItemBindableBase bound)) {
                return;
            }
            Binding owner = bound.getBinding(stack);
            BloodOrb orb = item.getOrb(stack);
            if (owner == null || orb == null) {
                return;
            }
            SoulNetwork network = NetworkHelper.getSoulNetwork(owner);
            if (network == null) {
                return;
            }
            long want = input ? Math.min(buffer.space(), Math.max(0, network.getCurrentEssence())) : buffer.stored("");
            int requested = (int) Math.min(Integer.MAX_VALUE, want);
            if (requested <= 0) {
                return;
            }
            SoulTicket ticket = new SoulTicket(requested);
            if (input) {
                buffer.fill("", network.syphon(ticket), false);
            } else {
                buffer.drain("", network.add(ticket, orb.getCapacity()), false);
            }
        }
    }

    private static final class WillBackend implements MultiChunkResourceType.Backend {
        private final HatchContext ctx;
        private final Map<String, EnumDemonWillType> types = new LinkedHashMap<>();
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        WillBackend(HatchContext ctx) {
            this.ctx = ctx;
            for (EnumDemonWillType t : EnumDemonWillType.values()) {
                types.put(CompatResourceTypes.WILL.normalize(t.name()), t);
            }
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
            return types.keySet();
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
            EnumDemonWillType type = types.get(variant);
            if (!isChunkLoaded(cx, cz) || type == null) {
                return 0.0D;
            }
            return Math.max(0.0D, WorldDemonWillHandler.getCurrentWill(ctx.world(), chunkPos(cx, cz), type));
        }

        @Override
        public double drainChunk(int cx, int cz, String variant, double amount) {
            EnumDemonWillType type = types.get(variant);
            if (!isChunkLoaded(cx, cz) || type == null || amount <= 0.0D) {
                return 0.0D;
            }
            return WorldDemonWillHandler.drainWill(ctx.world(), chunkPos(cx, cz), type, amount, true);
        }

        @Override
        public double addChunk(int cx, int cz, String variant, double amount, double maxPerChunk) {
            EnumDemonWillType type = types.get(variant);
            if (!isChunkLoaded(cx, cz) || type == null || amount <= 0.0D) {
                return 0.0D;
            }
            return WorldDemonWillHandler.fillWillToMaximum(
                    ctx.world(), chunkPos(cx, cz), type, amount, maxPerChunk, true);
        }
    }
}
