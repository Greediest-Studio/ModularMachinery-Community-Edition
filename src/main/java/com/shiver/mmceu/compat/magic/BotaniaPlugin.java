package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.compat.magic.tile.TileManaHatch;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.GameRegistry;
import vazkii.botania.api.mana.IManaPool;

public final class BotaniaPlugin extends MagicPlugin {
    public BotaniaPlugin() {
        super("botania", "mana");
    }

    public static void registerTiles() {
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "mana_input"), TileManaHatch::new);
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "mana_output"), TileManaHatch::new);
        GameRegistry.registerTileEntity(TileManaHatch.class, new ResourceLocation("mmceu", "mana_hatch"));
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        pair(registry, "mana", Math.max(1, MMCEUConfig.current.hatches.manaCapacity), Pool::new);
    }

    private static final class Pool extends Exchange {
        @Override
        void exchange(HatchContext ctx, boolean input) {
            for (EnumFacing face : EnumFacing.values()) {
                if (!(ctx.neighbor(face) instanceof IManaPool pool)) {
                    continue;
                }
                int before = pool.getCurrentMana();
                int n = (int) Math.min(1000, input ? Math.min(before, buffer.space()) : buffer.stored(""));
                if (n <= 0 || (!input && pool.isFull())) {
                    continue;
                }
                pool.recieveMana(input ? -n : n);
                int delta = pool.getCurrentMana() - before;
                if (input) {
                    buffer.fill("", -delta, false);
                } else {
                    buffer.drain("", delta, false);
                }
            }
        }
    }
}
