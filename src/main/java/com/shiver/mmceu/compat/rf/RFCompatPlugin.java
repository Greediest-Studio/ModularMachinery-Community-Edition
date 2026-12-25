package com.shiver.mmceu.compat.rf;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.GameRegistry;

/** Lazy-loaded RedstoneFlux API compatibility plugin bridging RF cables to {@code LongEnergyStorage}. */
public final class RFCompatPlugin implements ICompatPlugin {
    @Override public String modId() { return "redstoneflux"; }
    @Override public void registerResources(ResourceTypeRegistry types) {}
    @Override public void registerHatches(HatchRegistry hatches) {}

    public static void registerTiles(HatchRegistry hatches) {
        for (HatchSpec spec : hatches.all()) {
            if (!spec.requiresTick() && spec.resources().contains(BuiltinResources.ENERGY)) {
                BlockHatch.registerFactory(spec.id(), TileRFEnergyHatch::new);
            }
        }
        GameRegistry.registerTileEntity(TileRFEnergyHatch.class, new ResourceLocation("mmceu", "rf_energy_hatch"));
    }
}
