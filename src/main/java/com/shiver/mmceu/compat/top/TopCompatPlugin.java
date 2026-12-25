package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import net.minecraftforge.fml.common.event.FMLInterModComms;

public final class TopCompatPlugin implements ICompatPlugin {
    public String modId() {
        return "theoneprobe";
    }

    public void registerResources(ResourceTypeRegistry registry) {}

    public void registerHatches(HatchRegistry registry) {}

    @Override
    public void init() {
        FMLInterModComms.sendFunctionMessage(modId(), "getTheOneProbe", "com.shiver.mmceu.compat.top.MMCEUTopProvider");
    }
}
