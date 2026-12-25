package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.compat.adapter.AspectResourceType;
import com.shiver.mmceu.compat.mekanism.GasRequirementStack;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import mekanism.api.gas.GasStack;
import mekanism.client.jei.MekanismJEI;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.ingredients.IIngredientRegistry;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.recipe.IIngredientType;
import net.minecraftforge.fml.common.Loader;
import thaumcraft.api.aspects.AspectList;

final class NativeJeiResources<T> {
    private static final List<NativeJeiResources<?>> TYPES = new ArrayList<>();
    private final IIngredientType<T> type;
    private final Function<Object, T> convert;

    private NativeJeiResources(IIngredientType<T> type, Function<Object, T> convert) {
        this.type = type;
        this.convert = convert;
    }

    static void register(IIngredientRegistry registry) {
        TYPES.clear();
        if (Loader.isModLoaded("mekanism")) {
            MekGasJeiBridge.register(registry);
        }
        if (Loader.isModLoaded("thaumcraft")) {
            Aspects.register(registry);
        }
    }

    static final class MekGasJeiBridge {
        static void register(IIngredientRegistry registry) {
            if (registry.getRegisteredIngredientTypes().contains(MekanismJEI.TYPE_GAS)) {
                TYPES.add(adapter());
            }
        }

        static NativeJeiResources<GasStack> adapter() {
            return new NativeJeiResources<>(
                    MekanismJEI.TYPE_GAS,
                    s -> s instanceof GasRequirementStack gas ? new GasStack(gas.gas(), amount(gas.amount())) : null);
        }
    }

    private static final class Aspects {
        @SuppressWarnings("unchecked")
        static void register(IIngredientRegistry registry) {
            for (IIngredientType<?> type : registry.getRegisteredIngredientTypes()) {
                if (type.getIngredientClass() == AspectList.class) {
                    TYPES.add(new NativeJeiResources<>(
                            (IIngredientType<AspectList>) type,
                            s -> s instanceof AspectResourceType.Cost c
                                    ? new AspectList().add(c.aspect, amount(c.amount()))
                                    : null));
                }
            }
        }
    }

    private static int amount(long value) {
        return (int) Math.max(1, Math.min(Integer.MAX_VALUE, value));
    }

    static void index(IIngredients out, List<RecipeRequirement<?, ?, ?>> lines, boolean input) {
        for (var adapter : TYPES) {
            adapter.add(out, lines, input);
        }
    }

    void add(IIngredients out, List<RecipeRequirement<?, ?, ?>> lines, boolean input) {
        List<T> values = new ArrayList<>();
        for (var line : lines) {
            T value = convert.apply(line.stack);
            if (value != null) {
                values.add(value);
            }
        }
        if (values.isEmpty()) {
            return;
        }
        if (input) {
            out.setInputs(type, values);
        } else {
            out.setOutputs(type, values);
        }
    }

    static void bind(IRecipeLayout layout, FlowRecipeModel view, java.util.Set<Object> bound) {
        for (var adapter : TYPES) {
            adapter.slots(layout, view, bound);
        }
    }

    void slots(IRecipeLayout layout, FlowRecipeModel view, java.util.Set<Object> bound) {
        List<RecipeRequirement<?, ?, ?>> lines = new ArrayList<>();
        for (var cell : view.cells()) {
            var line = view.line(cell);
            T value = convert.apply(line.stack);
            if (value == null) {
                continue;
            }
            var group = layout.getIngredientsGroup(type);
            int i = lines.size();
            if (i == 0) {
                group.addTooltipCallback((index, input, stack, tips) ->
                        tips.addAll(FlowRecipeWrapper.options(lines.get(index), FlowRecipeWrapper::translate)));
            }
            group.init(i, cell.input, cell.bounds.x + 1, cell.bounds.y + 1);
            lines.add(line);
            group.set(i, value);
            bound.add(line);
        }
    }
}
