package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.compat.mekanism.GasRequirementStack;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import java.util.List;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;

final class GasSupport {

    private GasSupport() {}

    static void append(List<RecipeRequirement<?, ?, ?>> lines, HatchRole io, Object internal, boolean tick) {
        GasStack stack = (GasStack) internal;
        append(lines, io, stack.getGas().getName(), stack.amount, tick);
    }

    static void append(List<RecipeRequirement<?, ?, ?>> lines, HatchRole io, String name, int amount, boolean tick) {
        lines.add(new RecipeRequirement<>(
                MekanismCompatPlugin.GAS,
                io,
                new GasRequirementStack(GasRegistry.getGas(name), amount),
                tick,
                1,
                "",
                true,
                false));
    }
}
