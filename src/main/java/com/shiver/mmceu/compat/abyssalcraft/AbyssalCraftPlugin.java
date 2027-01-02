package com.shiver.mmceu.compat.abyssalcraft;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.magic.MagicBuffer;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.GameRegistry;

public final class AbyssalCraftPlugin implements com.shiver.mmceu.compat.ICompatPlugin {
    @Override
    public String modId() {
        return "abyssalcraft";
    }

    @Override
    public void registerResources(com.shiver.mmceu.core.registry.ResourceTypeRegistry resources) {
        if (resources.ordinalOf(com.shiver.mmceu.compat.multichunk.CompatResourceTypes.POTENTIAL_ENERGY) < 0) {
            resources.register(com.shiver.mmceu.compat.multichunk.CompatResourceTypes.POTENTIAL_ENERGY);
        }
    }

    @Override
    public void registerTiles(HatchRegistry hatches) {
        registerTiles();
    }

    public static void registerTiles() {
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "potential_energy_input"), TilePotentialEnergyHatch::new);
        BlockHatch.registerFactory(
                new ResourceLocation("mmceu", "potential_energy_output"), TilePotentialEnergyHatch::new);
        GameRegistry.registerTileEntity(
                TilePotentialEnergyHatch.class, new ResourceLocation("mmceu", "potential_energy_hatch"));
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        MagicResourceType type = com.shiver.mmceu.compat.multichunk.CompatResourceTypes.POTENTIAL_ENERGY;
        long capacity = Math.max(1L, MMCEUConfig.current.hatches.potentialEnergyCapacity);
        long scaledCapacity = Math.multiplyExact(capacity, (long) type.scale);
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            boolean input = role == HatchRole.INPUT;
            HatchSpec.Builder builder = HatchSpec.builder(input ? "potential_energy_input" : "potential_energy_output")
                    .role(role)
                    .fixedRole()
                    .cutoutHollow()
                    .strength(2.0F, 10.0F)
                    .model(input ? "blockpotentialenergyproviderinput" : "blockpotentialenergyprovideroutput")
                    .resource(type)
                    .guiSchema(HatchGuiSchema.none())
                    .behavior(StorageBehaviors.custom(type, () -> type.createBuffer(scaledCapacity), MagicBuffer.CODEC));
            if (input) {
                GroupInputBehavior.addTo(builder);
            }
            registry.register(builder.build());
        }
    }
}
