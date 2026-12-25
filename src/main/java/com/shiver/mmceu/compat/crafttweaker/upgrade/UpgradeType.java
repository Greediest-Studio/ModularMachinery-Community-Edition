package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.util.ResourceLocation;

public final class UpgradeType {
    private final String name;
    public final String localizedName;
    public final float level;
    public final int maxStack;
    private final Set<ResourceLocation> allowed = new HashSet<>(), denied = new HashSet<>();

    public UpgradeType(String name, String localizedName, float level, int maxStack) {
        if (maxStack < 1) {
            throw new IllegalArgumentException("Invalid stack limit");
        }
        this.name = name;
        this.localizedName = localizedName;
        this.level = level;
        this.maxStack = maxStack;
    }

    public String getName() {
        return name;
    }

    public int getMaxStack() {
        return maxStack;
    }

    public void addCompatibleMachine(String id) {
        allowed.add(NamespaceAliases.parse(id));
    }

    public void addIncompatibleMachine(String id) {
        denied.add(NamespaceAliases.parse(id));
    }

    public boolean accepts(ResourceLocation id) {
        return !denied.contains(id) && (allowed.isEmpty() || allowed.contains(id));
    }
}
