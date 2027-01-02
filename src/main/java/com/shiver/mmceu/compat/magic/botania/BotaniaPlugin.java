package com.shiver.mmceu.compat.magic.botania;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.GameRegistry;

public final class BotaniaPlugin extends MagicPlugin {
    public BotaniaPlugin() {
        super("botania", "mana");
    }

    @Override
    public void registerTiles(HatchRegistry hatches) {
        registerTiles();
    }

    public static void registerTiles() {
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "mana_input"), TileManaHatch::new);
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "mana_output"), TileManaHatch.Output::new);
        GameRegistry.registerTileEntity(TileManaHatch.Output.class, new ResourceLocation("mmceu", "mana_output"));
        GameRegistry.registerTileEntity(TileManaHatch.class, new ResourceLocation("mmceu", "mana_hatch"));
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        pair(
                registry,
                "mana",
                Math.max(1, MMCEUConfig.current.hatches.manaCapacity),
                role -> new Pool(),
                com.shiver.mmceu.api.hatch.HatchSpec.Builder::fixedRole);
    }

    private static final class Pool extends Exchange {
        @Override
        protected void exchange(HatchContext ctx, boolean input) {}
    }
}
