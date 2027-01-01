package com.shiver.mmceu.compat.rf;

import cofh.redstoneflux.api.IEnergyReceiver;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.AutoIOBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.fml.common.registry.GameRegistry;

public final class RFCompatPlugin implements ICompatPlugin {
    public static final AutoIOBehavior.EnergyPushHook RF_PUSH_HOOK = RFCompatPlugin::pushToRfReceiver;

    @Override
    public String modId() {
        return "redstoneflux";
    }

    @Override
    public void registerResources(ResourceTypeRegistry types) {}

    @Override
    public void registerHatches(HatchRegistry hatches) {}

    @Override
    public void init() {
        AutoIOBehavior.registerFallbackEnergyPushHook(RF_PUSH_HOOK);
    }

    public static long pushToRfReceiver(LongEnergyStorage local, ICapabilityProvider neighbor, EnumFacing face) {
        if (!(neighbor instanceof IEnergyReceiver receiver) || !receiver.canConnectEnergy(face)) {
            return 0L;
        }
        long available = local.extractEnergyLong(Integer.MAX_VALUE, true);
        if (available <= 0L) {
            return 0L;
        }
        int offer = (int) Math.min(Integer.MAX_VALUE, available);
        int accepted = receiver.receiveEnergy(face, offer, true);
        if (accepted <= 0) {
            return 0L;
        }
        long extracted = local.extractEnergyLong(accepted, false);
        if (extracted <= 0L) {
            return 0L;
        }
        int moved = receiver.receiveEnergy(face, (int) extracted, false);
        long rest = extracted - moved;
        if (rest > 0L) {
            local.receiveEnergyLong(rest, false);
        }
        return moved;
    }

    @Override
    public void registerTiles(HatchRegistry hatches) {
        for (HatchSpec spec : hatches.all()) {
            if (spec.externalEnergy() && spec.resources().contains(BuiltinResources.ENERGY)) {
                BlockHatch.registerFactory(
                        spec.id(), spec.requiresTick() ? TileRFEnergyHatchTickable::new : TileRFEnergyHatch::new);
            }
        }
        GameRegistry.registerTileEntity(TileRFEnergyHatch.class, new ResourceLocation("mmceu", "rf_energy_hatch"));
        GameRegistry.registerTileEntity(
                TileRFEnergyHatchTickable.class, new ResourceLocation("mmceu", "rf_energy_hatch_tickable"));
    }
}
