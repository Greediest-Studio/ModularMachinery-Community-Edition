package com.shiver.mmceu.compat.ae2;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.resource.BuiltinResources;

public final class AE2CompatPlugin implements ICompatPlugin {
    @Override public String modId() { return "appliedenergistics2"; }
    public static void registerTile() {
        net.minecraft.util.ResourceLocation id = new net.minecraft.util.ResourceLocation("mmceu", "me_pattern_provider");
        com.shiver.mmceu.hatch.BlockHatch.registerFactory(id, PatternProviderTile::new);
        net.minecraftforge.fml.common.registry.GameRegistry.registerTileEntity(PatternProviderTile.class, id);
    }

    @Override public void registerResources(ResourceTypeRegistry resources) {}

    @Override
    public void registerHatches(HatchRegistry hatches) {
        hatches.register(HatchSpec.builder("me_pattern_provider").role(HatchRole.INPUT)
                .resource(BuiltinResources.ITEM).resource(BuiltinResources.FLUID)
                .behavior(MEGridNodeBehavior::new).behavior(() -> new MEHatchTransferBehavior(true))
                .behavior(MEPatternProviderBehavior::new).guiSchema(HatchGuiSchema.itemGrid(9, 4)).build());
        for (HatchRole role : new HatchRole[]{HatchRole.INPUT, HatchRole.OUTPUT}) {
            String suffix = role == HatchRole.INPUT ? "_input" : "_output";
            hatches.register(HatchSpec.builder("me_item" + suffix).role(role).resource(BuiltinResources.ITEM)
                    .behavior(MEGridNodeBehavior::new).behavior(StorageBehaviors.items(9, Integer.MAX_VALUE))
                    .behavior(MEHatchTransferBehavior::new).guiSchema(HatchGuiSchema.itemGrid(3, 3)).build());
            hatches.register(HatchSpec.builder("me_fluid" + suffix).role(role).resource(BuiltinResources.FLUID)
                    .behavior(MEGridNodeBehavior::new).behavior(StorageBehaviors.fluids(9, Integer.MAX_VALUE, false))
                    .behavior(MEHatchTransferBehavior::new).guiSchema(HatchGuiSchema.multiFluidTanks(9)).build());
        }
    }
}
