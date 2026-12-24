package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import net.minecraft.util.ResourceLocation;
import java.util.*;

/** Owned by one script generation. Mutable builders never enter the compiled registry. */
public final class ScriptBuilders {
    final Map<ResourceLocation, MachineBuilder> machines = new LinkedHashMap<>();
    final Map<ResourceLocation, Boolean> components = new LinkedHashMap<>();

    public static ScriptBuilders current() { return CraftTweakerIRBridge.GLOBAL.builders(); }
    public Map<ResourceLocation, Boolean> components() { return Collections.unmodifiableMap(components); }

    public List<MultiBlockModifierReplacement> modifiers(ResourceLocation id) {
        MachineBuilder builder = machines.get(id);
        return builder == null ? Collections.emptyList() : builder.modifiers();
    }

    public MachineBuilder machine(String id) {
        MachineBuilder result = machines.get(NamespaceAliases.parse(id));
        if (result == null) throw new IllegalArgumentException("Unknown script machine " + id);
        return result;
    }

    public void export(DefinitionIRBundle.Builder target) {
        for (MachineBuilder builder : machines.values()) {
            try { target.add(builder.definition()); }
            catch (RuntimeException e) { target.report.error("CT " + builder.id, "$.machine", e.toString()); }
        }
    }
}
