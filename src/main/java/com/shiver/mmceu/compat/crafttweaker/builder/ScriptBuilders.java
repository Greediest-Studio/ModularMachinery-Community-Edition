package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import net.minecraft.util.ResourceLocation;
import java.util.*;

/** Owned by one script generation. Mutable builders never enter the compiled registry. */
public final class ScriptBuilders {
    private final Map<ResourceLocation, MachineEdits> patches = new LinkedHashMap<>();
    final Map<ResourceLocation, MachineBuilder> machines = new LinkedHashMap<>();
    final Map<ResourceLocation, Boolean> components = new LinkedHashMap<>();

    public static ScriptBuilders current() { return CraftTweakerIRBridge.GLOBAL.builders(); }
    public Map<ResourceLocation, Boolean> components() { return Collections.unmodifiableMap(components); }

    /** Syncs preinit-registered CraftTweaker stated components and dedicated controllers into {@link com.shiver.mmceu.core.block.ModContent}. */
    public static void syncPreInitBlocks() {
        ScriptBuilders current = current();
        current.components.forEach(com.shiver.mmceu.core.block.ModContent::registerStatedComponent);
        for (MachineBuilder builder : current.machines.values()) {
            com.shiver.mmceu.core.block.ModContent.registerDedicatedController(
                    builder.id, builder.localizedName(), builder.machineColor(),
                    builder.hasFactory(), builder.factoryOnly());
        }
    }

    public List<MultiBlockModifierReplacement> modifiers(ResourceLocation id) {
        MachineBuilder builder = machines.get(id);
        return builder == null ? Collections.emptyList() : builder.modifiers();
    }

    MachineEdits edits(String name) {
        ResourceLocation id = NamespaceAliases.parse(name);
        MachineBuilder builder = machines.get(id);
        return builder == null ? patches.computeIfAbsent(id, k -> new MachineEdits()) : builder.edits;
    }

    MachineEdits takeEdits(ResourceLocation id) {
        MachineEdits pending = patches.remove(id);
        return pending == null ? new MachineEdits() : pending;
    }

    public MachineBuilder machine(String id) {
        MachineBuilder result = machines.get(NamespaceAliases.parse(id));
        if (result == null) throw new IllegalArgumentException("Unknown script machine " + id);
        return result;
    }

    public void export(DefinitionIRBundle.Builder target) {
        patches.forEach((id, edits) -> {
            try { target.add(edits.freeze(id)); }
            catch (RuntimeException e) { target.report.error("CT " + id, "$.machine", e.toString()); }
        });
        for (MachineBuilder builder : machines.values()) {
            try { target.add(builder.definition()); }
            catch (RuntimeException e) { target.report.error("CT " + builder.id, "$.machine", e.toString()); }
        }
    }
}
