package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.item.IItemStack;
import java.util.*;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.MultiblockModifierBuilder")
public class MultiBlockModifierBuilder {
    private final String name;
    private BlockArray blocks;
    private IItemStack icon;
    private final List<RecipeModifier> factors = new ArrayList<>();

    private MultiBlockModifierBuilder(String name) {
        this.name = name;
    }

    @ZenMethod
    public static MultiBlockModifierBuilder newBuilder() {
        return new MultiBlockModifierBuilder("");
    }

    @ZenMethod
    public static MultiBlockModifierBuilder newBuilder(String modifierName) {
        return new MultiBlockModifierBuilder(modifierName);
    }

    @ZenMethod
    public MultiBlockModifierBuilder setBlockArray(BlockArray blockArray) {
        blocks = blockArray;
        return this;
    }

    @ZenMethod
    public MultiBlockModifierBuilder addModifier(RecipeModifier... modifiers) {
        Collections.addAll(factors, modifiers);
        return this;
    }

    @ZenMethod
    public MultiBlockModifierBuilder setDescriptiveStack(final IItemStack descriptiveStack) {
        icon = descriptiveStack;
        return this;
    }

    @ZenMethod
    public MultiBlockModifierReplacement build() {
        return new MultiBlockModifierReplacement(name, blocks, factors, icon);
    }
}
