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
        pair(registry, "life_essence", 100000, Orb::new, BloodMagicPlugin::isBloodOrb);
        pair(registry, "will", 10000, Will::new);
    }

    private static final class Orb extends Exchange {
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
            int requested = (int)
                    Math.min(1000, input ? Math.min(buffer.space(), network.getCurrentEssence()) : buffer.stored(""));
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
