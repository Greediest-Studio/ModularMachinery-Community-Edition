package com.shiver.mmceu.compat.crafttweaker.value;

import com.shiver.mmceu.client.renderer.geo.GeckoSupport;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import crafttweaker.annotations.ZenRegister;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.GeoMachineModel")
public class GeoMachineModel {

    @ZenMethod
    public static void registerGeoMachineModel(
            String modelName, String modelLocation, String textureLocation, String animationFileLocation) {
        if (FMLCommonHandler.instance().getSide().isServer() || !GeckoSupport.available()) {
            return;
        }

        ResourceLocation modelLocationRL = NamespaceAliases.parse(modelLocation);
        ResourceLocation textureLocationRL = NamespaceAliases.parse(textureLocation);
        ResourceLocation animationFileLocationRL = animationFileLocation == null || animationFileLocation.isEmpty()
                ? null
                : NamespaceAliases.parse(animationFileLocation);

        Client.register(modelName, modelLocationRL, textureLocationRL, animationFileLocationRL);
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {
        static void register(
                String modelName,
                ResourceLocation modelLocationRL,
                ResourceLocation textureLocationRL,
                ResourceLocation animationFileLocationRL) {
            com.shiver.mmceu.client.renderer.geo.GeoModelRegistry.register(
                    modelName, modelLocationRL, textureLocationRL, animationFileLocationRL);
        }
    }
}
