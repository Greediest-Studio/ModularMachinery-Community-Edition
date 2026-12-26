package com.shiver.mmceu.compat.magic;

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
import com.shiver.mmceu.compat.magic.tile.TileLifeEssenceHatch;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.GameRegistry;

public final class BloodMagicPlugin extends MagicPlugin {
    public BloodMagicPlugin() {
        super("bloodmagic", "life_essence", "will");
    }

    public static boolean isBloodOrb(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof IBloodOrb;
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
                spec -> spec.behavior(new UpgradeBehavior(1, BloodMagicPlugin::isBloodOrb)));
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
        void exchange(HatchContext ctx, boolean input) {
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

    private static final class Will extends Exchange {
        @Override
        void exchange(HatchContext ctx, boolean input) {
            for (EnumDemonWillType type : EnumDemonWillType.values()) {
                String key = type.name();
                long target = Math.min(100, input ? buffer.space() : buffer.stored(key));
                if (target <= 0) {
                    continue;
                }
                if (input) {
                    double n = Math.floor(WorldDemonWillHandler.drainWill(ctx.world(), ctx.pos(), type, target, false));
                    if (n > 0) {
                        buffer.fill(
                                key,
                                (long) WorldDemonWillHandler.drainWill(ctx.world(), ctx.pos(), type, n, true),
                                false);
                    }
                } else {
                    double n = Math.floor(WorldDemonWillHandler.fillWill(ctx.world(), ctx.pos(), type, target, false));
                    if (n > 0) {
                        buffer.drain(
                                key,
                                (long) WorldDemonWillHandler.fillWill(ctx.world(), ctx.pos(), type, n, true),
                                false);
                    }
                }
            }
        }
    }
}
