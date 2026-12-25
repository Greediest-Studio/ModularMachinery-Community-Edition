package com.shiver.mmceu.compat.crafttweaker.upgrade;

import crafttweaker.CraftTweakerAPI;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.minecraft.CraftTweakerMC;
import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineUpgradeHelper")
public class MachineUpgradeHelper {

    @ZenMethod
    public static void registerSupportedItem(IItemStack itemStack) {
        ItemStack stack = CraftTweakerMC.getItemStack(itemStack);
        if (!stack.isEmpty()) {
            RegistryUpgrade.addSupportedItem(stack);
        }
    }

    @ZenMethod
    public static void addFixedUpgrade(IItemStack itemStack, String upgradeName) {
        ItemStack stack = CraftTweakerMC.getItemStack(itemStack);
        if (stack.isEmpty()) {
            return;
        }
        MachineUpgrade upgrade = RegistryUpgrade.getUpgrade(upgradeName);
        if (upgrade == null) {
            CraftTweakerAPI.logError("[ModularMachinery] Could not find MachineUpgrade " + upgradeName + '!');
            return;
        }
        RegistryUpgrade.addFixedUpgrade(stack, upgrade);
    }

    @ZenMethod
    public static IItemStack addUpgradeToIItemStack(IItemStack stackCT, String upgradeName) {
        ItemStack stack = CraftTweakerMC.getItemStack(stackCT);
        if (!RegistryUpgrade.supportsUpgrade(stack)) {
            CraftTweakerAPI.logWarning(
                    "[ModularMachinery] " + stackCT.getDefinition().getId() + " does not support upgrade!");
            return stackCT;
        }
        MachineUpgrade upgrade = RegistryUpgrade.getUpgrade(upgradeName);
        if (upgrade == null) {
            CraftTweakerAPI.logWarning("[ModularMachinery] Could not found MachineUpgrade " + upgradeName + '!');
            return stackCT;
        }
        stack = stack.copy();
        RegistryUpgrade.attach(stack, upgrade);
        return CraftTweakerMC.getIItemStack(stack);
    }

    @Nullable
    @ZenMethod
    public static MachineUpgrade getUpgrade(String upgradeName) {
        return RegistryUpgrade.getUpgrade(upgradeName);
    }

    @ZenMethod
    public static SimpleDynamicMachineUpgrade castToSimpleDynamicMachineUpgrade(MachineUpgrade upgrade) {
        return upgrade instanceof SimpleDynamicMachineUpgrade ? (SimpleDynamicMachineUpgrade) upgrade : null;
    }

    @ZenMethod
    public static SimpleMachineUpgrade castToSimpleMachineUpgrade(MachineUpgrade upgrade) {
        return upgrade instanceof SimpleMachineUpgrade ? (SimpleMachineUpgrade) upgrade : null;
    }
}
