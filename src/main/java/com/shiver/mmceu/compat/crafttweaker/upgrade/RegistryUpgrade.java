package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import crafttweaker.annotations.ZenRegister;
import java.util.List;
import net.minecraft.item.ItemStack;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.RegistryUpgrade")
public final class RegistryUpgrade {
    private RegistryUpgrade() {}

    public static void registerUpgrade(String name, MachineUpgrade upgrade) {
        CraftTweakerIRBridge.GLOBAL.registerUpgrade(name, upgrade);
    }

    public static MachineUpgrade getUpgrade(String name) {
        return CraftTweakerIRBridge.GLOBAL.upgrade(name);
    }

    public static void addSupportedItem(ItemStack stack) {
        CraftTweakerIRBridge.GLOBAL.support(stack, null);
    }

    public static void addFixedUpgrade(ItemStack stack, MachineUpgrade upgrade) {
        CraftTweakerIRBridge.GLOBAL.support(stack, upgrade);
    }

    public static boolean supportsUpgrade(ItemStack stack) {
        return CraftTweakerIRBridge.GLOBAL.supported(stack);
    }

    public static boolean isUpgradeItem(ItemStack stack) {
        return supportsUpgrade(stack) || !getItemUpgradeList(stack).isEmpty();
    }

    public static void attach(ItemStack stack, MachineUpgrade upgrade) {
        stack.getOrCreateSubCompound("MMCEUUpgrades")
                .setBoolean(upgrade.getType().getName(), true);
    }

    public static List<MachineUpgrade> getItemUpgradeList(ItemStack stack) {
        return CraftTweakerIRBridge.GLOBAL.itemUpgrades(stack);
    }
}
