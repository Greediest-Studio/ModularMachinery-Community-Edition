package com.shiver.mmceu.compat.fluxnetworks;

import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import sonar.fluxnetworks.common.handler.TileEntityHandler;

public final class FluxNetworksCompatPlugin implements ICompatPlugin {
    private static final FluxEnergyBridge BRIDGE = new FluxEnergyBridge();
    public String modId() { return "fluxnetworks"; }
    public void registerResources(ResourceTypeRegistry types) {}
    public void registerHatches(HatchRegistry hatches) {}
    @Override public void init() {
        if (!TileEntityHandler.tileEnergyHandlers.contains(BRIDGE)) TileEntityHandler.tileEnergyHandlers.add(0, BRIDGE);
    }
}
