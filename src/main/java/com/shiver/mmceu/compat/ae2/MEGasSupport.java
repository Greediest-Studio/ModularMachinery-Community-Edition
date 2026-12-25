package com.shiver.mmceu.compat.ae2;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import net.minecraft.util.ResourceLocation;

/**
 * Isolated helper loaded only when both AE2 and Mekanism are present, so {@link AE2CompatPlugin}
 * never carries bytecode references to Mekanism classes when Mekanism is absent.
 */
final class MEGasSupport {
    private MEGasSupport() {}

    static void registerHatches(HatchRegistry hatches) {
        for (HatchRole role : new HatchRole[]{HatchRole.INPUT, HatchRole.OUTPUT}) {
            String suffix = role == HatchRole.INPUT ? "_input" : "_output";
            hatches.register(HatchSpec.builder("me_gas" + suffix).role(role).resource(MekanismCompatPlugin.GAS)
                    .behavior(MEGridNodeBehavior::new)
                    .behavior(MekanismCompatPlugin.gasStorage(9, Integer.MAX_VALUE, false))
                    .behavior(MekanismCompatPlugin.gasCapability())
                    .behavior(MEGasTransferBehavior::new)
                    .guiSchema(HatchGuiSchema.multiFluidTanks(9)).build());
        }
    }

    static void registerTiles() {
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "me_gas_input"), MEHatchTile::new);
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "me_gas_output"), MEHatchTile::new);
    }
}
