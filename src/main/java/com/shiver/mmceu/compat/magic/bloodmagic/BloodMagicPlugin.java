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
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.compat.magic.SharedWorldMagicBuffer;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.registry.GameRegistry;

public final class BloodMagicPlugin extends MagicPlugin {
    public BloodMagicPlugin() {
        super("bloodmagic", "life_essence", "will");
    }

    public static boolean isBloodOrb(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof IBloodOrb;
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
                spec -> spec.guiSchema(com.shiver.mmceu.api.hatch.HatchGuiSchema.itemSlots(1))
                        .guiFactoryKey("life_essence")
                        .behavior(new UpgradeBehavior(1, BloodMagicPlugin::isBloodOrb)));
        pair(registry, "will", Math.max(1, cfg.willCapacity), Will::new);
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

    private static final class Will extends Exchange implements SharedWorldMagicBuffer.SharedWorldBackend {
        private HatchContext context;
        private SharedWorldMagicBuffer sharedBuffer;
        private World cachedWorld;
        private int chunkX, chunkZ;
        private Object address;
        private final java.util.Map<String, EnumDemonWillType> types = new java.util.HashMap<>();

        @Override
        public void onAttach(HatchContext ctx) {
            super.onAttach(ctx);
            context = ctx;
            for (EnumDemonWillType t : EnumDemonWillType.values()) types.put(buffer.type.normalize(t.name()), t);
            sharedBuffer = (SharedWorldMagicBuffer) buffer;
            sharedBuffer.attach(this, types.keySet());
        }

        @Override
        protected void exchange(HatchContext ctx, boolean input) {
            sharedBuffer.sample();
        }

        @Override
        public Object location() {
            World world = context.world();
            int x = context.pos().getX() >> 4, z = context.pos().getZ() >> 4;
            if (address == null || world != cachedWorld || x != chunkX || z != chunkZ) {
                cachedWorld = world;
                chunkX = x;
                chunkZ = z;
                address = java.util.Arrays.asList(world, x, z);
            }
            return address;
        }

        @Override
        public Iterable<String> variants() {
            return types.keySet();
        }

        @Override
        public long balance(String key) {
            EnumDemonWillType type = types.get(key);
            return type == null || context.world() == null
                    ? 0
                    : Math.round(WorldDemonWillHandler.getCurrentWill(context.world(), context.pos(), type)
                            * buffer.type.scale);
        }

        @Override
        public long move(String key, long delta, boolean execute) {
            EnumDemonWillType type = types.get(key);
            if (type == null || context.world() == null || delta == 0) return 0;
            double amount = Math.abs((double) delta) / buffer.type.scale;
            double moved = delta > 0
                    ? WorldDemonWillHandler.fillWill(context.world(), context.pos(), type, amount, execute)
                    : -WorldDemonWillHandler.drainWill(context.world(), context.pos(), type, amount, execute);
            return Math.round(moved * buffer.type.scale);
        }
    }
}
