package com.shiver.mmceu.compat.crafttweaker.value;

import com.shiver.mmceu.client.renderer.GeoModelRegistry;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import crafttweaker.annotations.ZenRegister;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.FMLCommonHandler;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.GeoMachineModel")
public class GeoMachineModel {

    @ZenMethod
    public static void registerGeoMachineModel(String modelName, String modelLocation, String textureLocation, String animationFileLocation) {
        if (FMLCommonHandler.instance().getSide().isServer() || !GeoModelRegistry.available()) {
            return;
        }

        ResourceLocation modelLocationRL = NamespaceAliases.parse(modelLocation);
        ResourceLocation textureLocationRL = NamespaceAliases.parse(textureLocation);
        ResourceLocation animationFileLocationRL = animationFileLocation == null || animationFileLocation.isEmpty()
                ? null : NamespaceAliases.parse(animationFileLocation);

        GeoModelRegistry.register(modelName, modelLocationRL, textureLocationRL, animationFileLocationRL);
    }
}
