package com.shiver.mmceu.compat.crafttweaker.upgrade;

import java.util.List;
import java.util.function.Function;
import net.minecraft.item.ItemStack;

public final class UpgradeDescriptions {
    private UpgradeDescriptions() {}

    public static void appendBus(Iterable<ItemStack> stacks, Function<String, String> title, List<String> lines) {
        BusUpgrades upgrades = new BusUpgrades();
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) {
                continue;
            }
            for (MachineUpgrade upgrade : RegistryUpgrade.getItemUpgradeList(stack.copy())) {
                upgrades.add(upgrade, stack.getCount());
            }
        }
        for (MachineUpgrade upgrade : upgrades.entries()) {
            UpgradeType type = upgrade.getType();
            String name = type.localizedName;
            if (name == null || name.isEmpty()) {
                name = type.getName();
            }
            lines.add(title.apply(name + " ×" + upgrade.getStackSize()));
            List<String> description = upgrade.getBusGUIDescriptions();
            lines.addAll(description.isEmpty() ? upgrade.getDescriptions() : description);
        }
    }

    public static void appendTooltip(ItemStack stack, List<String> lines) {
        if (stack.isEmpty() || !RegistryUpgrade.supportsUpgrade(stack)) {
            return;
        }
        for (MachineUpgrade upgrade : RegistryUpgrade.getItemUpgradeList(stack.copy())) {
            lines.addAll(upgrade.getDescriptions());
        }
    }
}
