package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.recipe.adapter.*;
import com.shiver.mmceu.recipe.loader.RecipeDefinitionIR;
import com.shiver.mmceu.recipe.loader.AdapterBindingIR;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.item.IIngredient;
import crafttweaker.api.item.IItemStack;
import java.util.*;
import net.minecraft.util.ResourceLocation;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipeAdapterBuilder")
public class RecipeAdapterBuilder extends RecipePrimer {
    private final ResourceLocation source;
    private final List<AdapterRuleSpec> rules = new ArrayList<>();
    private final AdapterRuleSpec.Builder global = AdapterRuleSpec.builder();

    private RecipeAdapterBuilder(String machine, String source) {
        super(source, machine, 1, 0, false);
        this.source = NamespaceAliases.parse(source);
    }

    void rule(AdapterRuleSpec spec) { rules.add(spec); }

    @ZenMethod
    public static RecipeAdapterBuilder create(String machineName, String parentMachineName) {
        return new RecipeAdapterBuilder(machineName, parentMachineName);
    }

    @ZenMethod
    public RecipeAdapterBuilder addModifier(RecipeModifier modifier) {
        global.modify(modifier.target, "input".equalsIgnoreCase(modifier.io), modifier.value,
                modifier.operation == 1, modifier.chance);
        return this;
    }

    @ZenMethod
    public RecipeAdapterRule forInput(IIngredient... inputs) {
        return new RecipeAdapterRule(this).forInput(inputs);
    }

    @ZenMethod
    public RecipeAdapterRule forOutput(IIngredient... outputs) {
        return new RecipeAdapterRule(this).forOutput(outputs);
    }

    @ZenMethod
    public RecipeAdapterRule forInputItemTypes(int count) {
        return new RecipeAdapterRule(this).forInputItemTypes(count);
    }

    @ZenMethod
    public RecipeAdapterRule forInputItemTypes(int min, int max) {
        return new RecipeAdapterRule(this).forInputItemTypes(min, max);
    }

    @ZenMethod
    public RecipeAdapterRule forOutputItemTypes(int count) {
        return new RecipeAdapterRule(this).forOutputItemTypes(count);
    }

    @ZenMethod
    public RecipeAdapterRule forOutputItemTypes(int min, int max) {
        return new RecipeAdapterRule(this).forOutputItemTypes(min, max);
    }

    @ZenMethod
    public void build() {
        AdapterBinding.Builder binding = AdapterBinding.builder(machine.toString(), source.toString());
        RecipeDefinitionIR ir = definition();
        ir.requirements.forEach(global::add);
        global.behavior(ir.callbacks, ir.preChecks, ir.conditions, ir.recipeTick, ir.factoryTick);
        global.modeMask(modeMask()).jeiCategory(loadJei ? category : "");
        binding.global(global.build());
        rules.forEach(binding::rule);
        CraftTweakerIRBridge.GLOBAL.stage(new AdapterBindingIR("CT " + machine + "/" + source, binding.build()));
    }

    @ZenMethod
    public RecipeAdapterBuilder setLoadJEI(boolean load) {
        super.setLoadJEI(load);
        return this;
    }

    @ZenMethod
    public RecipeAdapterBuilder setJEICategory(String key) {
        super.setJEICategory(key);
        return this;
    }

    @ZenMethod
    public RecipeAdapterBuilder setJEICategory(String key, String displayName) {
        super.setJEICategory(key, displayName);
        return this;
    }

    @ZenMethod
    public RecipeAdapterBuilder setJEICategory(String key, IItemStack icon) {
        super.setJEICategory(key, icon);
        return this;
    }

    @ZenMethod
    public RecipeAdapterBuilder setJEICategory(String key, String displayName, IItemStack icon) {
        super.setJEICategory(key, displayName, icon);
        return this;
    }
}
