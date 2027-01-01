package com.shiver.mmceu.recipe;

import static com.shiver.mmceu.recipe.ParallelRecipeSolver.*;

import com.shiver.mmceu.api.machine.ExecutionPreview;
import com.shiver.mmceu.api.machine.MachineHandle;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.recipe.ResultChance;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.CycleResource;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.EnergyResourceType;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.TickCost;
import com.shiver.mmceu.recipe.ParallelRecipeSolver.Match;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

@SuppressWarnings({"rawtypes", "unchecked"})
public final class RecipeExecution {
    public CompiledRecipe recipe;
    private final CompiledRecipe base;
    private final double localTime, localAdd;
    private final double[] localFactors;
    private final CostAdjustments localAdjustments;
    public final int parallel, parallelLimit, group;
    final net.minecraft.util.math.BlockPos providerPos;
    final int providerSlot;
    public long duration;
    private final boolean ignoreOverflow;
    private CostAdjustments adjustments;
    private long triggeredMask;
    private long[] extraMasks;
    private boolean inputsRolled, outputsRolled;
    private double durationMultiplier;
    private double tickEnergy;
    private CycleLedger cycle;
    private final double[] multipliers;
    private Line[] lines;
    private RecipeInventory.Scope initial;
    private AdvancedInputs items;
    private ResultChance inputChance;
    private boolean started, finished;
    private final MachineHandle machine;
    private List<ItemRequirementStack> dynamic;
    private final NBTTagCompound recipeData;

    public NBTTagCompound recipeData() {
        return recipeData == null ? null : recipeData.copy();
    }

    static final class Line {
        final int ordinal;
        final RecipeRequirement requirement;
        final Object scaled;
        final double multiplier;
        Object stack;
        final boolean input;
        final int triggerIndex;
        boolean attempted;

        Line(
                int ordinal,
                RecipeRequirement r,
                boolean input,
                double multiplier,
                double rate,
                int triggerIndex,
                int parallel) {
            this.ordinal = ordinal;
            this.multiplier = multiplier;
            this.triggerIndex = triggerIndex;
            requirement = r;
            this.input = input;
            if (r.perTick && r.stack instanceof EnergyRequirementStack energy && multiplier > 0) {
                long unit = amount(r, multiplier, 1);
                scaled = energy.withAmount((long) (unit * (double) (r.fixedAmount ? 1 : parallel) * rate));
            } else {
                scaled = scaled(r, multiplier, rate);
            }
            stack = r.chance == 0 ? null : scaled;
        }

        void roll(ResultChance source, MachineHandle machine) {
            float chance = requirement.chance;
            boolean hit = chance > 0
                    && (source != null
                            ? source.canWork(chance)
                            : chance >= 1 || ThreadLocalRandom.current().nextFloat() < chance);
            stack = hit ? scaled : null;
            if (!input && stack != null && requirement.advanced()) {
                stack = ItemProducts.output(requirement, multiplier, machine, true);
            }
        }
    }

    RecipeExecution(Match match) {
        this(match, false);
    }

    RecipeExecution(Match match, boolean probe) {
        machine = match.query.machine;
        recipeData = probe ? null : match.recipeData();
        recipe = match.recipe;
        base = match.check == null ? recipe : match.check.base;
        localTime = match.check == null ? 1 : match.check.time;
        localAdd = match.check == null ? 0 : match.check.durationAdd;
        localAdjustments = match.check == null ? null : match.check.localAdjustments;
        adjustments = match.check == null ? null : match.check.adjustments;
        parallel = match.parallel;
        parallelLimit = match.parallelLimit;
        duration = match.duration;
        durationMultiplier = match.durationMultiplier;
        tickEnergy = match.query.modifiers.tickEnergy;
        group = match.group;
        var ref = match.query.inventory.ref(group);
        providerPos = ref == null ? null : ref.provider.providerPosition();
        providerSlot = ref == null ? -1 : ref.slot;
        initial = match.scope;
        items = match.check == null ? null : match.check.items;
        ignoreOverflow = match.query.ignoreOverflow;
        multipliers = new double[this.recipe.inputCount() + this.recipe.outputCount()];
        localFactors = match.check == null ? null : new double[multipliers.length];
        for (int i = 0; i < multipliers.length; i++) {
            if (localFactors != null) {
                localFactors[i] = match.check.factor(bucket(i).ordinal, i < recipe.inputCount());
            }
            multipliers[i] = factor(match.query.modifiers, match.check, bucket(i).ordinal, i < recipe.inputCount());
        }
        lines = compile();
    }

    RecipeExecution(CompiledRecipe recipe, int parallel, NBTTagCompound data, ResourceTypeRegistry types) {
        this(recipe, parallel, data, types, null);
    }

    RecipeExecution(
            CompiledRecipe recipe,
            int parallel,
            NBTTagCompound data,
            ResourceTypeRegistry types,
            MachineHandle machine) {
        this.machine = machine;
        NBTTagList saved = data.getTagList("DynamicOutputs", 10);
        if (!saved.isEmpty() || !recipe.callbacks.dynamicOutputs.isEmpty()) {
            dynamic = new ArrayList<>();
            for (int i = 0; i < saved.tagCount(); i++) {
                dynamic.add(ItemProducts.read(saved.getCompoundTagAt(i)));
            }
        }
        recipeData =
                data.hasKey("ScriptData") ? data.getCompoundTag("ScriptData").copy() : recipe.initialData();
        base = recipe;
        localTime = data.hasKey("LocalTime") ? data.getDouble("LocalTime") : 1;
        localAdd = data.getDouble("LocalAdd");
        localAdjustments = data.hasKey("LocalAdjustments")
                ? CostAdjustments.read(data.getCompoundTag("LocalAdjustments"), types)
                : null;
        adjustments =
                data.hasKey("Adjustments") ? CostAdjustments.read(data.getCompoundTag("Adjustments"), types) : null;
        this.recipe = adjustments == null ? recipe : adjustments.apply(recipe);
        this.parallel = parallel;
        parallelLimit = data.hasKey("ParallelLimit") ? data.getInteger("ParallelLimit") : parallel;
        duration = data.getLong("Duration");
        cycle = CycleLedger.read(data, types);
        tickEnergy = data.getDouble("TickEnergy");
        durationMultiplier = data.hasKey("DurationMultiplier") ? data.getDouble("DurationMultiplier") : 1;
        group = data.getInteger("Group");
        providerPos = data.hasKey("ProviderPos") && data.hasKey("ProviderSlot")
                ? net.minecraft.util.math.BlockPos.fromLong(data.getLong("ProviderPos"))
                : null;
        providerSlot = providerPos == null ? -1 : data.getInteger("ProviderSlot");
        ignoreOverflow = data.getBoolean("Overflow");
        multipliers = new double[this.recipe.inputCount() + this.recipe.outputCount()];
        localFactors = data.hasKey("LocalFactor0") ? new double[multipliers.length] : null;
        for (int i = 0; i < multipliers.length; i++) {
            if (localFactors != null) {
                localFactors[i] = data.getDouble("LocalFactor" + i);
            }
            multipliers[i] = data.getDouble("Multiplier" + i);
        }
        lines = compile();
        triggeredMask = data.getLong("TriggeredMask");
        if (extraMasks != null) {
            for (int i = 0; i < extraMasks.length; i++) {
                extraMasks[i] = data.getLong("TriggerWord" + i);
            }
        }
        byte[] outcomes = data.getByteArray("Rolls");
        if (outcomes.length == lines.length && data.hasKey("Rolls")) {
            for (int i = 0; i < lines.length; i++) {
                if ((outcomes[i] & 1) == 0) {
                    lines[i].stack = null;
                }
                lines[i].attempted = (outcomes[i] & 2) != 0;
                if (!lines[i].input && lines[i].requirement.advanced() && data.hasKey("Product" + i)) {
                    lines[i].stack = ItemProducts.read(data.getCompoundTag("Product" + i));
                }
            }
            outputsRolled = data.getBoolean("OutputsRolled");
        }
        started = inputsRolled = true;
    }

    boolean compatible(CompiledRecipe next) {
        if (next != null && adjustments != null) {
            next = adjustments.apply(next);
        }
        if (next == null
                || next.maxParallel < parallel
                || recipe.requiredModeMask != next.requiredModeMask
                || !recipe.modeSelections.equals(next.modeSelections)
                || recipe.callbacks.dynamicOutputs.size() != next.callbacks.dynamicOutputs.size()
                || recipe.factoryTick != next.factoryTick
                || !recipe.threadName.equals(next.threadName)
                || !recipe.commands.equals(next.commands)
                || recipe.inputCount() != next.inputCount()
                || recipe.outputCount() != next.outputCount()) {
            return false;
        }
        for (int i = 0; i < multipliers.length; i++) {
            CompiledRecipe.Bucket a = bucket(i);
            CompiledRecipe.Bucket b = i < next.inputCount() ? next.input(i) : next.output(i - next.inputCount());
            if (a.type != b.type || a.ordinal != b.ordinal || a.size() != b.size()) {
                return false;
            }
            for (int j = 0; j < a.size(); j++) {
                RecipeRequirement x = a.get(j), y = b.get(j);
                if (x.amountAdd != y.amountAdd
                        || x.fixedAmount != y.fixedAmount
                        || x.perTick != y.perTick
                        || x.chance != y.chance
                        || x.triggerTime != y.triggerTime
                        || x.triggerRepeatable != y.triggerRepeatable
                        || x.ignoreOutputCheck != y.ignoreOutputCheck
                        || !x.selectorTag.equals(y.selectorTag)
                        || x.zeroable != y.zeroable
                        || x.indexable != y.indexable
                        || !sameStack(x, y)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean sameStack(RecipeRequirement a, RecipeRequirement b) {
        if (a.stack == b.stack) {
            return true;
        }
        if (a.stack instanceof ItemRequirementStack x
                && b.stack instanceof ItemRequirementStack y
                && !sameOptions(x, y)) {
            return false;
        }
        io.netty.buffer.ByteBuf left = io.netty.buffer.Unpooled.buffer();
        io.netty.buffer.ByteBuf right = io.netty.buffer.Unpooled.buffer();
        try {
            a.type.writeStack(left, a.stack);
            b.type.writeStack(right, b.stack);
            return left.equals(right);
        } catch (RuntimeException failure) {
            java.util.logging.Logger.getLogger(RecipeExecution.class.getName())
                    .log(java.util.logging.Level.WARNING, "Cannot compare reload costs for " + a.type.id(), failure);
            return false;
        } finally {
            left.release();
            right.release();
        }
    }

    private static boolean sameOptions(ItemRequirementStack a, ItemRequirementStack b) {
        if (a.spec != b.spec && (a.spec == null || !a.spec.compatible(b.spec))) {
            return false;
        }
        if (a.alternatives().size() != b.alternatives().size()) {
            return false;
        }
        for (int i = 0; i < a.alternatives().size(); i++) {
            if (!sameOptions(a.alternatives().get(i), b.alternatives().get(i))) {
                return false;
            }
        }
        return true;
    }

    void save(NBTTagCompound data) {
        if (recipeData != null) {
            data.setTag("ScriptData", recipeData.copy());
        }
        if (dynamic != null) {
            NBTTagList saved = new NBTTagList();
            for (ItemRequirementStack stack : dynamic) {
                saved.appendTag(ItemProducts.write(stack));
            }
            data.setTag("DynamicOutputs", saved);
        }
        data.setDouble("LocalTime", localTime);
        data.setDouble("LocalAdd", localAdd);
        if (localFactors != null) {
            for (int i = 0; i < localFactors.length; i++) {
                data.setDouble("LocalFactor" + i, localFactors[i]);
            }
        }
        if (localAdjustments != null) {
            data.setTag("LocalAdjustments", localAdjustments.save());
        }
        if (adjustments != null) {
            data.setTag("Adjustments", adjustments.save());
        }
        data.setInteger("ParallelLimit", parallelLimit);
        if (cycle != null) cycle.save(data);
        data.setDouble("TickEnergy", tickEnergy);
        data.setDouble("DurationMultiplier", durationMultiplier);
        data.setInteger("Group", group);
        if (providerPos != null) {
            data.setLong("ProviderPos", providerPos.toLong());
            data.setInteger("ProviderSlot", providerSlot);
        }
        data.setBoolean("Overflow", ignoreOverflow);
        data.setLong("TriggeredMask", triggeredMask);
        if (extraMasks != null) {
            for (int i = 0; i < extraMasks.length; i++) {
                data.setLong("TriggerWord" + i, extraMasks[i]);
            }
        }
        byte[] outcomes = new byte[lines.length];
        for (int i = 0; i < lines.length; i++) {
            Line line = lines[i];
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
        data.setBoolean("OutputsRolled", outputsRolled);
        for (int i = 0; i < multipliers.length; i++) {
            data.setDouble("Multiplier" + i, multipliers[i]);
        }
    }

    private CompiledRecipe.Bucket bucket(int i) {
        return i < recipe.inputCount() ? recipe.input(i) : recipe.output(i - recipe.inputCount());
    }

    long recalculate(
            com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers modifiers, ResourceTypeRegistry types) {
        duration = Math.max(
                1,
                Math.round((base.durationTicks + localAdd + modifiers.durationAdd) * modifiers.duration * localTime));
        durationMultiplier = durationMultiplier(base, duration);
        tickEnergy = modifiers.tickEnergy;
        adjustments = CostAdjustments.combine(localAdjustments, modifiers, types);
        recipe = adjustments == null ? base : adjustments.apply(base);
        for (int i = 0; i < multipliers.length; i++) {
            double current =
                    i < recipe.inputCount() ? modifiers.input(bucket(i).ordinal) : modifiers.output(bucket(i).ordinal);
            multipliers[i] = current * (localFactors == null ? 1 : localFactors[i]);
        }
        Line[] previous = lines;
        lines = compile();
        for (int i = 0; i < lines.length; i++) {
            Line old = previous[i], line = lines[i];
            line.attempted = old.attempted;
            if (old.attempted && (old.stack == null || !old.input && old.requirement.advanced())) {
                line.stack = old.stack;
            }
        }
        return duration;
    }

    private Line[] compile() {
        int count = 0;
        for (int i = 0; i < multipliers.length; i++) {
            count += bucket(i).size();
        }
        Line[] result = new Line[count];
        int k = 0, triggers = 0;
        for (int i = 0; i < multipliers.length; i++) {
            CompiledRecipe.Bucket b = bucket(i);
            for (int j = 0; j < b.size(); j++) {
                RecipeRequirement r = b.get(j);
                result[k++] = new Line(
                        b.ordinal,
                        r,
                        i < recipe.inputCount(),
                        ParallelRecipeSolver.tickFactor(r, multipliers[i], i < recipe.inputCount() ? tickEnergy : 1),
                        durationMultiplier,
                        r.isTriggered() ? triggers++ : -1,
                        parallel);
            }
        }
        if (triggers > 64 && extraMasks == null) {
            extraMasks = new long[(triggers - 1) >>> 6];
        }
        return result;
    }

    private void rollBatch(boolean input, ResultChance source) {
        for (Line line : lines) {
            RecipeRequirement r = line.requirement;
            if (line.input == input && !r.perTick && !r.isTriggered()) {
                line.roll(source, machine);
                line.attempted = true;
            }
        }
    }

    public boolean start() {
        return start(null);
    }

    public boolean start(ResultChance source) {
        if (started || initial == null) {
            return false;
        }
        boolean recycle = ParallelRecipeSolver.mayRecycle(recipe, initial);
        if (!recycle && !ignoreOverflow && transact(initial, false, false, true) != BlockingReason.NONE) {
            return false;
        }
        if (!inputsRolled) {
            if (items != null) {
                inputChance = source;
            }
            rollBatch(true, source);
            inputsRolled = true;
        }
        if (recycle && !ignoreOverflow && !fitsCycle()) return false;
        if (transact(initial, true, false, false) != BlockingReason.NONE) {
            return false;
        }
        started = true;
        initial = null;
        items = null;
        inputChance = null;
        return true;
    }

    boolean fitsCycle() {
        // A pipe can replenish the inventory between startup and the first tick. Keep both
        // snapshots independent, but spend their refund credits only once across all outputs.
        TransactionLog startup = new TransactionLog();
        TransactionLog ticking = null;
        try {
            if (reserveInputs(initial, false, startup, true) != BlockingReason.NONE) return false;
            CycleLedger batch = new CycleLedger(null);
            CycleLedger tick = null;
            for (Line line : lines) {
                if (line.input
                        && line.requirement.perTick
                        && !line.requirement.isTriggered()
                        && line.requirement.type instanceof CycleResource) {
                    ticking = new TransactionLog();
                    if (reserveInputs(initial, true, ticking, true) != BlockingReason.NONE) return false;
                    tick = new CycleLedger(null);
                    break;
                }
            }
            for (Line line : lines) {
                RecipeRequirement r = line.requirement;
                if (line.input || line.stack == null || r.ignoreOutputCheck || r.isTriggered()) continue;
                List handlers = initial.handlers(line.ordinal, false, r.selectorTag);
                int count = r.fixedAmount ? 1 : parallel;
                if (r.type instanceof CycleResource) {
                    RecipeStack stack = (RecipeStack) line.stack;
                    long amount = ResourceAmounts.required(stack.amount(), count);
                    if (amount < 0) return false;
                    long left = batch.route(initial, line.ordinal, r.selectorTag, stack, amount, startup);
                    if (left > 0 && tick != null)
                        left = tick.route(initial, line.ordinal, r.selectorTag, stack, left, ticking);
                    if (left > 0 && !r.type.reserveOutput(stack.withAmount(left), 1, handlers, startup)) return false;
                } else {
                    Object product = r.perTick && line.stack instanceof EnergyRequirementStack
                            ? scaled(r, line.multiplier, 1)
                            : line.stack;
                    if (!r.type.reserveOutput(product, count, handlers, startup)) return false;
                }
            }
            return true;
        } catch (TransactionLog.TransferRejected rejected) {
            return false;
        } finally {
            startup.clear();
            if (ticking != null) ticking.clear();
        }
    }

    public void prepareDynamicOutputs() {
        if (!started || finished || dynamic != null || recipe.callbacks.dynamicOutputs.isEmpty()) {
            return;
        }
        dynamic = new ArrayList<>();
        for (var provider : recipe.callbacks.dynamicOutputs) {
            try {
                List<ItemStack> products = provider.produce(machine);
                if (products == null) {
                    continue;
                }
                for (ItemStack stack : products) {
                    if (stack != null && !stack.isEmpty()) {
                        dynamic.add(ItemProducts.concrete(stack));
                    }
                }
            } catch (RuntimeException failure) {
                java.util.logging.Logger.getLogger(RecipeExecution.class.getName())
                        .log(
                                java.util.logging.Level.WARNING,
                                "Cannot create dynamic outputs for " + recipe.id,
                                failure);
            }
        }
    }

    private long total(long amount, RecipeRequirement line) {
        long result = ResourceAmounts.required(amount, line.fixedAmount ? 1 : parallel);
        return result < 0 ? Long.MAX_VALUE : result;
    }

    public long energyPerTick(boolean input) {
        long sum = 0;
        for (Line line : lines) {
            RecipeRequirement r = line.requirement;
            if (line.input == input
                    && r.perTick
                    && !r.isTriggered()
                    && r.chance > 0
                    && line.scaled instanceof EnergyRequirementStack energy) {
                sum = ResourceAmounts.add(sum, energy.amount());
            }
        }
        return sum;
    }

    public List<ExecutionPreview> outputPreview() {
        List<ExecutionPreview> result = new ArrayList<>();
        for (Line line : lines) {
            RecipeRequirement r = line.requirement;
            if (line.input || r.chance == 0 || r.isTriggered() && !due(line, triggerTick(r))) {
                continue;
            }
            Object product = line.attempted && !r.perTick ? line.stack : line.scaled;
            if (!(product instanceof RecipeStack<?> stack)
                    || stack instanceof EnergyRequirementStack
                    || stack.amount() == 0) {
                continue;
            }
            long min = stack.amount();
            if (!line.attempted && stack instanceof ItemRequirementStack item && item.advanced()) {
                min = ItemProducts.amount(item.minAmount(), r.amountAdd, line.multiplier);
            }
            result.add(new ExecutionPreview(stack, total(min, r), total(stack.amount(), r), r.perTick));
        }
        if (dynamic != null) {
            for (ItemRequirementStack stack : dynamic) {
                result.add(new ExecutionPreview(stack, stack.amount(), stack.amount(), false));
            }
        }
        return Collections.unmodifiableList(result);
    }

    public List<ItemStack> dynamicOutputs() {
        if (dynamic == null) {
            return Collections.emptyList();
        }
        List<ItemStack> result = new ArrayList<>(dynamic.size());
        for (ItemRequirementStack stack : dynamic) {
            result.add(stack.output(Math.toIntExact(stack.amount())));
        }
        return Collections.unmodifiableList(result);
    }

    private void deliverDynamic(RecipeInventory.Scope scope) {
        int ordinal = scope.registry.ordinalOf(BuiltinResources.ITEM);
        if (ordinal < 0) {
            return;
        }
        String selector = null;
        for (Line line : lines) {
            if (!line.input && line.ordinal == ordinal) {
                selector = line.requirement.selectorTag;
                break;
            }
        }
        if (selector == null) return;
        List handlers = scope.handlers(ordinal, false, selector);
        for (ItemRequirementStack stack : dynamic) {
            TransactionLog tx = new TransactionLog();
            CycleLedger trial = CycleLedger.begin(scope, cycle);
            try {
                long left = trial == null
                        ? stack.amount()
                        : trial.route(scope, ordinal, selector, stack, stack.amount(), tx);
                if (left > 0) BuiltinResources.ITEM.insertAvailable(stack.withAmount(left), handlers, tx);
                cycle = CycleLedger.commit(scope, tx, trial, cycle);
            } finally {
                tx.clear();
            }
        }
    }

    boolean outputsRolled() {
        return outputsRolled;
    }

    public boolean finish(RecipeInventory inventory) {
        return finish(inventory, null);
    }

    public boolean finish(RecipeInventory inventory, ResultChance source) {
        if (!started || finished) {
            return false;
        }
        if (!outputsRolled) {
            rollBatch(false, source);
            outputsRolled = true;
        }
        RecipeInventory.Scope scope = inventory.resume(group, providerPos, providerSlot);
        if (scope == null || transact(scope, false, false, false) != BlockingReason.NONE) {
            return false;
        }
        if (dynamic != null) {
            deliverDynamic(scope);
        }
        finished = true;
        return true;
    }

    private long triggerTick(RecipeRequirement r) {
        return Math.max(1, Math.min(duration, Math.round(r.triggerTime * ((double) duration / recipe.durationTicks))));
    }

    private boolean due(Line line, long tick) {
        int index = line.triggerIndex;
        if (index < 0 || tick != triggerTick(line.requirement)) {
            return false;
        }
        long word = index < 64 ? triggeredMask : extraMasks[(index >>> 6) - 1];
        return (word & (1L << index)) == 0;
    }

    private void mark(int index, boolean value) {
        long bit = 1L << index;
        if (index < 64) {
            triggeredMask = value ? triggeredMask | bit : triggeredMask & ~bit;
        } else if (value) {
            extraMasks[(index >>> 6) - 1] |= bit;
        } else {
            extraMasks[(index >>> 6) - 1] &= ~bit;
        }
    }

    void progressChanged(long elapsed, long total) {
        duration = total;
        if (!recipe.hasTriggerRequirement) {
            return;
        }
        for (Line line : lines) {
            if (line.requirement.triggerRepeatable && elapsed < triggerTick(line.requirement)) {
                mark(line.triggerIndex, false);
            }
        }
    }

    public BlockingReason executeTriggers(RecipeInventory inventory, long elapsedTick) {
        if (!recipe.hasTriggerRequirement || elapsedTick <= 0) {
            return BlockingReason.NONE;
        }
        boolean hasDue = false;
        for (Line line : lines) {
            if (due(line, elapsedTick)) {
                hasDue = true;
                break;
            }
        }
        if (!hasDue) {
            return BlockingReason.NONE;
        }
        RecipeInventory.Scope scope = inventory.resume(group, providerPos, providerSlot);
        if (scope == null) {
            return BlockingReason.MISSING_INPUT;
        }
        TransactionLog tx = new TransactionLog();
        CycleLedger trial = CycleLedger.begin(scope, cycle);
        try {
            for (Line line : lines) {
                RecipeRequirement r = line.requirement;
                if (!due(line, elapsedTick)) {
                    continue;
                }
                if (r.triggerRepeatable || !line.attempted) {
                    line.roll(null, machine);
                }
                line.attempted = true;
                if (line.stack == null) {
                    continue;
                }
                if (line.input && r.advanced()) {
                    if (!AdvancedInputs.trigger(recipe, scope, machine, line, parallel, tx)) {
                        return failure(line);
                    }
                    continue;
                }
                ResourceType type = r.type;
                List handlers = scope.handlers(line.ordinal, line.input, r.selectorTag);
                int count = r.fixedAmount || r.perTick && line.stack instanceof EnergyRequirementStack ? 1 : parallel;
                if (!line.input && trial != null && r.type instanceof CycleResource) {
                    if (!routeProduct(scope, trial, line, count, handlers, tx, false)) return failure(line);
                    continue;
                }
                boolean skipCheck = !line.input && (ignoreOverflow || r.ignoreOutputCheck);
                if (skipCheck) {
                    if (line.stack instanceof ItemRequirementStack item) {
                        BuiltinResources.ITEM.insertAvailable(item.withAmount(total(item.amount(), r)), handlers, tx);
                        continue;
                    }
                    count = type.computeMaxOutputParallel(line.stack, count, handlers);
                }
                if (count == 0) {
                    continue;
                }
                boolean accepted = line.input
                        ? type.reserveInput(line.stack, count, handlers, tx)
                        : type.reserveOutput(line.stack, count, handlers, tx);
                if (!accepted && !skipCheck) {
                    return failure(line);
                }
            }
            cycle = CycleLedger.commit(scope, tx, trial, cycle);
            for (Line line : lines) {
                if (due(line, elapsedTick)) {
                    mark(line.triggerIndex, true);
                }
            }
            return BlockingReason.NONE;
        } catch (TransactionLog.TransferRejected rejected) {
            return BlockingReason.MISSING_INPUT;
        } finally {
            tx.clear();
        }
    }

    private static BlockingReason failure(Line line) {
        if (!line.input) {
            return BlockingReason.OUTPUT_FULL;
        }
        return line.stack instanceof EnergyRequirementStack
                ? BlockingReason.ENERGY_INSUFFICIENT
                : BlockingReason.MISSING_INPUT;
    }

    private boolean routeProduct(
            RecipeInventory.Scope scope,
            CycleLedger trial,
            Line line,
            int count,
            List handlers,
            TransactionLog tx,
            boolean probe) {
        RecipeRequirement r = line.requirement;
        boolean discard = ignoreOverflow || r.ignoreOutputCheck;
        if (probe && discard) return true;
        RecipeStack stack = (RecipeStack) line.stack;
        long total = ResourceAmounts.required(stack.amount(), count);
        if (total < 0) return false;
        long left = trial.route(scope, line.ordinal, r.selectorTag, stack, total, tx);
        if (left == 0) return true;
        if (discard) {
            ((com.shiver.mmceu.hatch.resource.BaseResourceType) r.type)
                    .insertPartial(stack.withAmount(left), handlers, tx);
            return true;
        }
        return r.type.reserveOutput(stack.withAmount(left), 1, handlers, tx);
    }

    private BlockingReason reserveInputs(RecipeInventory.Scope scope, boolean tick, TransactionLog tx, boolean probe) {
        int offset = 0;
        for (int i = 0; i < recipe.inputCount(); i++) {
            CompiledRecipe.Bucket b = recipe.input(i);
            int start = offset;
            offset += b.size();
            if (multipliers[i] <= 0 || probe && tick && !(b.type instanceof CycleResource)) continue;
            AdvancedInputs allocation = items;
            if (tick && !probe && recipe.hasAdvancedInputs && b.type == BuiltinResources.ITEM)
                allocation = AdvancedInputs.forTick(b, i, scope, machine, multipliers[i]);
            if (allocation != null && allocation.bucketIndex == i) {
                if (!allocation.fits(b, multipliers[i], parallel, tx, lines, start, inputChance, true, tick))
                    return BlockingReason.MISSING_INPUT;
            } else if (ItemAllocation.required(b)) {
                if (tick && !probe) scope.refresh();
                if (!ItemAllocation.current().reserve(b, scope, multipliers[i], parallel, lines, start, tick, tx))
                    return BlockingReason.MISSING_INPUT;
            } else {
                for (int k = start; k < offset; k++) {
                    Line line = lines[k];
                    RecipeRequirement r = line.requirement;
                    if (r.isTriggered() || line.stack == null || r.perTick != tick) continue;
                    List handlers = scope.handlers(line.ordinal, true, r.selectorTag);
                    int count = r.fixedAmount || tick && line.stack instanceof EnergyRequirementStack ? 1 : parallel;
                    if (!r.type.reserveInput(line.stack, count, handlers, tx)) return failure(line);
                }
            }
        }
        return BlockingReason.NONE;
    }

    private BlockingReason transact(RecipeInventory.Scope scope, boolean input, boolean tick, boolean probe) {
        TransactionLog tx = new TransactionLog();
        CycleLedger trial = CycleLedger.begin(scope, cycle);
        try {
            if (tick) {
                for (Line line : lines) {
                    if (line.requirement.perTick && !line.requirement.isTriggered()) {
                        line.roll(null, machine);
                    }
                }
            }
            if (input) {
                BlockingReason reason = reserveInputs(scope, tick, tx, false);
                if (reason != BlockingReason.NONE) return reason;
            }
            for (Line line : lines) {
                RecipeRequirement r = line.requirement;
                if (line.input
                        || r.isTriggered()
                        || line.stack == null
                        || (!probe && (tick != r.perTick || input && !tick))) continue;
                ResourceType type = r.type;
                List handlers = scope.handlers(line.ordinal, false, r.selectorTag);
                int count = r.fixedAmount || r.perTick && line.stack instanceof EnergyRequirementStack ? 1 : parallel;
                if (trial != null && r.type instanceof CycleResource) {
                    if (!routeProduct(scope, trial, line, count, handlers, tx, probe)) return failure(line);
                    continue;
                }
                if (ignoreOverflow || r.ignoreOutputCheck) {
                    if (probe) {
                        continue;
                    }
                    if (line.stack instanceof ItemRequirementStack item) {
                        BuiltinResources.ITEM.insertAvailable(item.withAmount(total(item.amount(), r)), handlers, tx);
                        continue;
                    }
                    count = type.computeMaxOutputParallel(line.stack, count, handlers);
                }
                if (count == 0) {
                    continue;
                }
                Object requested = probe && r.perTick && line.stack instanceof EnergyRequirementStack
                        ? scaled(r, line.multiplier, 1)
                        : line.stack;
                if (probe && r.perTick && requested instanceof EnergyRequirementStack)
                    count = r.fixedAmount ? 1 : parallel;
                boolean accepted = type.reserveOutput(requested, count, handlers, tx);
                if (!accepted && !ignoreOverflow && !r.ignoreOutputCheck) {
                    return failure(line);
                }
            }
            if (!probe) {
                cycle = CycleLedger.commit(scope, tx, trial, cycle);
            }
            return BlockingReason.NONE;
        } catch (TransactionLog.TransferRejected rejected) {
            return input ? BlockingReason.MISSING_INPUT : BlockingReason.OUTPUT_FULL;
        } finally {
            tx.clear();
        }
    }

    TickCost bind(RecipeInventory inventory) {
        RecipeInventory.Scope scope = initial != null ? initial : inventory.resume(group, providerPos, providerSlot);
        if (scope == null) {
            return null;
        }
        LongEnergyStorage energy = null;
        FlatFluidStorage fluid = null;
        long fe = 0;
        int tank = 0;
        FluidStack cost = null;
        for (Line line : lines) {
            if (!line.requirement.perTick || line.requirement.isTriggered()) {
                continue;
            }
            if (!scope.cycles.isEmpty() && line.requirement.type instanceof CycleResource)
                return transactionalTick(scope);
            if (line.requirement.chance > 0 && line.requirement.chance < 1) {
                return transactionalTick(scope);
            }
            if (line.stack == null) {
                continue;
            }
            if (line.stack instanceof EnergyRequirementStack tickEnergy && tickEnergy.amount() == 0) {
                continue;
            }
            List<Object> handlers = scope.handlers(line.ordinal, line.input, line.requirement.selectorTag);
            if (!line.input || handlers.size() != 1) {
                return bindEnergyOrTransaction(scope, line, handlers);
            }
            Object handler = handlers.get(0);
            if (handler instanceof LongEnergyStorage
                    && line.stack instanceof EnergyRequirementStack
                    && energy == null) {
                energy = (LongEnergyStorage) handler;
                fe = ((EnergyRequirementStack) line.stack).amount();
                if (fe < 0) {
                    return null;
                }
            } else if (handler instanceof FlatFluidStorage
                    && line.stack instanceof FluidRequirementStack
                    && fluid == null) {
                fluid = (FlatFluidStorage) handler;
                FluidRequirementStack stack = (FluidRequirementStack) line.stack;
                NBTTagCompound tag = stack.tag();
                if (tag != null && !tag.isEmpty()) {
                    return transactionalTick(scope);
                }
                long volume = ResourceAmounts.required(stack.amount(), line.requirement.fixedAmount ? 1 : parallel);
                if (volume == 0) {
                    continue;
                }
                if (volume < 0 || volume > Integer.MAX_VALUE || fluid.getTankCount() != 1) {
                    return transactionalTick(scope);
                }
                cost = new FluidStack(stack.fluid(), (int) volume, tag);
            } else {
                return transactionalTick(scope);
            }
        }
        return new TickCost(energy, fe, fluid, tank, cost);
    }

    private TickCost bindEnergyOrTransaction(RecipeInventory.Scope scope, Line line, List<Object> handlers) {
        if (line.requirement.type != BuiltinResources.ENERGY
                || !(line.stack instanceof EnergyRequirementStack energy)
                || energy.amount() <= 0
                || (!line.input && (ignoreOverflow || line.requirement.ignoreOutputCheck))) {
            return transactionalTick(scope);
        }
        for (Line other : lines) {
            if (other != line && other.requirement.perTick && !other.requirement.isTriggered()) {
                return transactionalTick(scope);
            }
        }
        var transfer = EnergyResourceType.bindNativeTick(handlers, !line.input, energy.amount());
        if (transfer == null) return transactionalTick(scope);
        return new TickCost(null, 0, null, 0, null) {
            @Override
            public BlockingReason debit() {
                try {
                    return transfer.getAsBoolean() ? BlockingReason.NONE : failure(line);
                } catch (TransactionLog.TransferRejected rejected) {
                    return BlockingReason.MISSING_INPUT;
                }
            }
        };
    }

    private TickCost transactionalTick(RecipeInventory.Scope scope) {
        return new TickCost(null, 0, null, 0, null) {
            @Override
            public BlockingReason debit() {
                return transact(scope, true, true, false);
            }
        };
    }
}
