package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.machine.MachineHandle;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;

final class RecipeExecutionCodec {
    private RecipeExecutionCodec() {}

    static final class State {
        final MachineHandle machine;
        final List<ItemRequirementStack> dynamic;
        final NBTTagCompound recipeData;
        final CompiledRecipe base;
        final double localTime, localAdd;
        final CostAdjustments localAdjustments, adjustments;
        final CompiledRecipe recipe;
        final int parallel, parallelLimit, group, providerSlot;
        final BlockPos providerPos;
        final long duration;
        final CycleLedger cycle;
        final double tickEnergy, durationMultiplier;
        final boolean ignoreOverflow;
        final double[] multipliers, localFactors;

        State(
                MachineHandle machine,
                List<ItemRequirementStack> dynamic,
                NBTTagCompound recipeData,
                CompiledRecipe base,
                double localTime,
                double localAdd,
                CostAdjustments localAdjustments,
                CostAdjustments adjustments,
                CompiledRecipe recipe,
                int parallel,
                int parallelLimit,
                long duration,
                CycleLedger cycle,
                double tickEnergy,
                double durationMultiplier,
                int group,
                BlockPos providerPos,
                int providerSlot,
                boolean ignoreOverflow,
                double[] multipliers,
                double[] localFactors) {
            this.machine = machine;
            this.dynamic = dynamic;
            this.recipeData = recipeData;
            this.base = base;
            this.localTime = localTime;
            this.localAdd = localAdd;
            this.localAdjustments = localAdjustments;
            this.adjustments = adjustments;
            this.recipe = recipe;
            this.parallel = parallel;
            this.parallelLimit = parallelLimit;
            this.duration = duration;
            this.cycle = cycle;
            this.tickEnergy = tickEnergy;
            this.durationMultiplier = durationMultiplier;
            this.group = group;
            this.providerPos = providerPos;
            this.providerSlot = providerSlot;
            this.ignoreOverflow = ignoreOverflow;
            this.multipliers = multipliers;
            this.localFactors = localFactors;
        }
    }

    static State decode(
            CompiledRecipe recipe,
            int parallel,
            NBTTagCompound data,
            ResourceTypeRegistry types,
            MachineHandle machine) {
        NBTTagList saved = data.getTagList("DynamicOutputs", 10);
        List<ItemRequirementStack> dynamic = null;
        if (!saved.isEmpty() || !recipe.callbacks.dynamicOutputs.isEmpty()) {
            dynamic = new ArrayList<>();
            for (int i = 0; i < saved.tagCount(); i++) {
                dynamic.add(ItemProducts.read(saved.getCompoundTagAt(i)));
            }
        }
        NBTTagCompound recipeData =
                data.hasKey("ScriptData") ? data.getCompoundTag("ScriptData").copy() : recipe.initialData();
        double localTime = data.hasKey("LocalTime") ? data.getDouble("LocalTime") : 1;
        double localAdd = data.getDouble("LocalAdd");
        CostAdjustments localAdjustments = data.hasKey("LocalAdjustments")
                ? CostAdjustments.read(data.getCompoundTag("LocalAdjustments"), types)
                : null;
        CostAdjustments adjustments =
                data.hasKey("Adjustments") ? CostAdjustments.read(data.getCompoundTag("Adjustments"), types) : null;
        CompiledRecipe effective = adjustments == null ? recipe : adjustments.apply(recipe);
        int parallelLimit = data.hasKey("ParallelLimit") ? data.getInteger("ParallelLimit") : parallel;
        long duration = data.getLong("Duration");
        CycleLedger cycle = CycleLedger.read(data, types);
        double tickEnergy = data.getDouble("TickEnergy");
        double durationMultiplier = data.hasKey("DurationMultiplier") ? data.getDouble("DurationMultiplier") : 1;
        int group = data.getInteger("Group");
        BlockPos providerPos = data.hasKey("ProviderPos") && data.hasKey("ProviderSlot")
                ? BlockPos.fromLong(data.getLong("ProviderPos"))
                : null;
        int providerSlot = providerPos == null ? -1 : data.getInteger("ProviderSlot");
        boolean ignoreOverflow = data.getBoolean("Overflow");
        double[] multipliers = new double[effective.inputCount() + effective.outputCount()];
        double[] localFactors = data.hasKey("LocalFactor0") ? new double[multipliers.length] : null;
        for (int i = 0; i < multipliers.length; i++) {
            if (localFactors != null) {
                localFactors[i] = data.getDouble("LocalFactor" + i);
            }
            multipliers[i] = data.getDouble("Multiplier" + i);
        }
        return new State(
                machine,
                dynamic,
                recipeData,
                recipe,
                localTime,
                localAdd,
                localAdjustments,
                adjustments,
                effective,
                parallel,
                parallelLimit,
                duration,
                cycle,
                tickEnergy,
                durationMultiplier,
                group,
                providerPos,
                providerSlot,
                ignoreOverflow,
                multipliers,
                localFactors);
    }

    static void restoreProgress(RecipeExecution execution, NBTTagCompound data) {
        execution.triggeredMask = data.getLong("TriggeredMask");
        if (execution.extraMasks != null) {
            for (int i = 0; i < execution.extraMasks.length; i++) {
                execution.extraMasks[i] = data.getLong("TriggerWord" + i);
            }
        }
        byte[] outcomes = data.getByteArray("Rolls");
        if (outcomes.length == execution.lines.length && data.hasKey("Rolls")) {
            for (int i = 0; i < execution.lines.length; i++) {
                if ((outcomes[i] & 1) == 0) {
                    execution.lines[i].stack = null;
                }
                execution.lines[i].attempted = (outcomes[i] & 2) != 0;
                if (!execution.lines[i].input
                        && execution.lines[i].requirement.advanced()
                        && data.hasKey("Product" + i)) {
                    execution.lines[i].stack = ItemProducts.read(data.getCompoundTag("Product" + i));
                }
            }
            execution.outputsRolled = data.getBoolean("OutputsRolled");
        }
    }

    static void save(RecipeExecution execution, NBTTagCompound data) {
        if (execution.recipeData != null) {
            data.setTag("ScriptData", execution.recipeData.copy());
        }
        if (execution.dynamic != null) {
            NBTTagList saved = new NBTTagList();
            for (ItemRequirementStack stack : execution.dynamic) {
                saved.appendTag(ItemProducts.write(stack));
            }
            data.setTag("DynamicOutputs", saved);
        }
        data.setDouble("LocalTime", execution.localTime);
        data.setDouble("LocalAdd", execution.localAdd);
        if (execution.localFactors != null) {
            for (int i = 0; i < execution.localFactors.length; i++) {
                data.setDouble("LocalFactor" + i, execution.localFactors[i]);
            }
        }
        if (execution.localAdjustments != null) {
            data.setTag("LocalAdjustments", execution.localAdjustments.save());
        }
        if (execution.adjustments != null) {
            data.setTag("Adjustments", execution.adjustments.save());
        }
        data.setInteger("ParallelLimit", execution.parallelLimit);
        if (execution.cycle != null) {
            execution.cycle.save(data);
        }
        data.setDouble("TickEnergy", execution.tickEnergy);
        data.setDouble("DurationMultiplier", execution.durationMultiplier);
        data.setInteger("Group", execution.group);
        if (execution.providerPos != null) {
            data.setLong("ProviderPos", execution.providerPos.toLong());
            data.setInteger("ProviderSlot", execution.providerSlot);
        }
        data.setBoolean("Overflow", execution.ignoreOverflow);
        data.setLong("TriggeredMask", execution.triggeredMask);
        if (execution.extraMasks != null) {
            for (int i = 0; i < execution.extraMasks.length; i++) {
                data.setLong("TriggerWord" + i, execution.extraMasks[i]);
            }
        }
        byte[] outcomes = new byte[execution.lines.length];
        for (int i = 0; i < execution.lines.length; i++) {
            RecipeExecution.Line line = execution.lines[i];
            if (line.stack != null
                    || line.requirement.perTick && !line.requirement.isTriggered()
                    || line.requirement.triggerRepeatable) {
                outcomes[i] = 1;
            }
            if (line.attempted) {
                outcomes[i] |= 2;
            }
            if (!line.input && line.attempted && line.stack != null && line.requirement.advanced()) {
                data.setTag("Product" + i, ItemProducts.write((ItemRequirementStack) line.stack));
            }
        }
        data.setByteArray("Rolls", outcomes);
        data.setBoolean("OutputsRolled", execution.outputsRolled);
        for (int i = 0; i < execution.multipliers.length; i++) {
            data.setDouble("Multiplier" + i, execution.multipliers[i]);
        }
    }
}
