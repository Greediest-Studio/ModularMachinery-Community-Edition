package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.SmartInterfaceRequirement;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.MissingFormatArgumentException;
import java.util.function.Function;
import javax.annotation.Nullable;

public final class RecipeRequirementTips {
    public static final int LINE_HEIGHT = 9;
    public static final int SPLIT_HEIGHT = 2;

    private RecipeRequirementTips() {}

    public static List<List<String>> buildRequirementTipGroups(
            CompiledRecipe recipe, @Nullable MachineDefinition definition) {
        List<List<String>> groups = new ArrayList<>();

        List<String> energyIn = buildEnergyTooltip(recipe, true);
        if (!energyIn.isEmpty()) {
            groups.add(energyIn);
        }

        List<String> energyOut = buildEnergyTooltip(recipe, false);
        if (!energyOut.isEmpty()) {
            groups.add(energyOut);
        }

        List<String> fuelIn = buildFuelTooltip(recipe);
        if (!fuelIn.isEmpty()) {
            groups.add(fuelIn);
        }

        List<String> smartTips = buildSmartInterfaceTooltip(recipe, definition);
        if (!smartTips.isEmpty()) {
            groups.add(smartTips);
        }

        return groups;
    }

    public static List<String> formatRecipeTooltips(CompiledRecipe recipe) {
        return formatRecipeTooltips(recipe, JeiNumberFormat::formatIfTranslated);
    }

    public static List<String> formatRecipeTooltips(CompiledRecipe recipe, Function<String, String> localizer) {
        if (recipe.tooltips.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>(recipe.tooltips.size());
        for (String tip : recipe.tooltips) {
            out.add(localizer.apply(tip));
        }
        return out;
    }

    public static long totalEnergyPerTick(CompiledRecipe recipe, boolean input) {
        long total = 0L;
        int count = input ? recipe.inputCount() : recipe.outputCount();
        for (int i = 0; i < count; i++) {
            CompiledRecipe.Bucket bucket = input ? recipe.input(i) : recipe.output(i);
            for (int j = 0; j < bucket.size(); j++) {
                RecipeRequirement<?, ?, ?> req = bucket.get(j);
                if (req.stack instanceof EnergyRequirementStack energy) {
                    if (req.perTick || energy.perTick()) {
                        total = saturatedAdd(total, energy.amount());
                    }
                }
            }
        }
        return total;
    }

    public static long totalFixedEnergy(CompiledRecipe recipe, boolean input) {
        long total = 0L;
        int count = input ? recipe.inputCount() : recipe.outputCount();
        for (int i = 0; i < count; i++) {
            CompiledRecipe.Bucket bucket = input ? recipe.input(i) : recipe.output(i);
            for (int j = 0; j < bucket.size(); j++) {
                RecipeRequirement<?, ?, ?> req = bucket.get(j);
                if (req.stack instanceof EnergyRequirementStack energy) {
                    if (!req.perTick && !energy.perTick()) {
                        total = saturatedAdd(total, energy.amount());
                    }
                }
            }
        }
        return total;
    }

    public static boolean hasAnyEnergy(CompiledRecipe recipe, boolean input) {
        return totalEnergyPerTick(recipe, input) > 0L || totalFixedEnergy(recipe, input) > 0L;
    }

    private static List<String> buildEnergyTooltip(CompiledRecipe recipe, boolean input) {
        long perTick = totalEnergyPerTick(recipe, input);
        long fixed = totalFixedEnergy(recipe, input);
        if (perTick <= 0L && fixed <= 0L) {
            return Collections.emptyList();
        }

        MMCEUConfig.EnergyUnit unit = MMCEUConfig.current.client.energyUnit;
        String unitKey = "tooltip.energy.type." + unit.name().toLowerCase(Locale.ROOT);
        String energyType = JeiNumberFormat.hasKey(unitKey) ? JeiNumberFormat.translate(unitKey) : unit.label();

        long displayPerTick = unit.display(perTick);
        BigInteger totalRaw = BigInteger.valueOf(fixed)
                .add(BigInteger.valueOf(perTick).multiply(BigInteger.valueOf(recipe.durationTicks)));
        BigInteger displayTotalBig = unit.display(totalRaw);
        long displayTotal = displayTotalBig.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0
                ? Long.MAX_VALUE
                : displayTotalBig.longValue();

        String ioKey = input ? "tooltip.machinery.energy.in" : "tooltip.machinery.energy.out";
        List<String> tooltip = new ArrayList<>(2);
        if (perTick > 0L) {
            tooltip.add(JeiNumberFormat.translate(ioKey)
                    + JeiNumberFormat.translate(
                            "tooltip.machinery.energy.tick", JeiNumberFormat.formatNumber(displayPerTick), energyType));
            tooltip.add(JeiNumberFormat.translate(
                    "tooltip.machinery.energy.total", JeiNumberFormat.formatNumber(displayTotal), energyType));
        } else {
            tooltip.add(JeiNumberFormat.translate(ioKey)
                    + JeiNumberFormat.translate(
                            "tooltip.machinery.energy.total", JeiNumberFormat.formatNumber(displayTotal), energyType));
        }
        return tooltip;
    }

    private static List<String> buildFuelTooltip(CompiledRecipe recipe) {
        long totalFuelIn = 0L;
        for (int i = 0; i < recipe.inputCount(); i++) {
            CompiledRecipe.Bucket bucket = recipe.input(i);
            for (int j = 0; j < bucket.size(); j++) {
                RecipeRequirement<?, ?, ?> req = bucket.get(j);
                if (req.stack instanceof ItemRequirementStack item && item.isFuel()) {
                    totalFuelIn = saturatedAdd(totalFuelIn, item.amount());
                }
            }
        }
        if (totalFuelIn <= 0L) {
            return Collections.emptyList();
        }
        List<String> tooltip = new ArrayList<>(2);
        tooltip.add(JeiNumberFormat.translate("tooltip.machinery.fuel.in"));
        tooltip.add(JeiNumberFormat.translate("tooltip.machinery.fuel.in.total", totalFuelIn));
        return tooltip;
    }

    private static List<String> buildSmartInterfaceTooltip(
            CompiledRecipe recipe, @Nullable MachineDefinition definition) {
        if (recipe.smartInterfaces.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> tooltip = new ArrayList<>();
        for (SmartInterfaceRequirement req : recipe.smartInterfaces) {
            float minValue = req.minValue;
            float maxValue = req.maxValue;
            MachineBehaviorSpec.SmartInfo info =
                    definition == null ? null : definition.behavior.smartInfo.get(req.type);
            if (info != null && !info.jeiTooltip.isEmpty()) {
                try {
                    if (info.jeiTooltipArgsCount == 1) {
                        tooltip.add(String.format(info.jeiTooltip, minValue));
                        continue;
                    } else if (info.jeiTooltipArgsCount == 2) {
                        tooltip.add(String.format(info.jeiTooltip, minValue, maxValue));
                        continue;
                    }
                    MMCEUMod.LOG.warn(
                            "Invalid JEITooltipArgsCount, using default format. Type: {}, Tooltip: {}",
                            req.type,
                            info.jeiTooltip);
                } catch (MissingFormatArgumentException ex) {
                    MMCEUMod.LOG.warn(
                            "Invalid JEI tooltip format string, using default format. Type: {}, Tooltip: {}",
                            req.type,
                            info.jeiTooltip);
                }
            }

            if (minValue == maxValue) {
                tooltip.add(JeiNumberFormat.translate("tooltip.machinery.smartinterface.value", minValue));
            } else {
                tooltip.add(JeiNumberFormat.translate("tooltip.machinery.smartinterface.minvalue", minValue));
                tooltip.add(JeiNumberFormat.translate("tooltip.machinery.smartinterface.maxvalue", maxValue));
            }
        }
        return tooltip;
    }

    private static long saturatedAdd(long a, long b) {
        if (b > 0L && a > Long.MAX_VALUE - b) {
            return Long.MAX_VALUE;
        }
        return a + b;
    }
}
