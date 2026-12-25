package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

public final class BusUpgrades {
    private final List<MachineUpgrade> entries = new ArrayList<>();
    private final Map<String, MachineUpgrade> merged = new HashMap<>();
    private final Map<String, Integer> dynamicCounts = new HashMap<>();

    public static List<MachineUpgrade> collect(
            CraftTweakerIRBridge bridge, ResourceLocation machine, List<UpgradeBehavior> buses) {
        BusUpgrades result = new BusUpgrades();
        for (UpgradeBehavior bus : buses) {
            FlatItemStorage inventory = bus.handler();
            for (int i = 0; i < inventory.getSlots(); i++) {
                ItemStack stack = inventory.getStackInSlot(i);
                if (stack.isEmpty()) {
                    continue;
                }
                for (MachineUpgrade upgrade : bridge.itemUpgrades(stack)) {
                    if (!upgrade.getType().accepts(machine)) {
                        continue;
                    }
                    if (upgrade instanceof SimpleDynamicMachineUpgrade dynamic) {
                        dynamic.bind(bus, i);
                    }
                    result.add(upgrade, stack.getCount());
                }
            }
        }
        return result.entries;
    }

    public void add(MachineUpgrade upgrade, int count) {
        UpgradeType type = upgrade.getType();
        String name = type.getName();
        if (upgrade instanceof SimpleDynamicMachineUpgrade) {
            int used = dynamicCounts.getOrDefault(name, 0);
            if (used >= type.maxStack) {
                return;
            }
            dynamicCounts.put(name, used + 1);
            entries.add(upgrade);
        } else {
            MachineUpgrade first = merged.putIfAbsent(name, upgrade);
            if (first == null) {
                upgrade.stackSize = Math.max(1, Math.min(count, type.maxStack));
                entries.add(upgrade);
            } else {
                first.stackSize += Math.min(count, first.type.maxStack - first.stackSize);
            }
        }
    }

    public List<MachineUpgrade> entries() {
        return entries;
    }
}
