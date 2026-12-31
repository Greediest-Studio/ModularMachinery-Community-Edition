package com.shiver.mmceu.compat.adapter;

import cofh.thermalexpansion.util.managers.machine.CentrifugeManager;
import cofh.thermalexpansion.util.managers.machine.CompactorManager;
import cofh.thermalexpansion.util.managers.machine.CompactorManager.Mode;
import cofh.thermalexpansion.util.managers.machine.CrucibleManager;
import cofh.thermalexpansion.util.managers.machine.InsolatorManager;
import cofh.thermalexpansion.util.managers.machine.InsolatorManager.InsolatorRecipe;
import cofh.thermalexpansion.util.managers.machine.PulverizerManager;
import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.adapter.SharedRecipePrototype.Key;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

public final class ThermalExpansionAdapters implements BuiltinAdapterPlugin.Factory {
    @Override
    public RecipeSource<?> create(ResourceLocation id, ResourceTypeRegistry types) {
        String name = id.toString();
        switch (id.getPath()) {
            case "pulverizer":
                return new TabularMachineSource<>(
                        name,
                        () -> Arrays.asList(PulverizerManager.getRecipeList()),
                        (r, row) -> row.input(r.getInput())
                                .output(r.getPrimaryOutput())
                                .secondaryOutput(r.getSecondaryOutput(), r.getSecondaryOutputChance() / 100d)
                                .durationFromEnergy(r.getEnergy(), 20));
            case "centrifuge":
                return new TabularMachineSource<>(
                        name,
                        () -> {
                            var seen = new java.util.HashSet<Key>();
                            return Arrays.stream(CentrifugeManager.getRecipeList())
                                    .filter(r -> r.getEnergy() > 0
                                            && !r.getInput().isEmpty()
                                            && r.getOutput().stream().anyMatch(s -> s != null && !s.isEmpty()))
                                    .filter(r -> seen.add(Key.of(TabularMachineSource.item(r.getInput(), 1))))
                                    .collect(java.util.stream.Collectors.toList());
                        },
                        (r, row) -> {
                            row.input(r.getInput()).centrifugeEnergy(r.getEnergy(), 10);
                            r.getOutput().forEach(row::output);
                        });
            case "compactor_plate":
            case "compactor_gear":
                Mode mode = id.getPath().endsWith("gear") ? Mode.GEAR : Mode.PLATE;
                return new TabularMachineSource<>(
                        name,
                        () -> Arrays.asList(CompactorManager.getRecipeList(mode)),
                        (r, row) ->
                                row.input(r.getInput()).output(r.getOutput()).durationFromEnergy(r.getEnergy(), 20));
            case "crucible":
                return new TabularMachineSource<>(
                        name,
                        () -> Arrays.asList(CrucibleManager.getRecipeList()),
                        (r, row) ->
                                row.input(r.getInput()).output(r.getOutput()).durationFromEnergy(r.getEnergy(), 40));
            case "insolator":
            case "insolator_tree":
                return new TabularMachineSource<>(name, () -> crops(name.endsWith("_tree")), (r, row) -> {
                    row.input(seed(r))
                            .output(r.getPrimaryOutput())
                            .durationFromEnergy(r.getEnergy(), 20)
                            .secondaryOutput(r.getSecondaryOutput(), r.getSecondaryOutputChance() / 100d);
                    if (!r.hasFertilizer() && !r.getSecondaryInput().isEmpty()) {
                        row.input(r.getSecondaryInput());
                    }
                    if (r.getWater() > 0) {
                        row.input(new FluidStack(FluidRegistry.WATER, r.getWater()));
                    }
                });
            default:
                throw new IllegalArgumentException(name);
        }
    }

    private static ItemStack seed(InsolatorRecipe r) {
        ItemStack first = r.getPrimaryInput();
        return r.hasFertilizer()
                        && (InsolatorManager.isItemFertilizer(first) || first.getItem() == Items.GLOWSTONE_DUST)
                ? r.getSecondaryInput()
                : first;
    }

    private static Collection<InsolatorRecipe> crops(boolean trees) {
        Map<Key, InsolatorRecipe> result = new LinkedHashMap<>();
        Arrays.stream(InsolatorManager.getRecipeList())
                .filter(r -> (r.getType() == InsolatorManager.Type.TREE) == trees)
                .sorted(Comparator.comparingInt(
                                (InsolatorRecipe r) -> r.getPrimaryOutput().getCount())
                        .thenComparingInt(InsolatorRecipe::getSecondaryOutputChance))
                .forEach(r -> result.putIfAbsent(Key.of(TabularMachineSource.item(seed(r), 1)), r));
        return result.values();
    }
}
