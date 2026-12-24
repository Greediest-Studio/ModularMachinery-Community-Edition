package com.shiver.mmceu.compat.gtceu;

import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import gregtech.api.capability.GregtechCapabilities;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

public final class GTCEuCompatPlugin implements ICompatPlugin {
    public String modId() { return "gregtech"; }
    public void registerResources(ResourceTypeRegistry types) {}
    public void registerHatches(HatchRegistry hatches) {}
    @Override public void init() { MinecraftForge.EVENT_BUS.register(this); }
    @SubscribeEvent public void attach(AttachCapabilitiesEvent<TileEntity> event) {
        // Forge gathers capabilities in the superclass constructor, before the spec is attached.
        if (!(event.getObject() instanceof TileHatch hatch)) return;
        event.addCapability(new ResourceLocation("mmceu:gregtech_energy"), new ICapabilityProvider() {
            private GTCEuEnergyBridge bridge;
            public boolean hasCapability(Capability<?> cap, EnumFacing side) { return getCapability(cap, side) != null; }
            public <T> T getCapability(Capability<T> cap, EnumFacing side) {
                if (cap == null || cap != GregtechCapabilities.CAPABILITY_ENERGY_CONTAINER || hatch.isInvalid()) return null;
                if (bridge == null) {
                    StorageBehavior<?> behavior = hatch.behavior(StorageBehavior.class);
                    if (behavior == null || !(behavior.handler() instanceof LongEnergyStorage storage)) return null;
                    bridge = GTCEuEnergyBridge.forStorage(storage, MMCEUConfig.current.compat.fePerEu, hatch::ioRole);
                }
                return GregtechCapabilities.CAPABILITY_ENERGY_CONTAINER.cast(bridge);
            }
        });
    }
}
