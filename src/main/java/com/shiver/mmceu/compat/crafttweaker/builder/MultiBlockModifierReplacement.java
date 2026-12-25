package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.compat.crafttweaker.controller.IMachineController;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.machine.TileController;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.item.IItemStack;
import java.util.*;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.MultiBlockModifierReplacement")
public class MultiBlockModifierReplacement {
    public final String name;
    public final List<RecipeModifier> modifiers;
    public final IItemStack icon;
    private final BlockArray blocks;

    MultiBlockModifierReplacement(String name, BlockArray blocks, List<RecipeModifier> modifiers, IItemStack icon) {
        this.name = name;
        this.blocks = Objects.requireNonNull(blocks);
        this.modifiers = Collections.unmodifiableList(new ArrayList<>(modifiers));
        this.icon = icon;
    }

    @ZenGetter("blockArray")
    public BlockArray getBlockArray() {
        return blocks;
    }

    @ZenMethod
    public boolean matches(IMachineController ctrl) {
        return ctrl != null && matches(ctrl.getController());
    }

    public boolean matches(TileController ctrl) {
        return ctrl != null
                && ctrl.structure() != null
                && blocks.matches(ctrl.structure().access(), ctrl.getPos(), ctrl.facing());
    }
}
