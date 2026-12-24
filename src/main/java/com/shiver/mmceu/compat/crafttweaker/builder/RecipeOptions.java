package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedItemCheckerCT;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedItemModifierCT;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import java.util.*;
import net.minecraft.nbt.NBTTagCompound;

final class RecipeOptions {
    boolean catalyst;
    IngredientArrayPrimer random;
    int min = -1, max, durability, trigger;
    boolean unaffected, repeatable, ignoreOutput;
    NBTTagCompound preview;
    AdvancedItemCheckerCT checker;
    final List<AdvancedItemModifierCT> modifiers = new ArrayList<>();
    final List<RecipeModifier> catalysts = new ArrayList<>();
    final List<String> tooltips = new ArrayList<>();

    void range(int min, int max) {
        if (min < 0 || max < min) throw new IllegalArgumentException("Invalid amount range");
        this.min = min;
        this.max = max;
    }
}
