package com.shiver.mmceu.compat.adapter;

import cofh.thermalexpansion.util.managers.machine.CentrifugeManager;
import cofh.thermalexpansion.util.managers.machine.CompactorManager;
import cofh.thermalexpansion.util.managers.machine.CompactorManager.Mode;
import cofh.thermalexpansion.util.managers.machine.CrucibleManager;
import cofh.thermalexpansion.util.managers.machine.InsolatorManager;
import cofh.thermalexpansion.util.managers.machine.InsolatorManager.InsolatorRecipe;
import cofh.thermalexpansion.util.managers.machine.PulverizerManager;
import cofh.thermalexpansion.util.managers.machine.TransposerManager;
import cofh.thermalexpansion.util.managers.machine.TransposerManager.TransposerRecipe;
import com.shiver.mmceu.api.recipe.PrototypeBuilder.ModifierMode;
import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.adapter.SharedRecipePrototype.Key;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;

public final class ThermalExpansionAdapters implements BuiltinAdapterPlugin.Factory {
    private static final String[] CONTAINER_INPUT_KEYWORDS = {
        "bottle", "florb", "cell", "capsule", "canister", "container"
    };
    private static final String[] CONTAINER_OUTPUT_KEYWORDS = {"tipped_arrow", "potion", "florb", "filled"};

    @Override
    public RecipeSource<?> create(ResourceLocation id, ResourceTypeRegistry types) {
        String name = id.toString();
        switch (id.getPath()) {
            case "transposer":
                return new TabularMachineSource<>(
                        name, () -> fills(TransposerManager.getFillRecipeList()), (r, row) -> {
                            var cfg = MMCEUConfig.current.adapters;
                            row.modifierMode(ModifierMode.DURATION_ONLY)
                                    .input(r.getInput())
                                    .input(r.getFluid())
                                    .output(r.getOutput())
                                    .duration(cfg.transposerTime)
                                    .energyPerTick(cfg.transposerPower);
                        });
            case "pulverizer":
                return new TabularMachineSource<>(
                        name,
                        () -> Arrays.asList(PulverizerManager.getRecipeList()),
                        (r, row) -> row.input(r.getInput())
                                .output(r.getPrimaryOutput())
                                .secondaryOutput(r.getSecondaryOutput(), r.getSecondaryOutputChance() / 100.0)
                                .durationFromEnergy(r.getEnergy(), 20));
            case "centrifuge":
                return new TabularMachineSource<>(
                        name,
                        () -> {
                            Set<Key> seen = new HashSet<>();
                            return Arrays.stream(CentrifugeManager.getRecipeList())
                                    .filter(r -> r.getEnergy() > 0
                                            && !r.getInput().isEmpty()
                                            && r.getOutput().stream().anyMatch(s -> s != null && !s.isEmpty()))
                                    .filter(r -> seen.add(Key.of(TabularMachineSource.item(r.getInput(), 1))))
                                    .collect(Collectors.toList());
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
                            .secondaryOutput(r.getSecondaryOutput(), r.getSecondaryOutputChance() / 100.0);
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

    static Collection<TransposerRecipe> fills(TransposerRecipe[] recipes) {
        List<TransposerRecipe> result = new ArrayList<>();
        if (recipes == null) {
            return result;
        }

        // 在过滤容器灌装和空产出前，先统计同一输入物品对应的不同流体种类数
        Map<String, Set<String>> fluidsByInput = new HashMap<>();
        for (TransposerRecipe recipe : recipes) {
            if (!hasInput(recipe)) {
                continue;
            }
            FluidStack fluid = recipe.getFluid();
            String fluidKey = fluid.getFluid().getName() + ":" + (fluid.tag == null ? "" : fluid.tag);
            fluidsByInput
                    .computeIfAbsent(inputKey(recipe.getInput()), k -> new HashSet<>())
                    .add(fluidKey);
        }

        for (TransposerRecipe recipe : recipes) {
            if (!hasInput(recipe)) {
                continue;
            }
            ItemStack input = recipe.getInput();
            ItemStack output = recipe.getOutput();
            if (output != null
                    && !output.isEmpty()
                    && fluidsByInput.get(inputKey(input)).size() == 1
                    && !isContainerFill(input, output)) {
                result.add(recipe);
            }
        }
        return result;
    }

    private static boolean hasInput(TransposerRecipe recipe) {
        return recipe != null
                && recipe.getInput() != null
                && !recipe.getInput().isEmpty()
                && recipe.getFluid() != null
                && recipe.getFluid().amount > 0;
    }

    private static String inputKey(ItemStack stack) {
        return stack.getItem().getRegistryName()
                + ":"
                + stack.getMetadata()
                + ":"
                + (stack.hasTagCompound() ? stack.getTagCompound() : "");
    }

    static boolean isContainerFill(ItemStack input, ItemStack output) {
        if (input.getItem() == output.getItem() && input.getMetadata() != output.getMetadata()) {
            return true;
        }

        String inputPath = path(input);
        String outputPath = path(output);
        if ("arrow".equals(inputPath)
                || "bowl".equals(inputPath)
                || containsAny(inputPath, CONTAINER_INPUT_KEYWORDS)
                || containsAny(outputPath, CONTAINER_OUTPUT_KEYWORDS)) {
            return true;
        }

        var handler = FluidUtil.getFluidHandler(input);
        if (handler == null) {
            return false;
        }
        var tanks = handler.getTankProperties();
        if (tanks == null || tanks.length == 0) {
            return false;
        }
        for (var tank : tanks) {
            if (tank == null || !tank.canFill()) {
                return false;
            }
            FluidStack contents = tank.getContents();
            if (contents != null && contents.amount > 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsAny(String text, String[] keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static String path(ItemStack stack) {
        ResourceLocation name = stack.getItem().getRegistryName();
        return name == null ? "" : name.getPath();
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
