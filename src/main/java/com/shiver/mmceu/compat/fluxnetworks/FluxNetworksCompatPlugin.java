package com.shiver.mmceu.compat.fluxnetworks;

import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.AutoIOBehavior;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import sonar.fluxnetworks.api.energy.ITileEnergyHandler;
import sonar.fluxnetworks.common.handler.TileEntityHandler;

public final class FluxNetworksCompatPlugin implements ICompatPlugin {
    private static final FluxEnergyBridge BRIDGE = new FluxEnergyBridge();
    public static final AutoIOBehavior.EnergyPushHook FLUX_PUSH_HOOK = FluxNetworksCompatPlugin::pushToFluxNeighbor;

    public String modId() {
        return "fluxnetworks";
    }

    public void registerResources(ResourceTypeRegistry types) {}

    public void registerHatches(HatchRegistry hatches) {}

    @Override
    public void init() {
        if (!MMCEUConfig.current.general.enableFluxNetworksIntegration) {
            return;
        }
        if (!TileEntityHandler.tileEnergyHandlers.contains(BRIDGE)) {
            TileEntityHandler.tileEnergyHandlers.add(0, BRIDGE);
        }
        AutoIOBehavior.registerEnergyPushHook(FLUX_PUSH_HOOK);
    }

    public static long pushToFluxNeighbor(LongEnergyStorage local, ICapabilityProvider neighbor, EnumFacing face) {
        if (!(neighbor instanceof TileEntity tile) || tile.isInvalid()) {
            return 0L;
        }
        long available = local.extractEnergyLong(Long.MAX_VALUE, true);
        if (available <= 0L) {
            return 0L;
        }
        for (ITileEnergyHandler handler : TileEntityHandler.tileEnergyHandlers) {
            if (handler == null || handler == BRIDGE) {
                continue;
            }
            if (!handler.hasCapability(tile, face) || !handler.canAddEnergy(tile, face)) {
                continue;
            }
            long accepted = handler.addEnergy(available, tile, face, true);
            if (accepted <= 0L) {
                continue;
            }
            long extracted = local.extractEnergyLong(accepted, false);
            if (extracted <= 0L) {
                return 0L;
            }
            long moved = handler.addEnergy(extracted, tile, face, false);
            long rest = extracted - moved;
            if (rest > 0L) {
                local.receiveEnergyLong(rest, false);
            }
            return moved;
        }
        return 0L;
    }
}
