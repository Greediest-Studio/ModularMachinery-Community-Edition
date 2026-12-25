package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.core.registry.*;
import crafttweaker.annotations.ZenRegister;
import java.util.*;
import net.minecraft.util.ResourceLocation;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineRegistry")
public class MachineRegistry {
    @ZenMethod
    public static String[] getAllRegisteredMachinery() {
        Set<ResourceLocation> ids =
                new LinkedHashSet<>(ScriptBuilders.current().machines.keySet());
        RegistrySnapshot live = RegistryHolder.GLOBAL.current();
        if (live != null) {
            ids.addAll(live.machines.keySet());
        }
        return ids.stream().map(ResourceLocation::toString).toArray(String[]::new);
    }
}
