/*******************************************************************************
 * HellFirePvP / Modular Machinery 2019
 *
 * This project is licensed under GNU GENERAL PUBLIC LICENSE Version 3.
 * The source code is available on github: https://github.com/HellFirePvP/ModularMachinery
 * For further details, see the License file there.
 ******************************************************************************/

package hellfirepvp.modularmachinery.common.integration.crafttweaker;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import crafttweaker.CraftTweakerAPI;
import crafttweaker.annotations.ZenRegister;
import net.minecraft.util.ResourceLocation;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

/**
 * This class is part of the Modular Machinery Mod
 * The complete source code for this mod can be found on github.
 * Class: RecipeBuilder
 * Created by HellFirePvP
 * Date: 02.01.2018 / 18:16
 */
@ZenRegister
@ZenClass("mods.modularmachinery.RecipeBuilder")
public class RecipeBuilder {
    @ZenMethod
    public static RecipePrimer newBuilder(String recipeRegistryName, String associatedMachineRegistryName, int processingTickTime) {
        return newBuilder(recipeRegistryName, associatedMachineRegistryName, processingTickTime, 0);
    }

    @ZenMethod
    public static RecipePrimer newBuilder(String recipeRegistryName, String associatedMachineRegistryName, int processingTickTime, int sortingPriority) {
        return newBuilder(recipeRegistryName, associatedMachineRegistryName, processingTickTime, sortingPriority, false);
    }

    @ZenMethod
    public static RecipePrimer newBuilder(String recipeRegistryName, String associatedMachineRegistryName, int processingTickTime, int sortingPriority, boolean cancelIfPerTickFails) {
        ResourceLocation recipeLoc = NamespaceAliases.parse(recipeRegistryName);
        ResourceLocation machineLoc = NamespaceAliases.parse(associatedMachineRegistryName);
        String path = recipeLoc.getPath();

        if (!path.matches("[._\\-a-zA-Z][._\\-a-zA-Z0-9]*")) {
            CraftTweakerAPI.logWarning("[ModularMachinery] Dangerous recipe registry name: " + path);
        }
        if (processingTickTime <= 0) {
            CraftTweakerAPI.logWarning("[ModularMachinery] Recipe processing tick time has to be at least 1 tick!");
            processingTickTime = 1;
        }

        return new RecipePrimer(recipeLoc, machineLoc, processingTickTime, sortingPriority, cancelIfPerTickFails);
    }

}
