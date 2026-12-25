package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import crafttweaker.annotations.ZenRegister;
import net.minecraft.util.ResourceLocation;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.StatedMachineComponentBuilder")
public class StatedMachineComponentBuilder {
    private final ResourceLocation id;
    private boolean coloured;

    private StatedMachineComponentBuilder(String name) {
        id = NamespaceAliases.parse(name);
    }

    @ZenMethod
    public static StatedMachineComponentBuilder newBuilder(String registryName) {
        return new StatedMachineComponentBuilder(registryName);
    }

    @ZenMethod
    public StatedMachineComponentBuilder setColoured(boolean value) {
        coloured = value;
        return this;
    }

    @ZenMethod
    public void build() {
        ScriptBuilders.current().components.put(id, coloured);
        com.shiver.mmceu.core.block.ModContent.registerStatedComponent(id, coloured);
    }
}
