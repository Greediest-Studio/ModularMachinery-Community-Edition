package com.shiver.mmceu.compat.crafttweaker.value;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.machine.component.ModifierLedger;
import crafttweaker.annotations.ZenRegister;
import java.util.Map;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipeModifier")
public final class RecipeModifier {
    public final ResourceLocation target;
    public final String io;
    public final float value;
    public final int operation;
    public final boolean chance;

    public RecipeModifier(String type, String io, float value, int operation, boolean chance) {
        if (!"input".equalsIgnoreCase(io) && !"output".equalsIgnoreCase(io)) {
            throw new IllegalArgumentException("Unknown IO " + io);
        }
        if (operation < 0 || operation > 1 || !Float.isFinite(value)) {
            throw new IllegalArgumentException("Invalid modifier");
        }
        target = NamespaceAliases.parse(type);
        this.io = io;
        this.value = value;
        this.operation = operation;
        this.chance = chance;
    }

    public static NBTTagCompound write(Map<String, RecipeModifier> values) {
        NBTTagCompound result = new NBTTagCompound();
        values.forEach((name, value) -> {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("Type", value.target.toString());
            entry.setString("IO", value.io);
            entry.setFloat("Value", value.value);
            entry.setInteger("Operation", value.operation);
            entry.setBoolean("Chance", value.chance);
            result.setTag(name, entry);
        });
        return result;
    }

    public static void read(NBTTagCompound tag, Map<String, RecipeModifier> values) {
        values.clear();
        for (String name : tag.getKeySet()) {
            NBTTagCompound entry = tag.getCompoundTag(name);
            values.put(
                    name,
                    new RecipeModifier(
                            entry.getString("Type"),
                            entry.getString("IO"),
                            entry.getFloat("Value"),
                            entry.getInteger("Operation"),
                            entry.getBoolean("Chance")));
        }
    }

    public RecipeModifier stacked(int count) {
        return new RecipeModifier(
                target.toString(),
                io,
                operation == 0 ? value * count : (float) Math.pow(value, count),
                operation,
                chance);
    }

    public boolean multiplier() {
        return operation == 1 && !chance;
    }

    public ModifierLedger.Factor factor(ResourceTypeRegistry types) {
        boolean time = target.equals(NamespaceAliases.parse("duration"));
        int index = time ? 0 : types.ordinalOf(target);
        if (index < 0 || index >= types.size()) {
            throw new IllegalArgumentException("Unknown resource " + target);
        }
        return factor(index);
    }

    public ModifierLedger.Factor factor(int index) {
        boolean time = target.equals(NamespaceAliases.parse("duration"));
        double scale = multiplier() ? value : 1;
        double add = operation == 0 && !chance ? value : 0;
        double chanceAdd = !time && chance && operation == 0 ? value : 0;
        double chanceScale = !time && chance && operation == 1 ? value : 1;
        boolean input = "input".equalsIgnoreCase(io);
        return new ModifierLedger.Factor(
                index,
                !time && input ? scale : 1,
                !time && !input ? scale : 1,
                time ? scale : 1,
                time ? add : 0,
                !time && input ? add : 0,
                !time && !input ? add : 0,
                input ? chanceAdd : 0,
                input ? 0 : chanceAdd,
                input ? chanceScale : 1,
                input ? 1 : chanceScale);
    }
}
