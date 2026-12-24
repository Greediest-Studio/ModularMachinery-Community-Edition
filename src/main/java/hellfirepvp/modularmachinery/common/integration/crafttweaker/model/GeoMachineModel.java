package hellfirepvp.modularmachinery.common.integration.crafttweaker.model;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import crafttweaker.annotations.ZenRegister;
import github.kasuminova.mmce.client.model.DynamicMachineModelRegistry;
import github.kasuminova.mmce.client.model.MachineControllerModel;
import github.kasuminova.mmce.common.util.Sides;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.FMLCommonHandler;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.GeoMachineModel")
public class GeoMachineModel {

    @ZenMethod
    public static void registerGeoMachineModel(String modelName, String modelLocation, String textureLocation, String animationFileLocation) {
        if (FMLCommonHandler.instance().getSide().isServer()) {
            return;
        }

        ResourceLocation modelLocationRL = NamespaceAliases.parse(modelLocation);
        ResourceLocation textureLocationRL = NamespaceAliases.parse(textureLocation);
        ResourceLocation animationFileLocationRL = NamespaceAliases.parse(animationFileLocation);

        MachineControllerModel model = new MachineControllerModel(modelName, modelLocationRL, textureLocationRL, animationFileLocationRL);
        if (Sides.isClient()) {
            model.initializePool();
        }
        DynamicMachineModelRegistry.INSTANCE.registerMachineModel(modelName, model);
    }

}
