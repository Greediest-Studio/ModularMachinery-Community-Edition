package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ResultChance;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.TickCost;
import com.shiver.mmceu.recipe.ParallelRecipeSolver.Match;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

import static com.shiver.mmceu.recipe.ParallelRecipeSolver.*;

/** Paid inputs, live tick costs and stable batch outcomes for one execution slot. */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class RecipeExecution {
    public CompiledRecipe recipe;
    private final CompiledRecipe base;
    private final double localTime, localAdd;
    private final double[] localFactors;
    private final CostAdjustments localAdjustments;
    public final int parallel, parallelLimit, group;
    public long duration;
    private final boolean ignoreOverflow;
    private CostAdjustments adjustments;
    private long triggeredMask;
    private long[] extraMasks;
    private boolean inputsRolled, outputsRolled;
    private double durationMultiplier;
    private final double[] multipliers;
    private Line[] lines;
    private RecipeInventory.Scope initial;
    private boolean started, finished;

    static final class Line {
        final int ordinal;
        final RecipeRequirement requirement;
        final Object scaled;
        Object stack;
        final boolean input;
        final int triggerIndex;
        boolean attempted;

        Line(int ordinal, RecipeRequirement r, boolean input, double multiplier, double rate, int triggerIndex) {
            this.ordinal = ordinal;
            this.triggerIndex = triggerIndex;
            requirement = r;
            this.input = input;
            scaled = scaled(r, multiplier, rate);
            stack = r.chance == 0 ? null : scaled;
        }

        void roll(ResultChance source) {
            float chance = requirement.chance;
            boolean hit = source != null ? source.canWork(chance)
                    : chance >= 1 || chance > 0 && ThreadLocalRandom.current().nextFloat() < chance;
            stack = hit ? scaled : null;
        }
    }

    RecipeExecution(Match match) {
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
        group = match.group;
        initial = match.scope;
        ignoreOverflow = match.query.ignoreOverflow;
        multipliers = new double[this.recipe.inputCount() + this.recipe.outputCount()];
        localFactors = match.check == null ? null : new double[multipliers.length];
        for (int i = 0; i < multipliers.length; i++) {
            if (localFactors != null) localFactors[i] = match.check.factor(bucket(i).ordinal, i < recipe.inputCount());
            multipliers[i] = factor(match.query.modifiers, match.check, bucket(i).ordinal, i < recipe.inputCount());
        }
        lines = compile();
    }

    RecipeExecution(CompiledRecipe recipe, int parallel, NBTTagCompound data, ResourceTypeRegistry types) {
        base = recipe;
        localTime = data.hasKey("LocalTime") ? data.getDouble("LocalTime") : 1;
        localAdd = data.getDouble("LocalAdd");
        localAdjustments = data.hasKey("LocalAdjustments") ? CostAdjustments.read(data.getCompoundTag("LocalAdjustments"), types) : null;
        adjustments = data.hasKey("Adjustments") ? CostAdjustments.read(data.getCompoundTag("Adjustments"), types) : null;
        this.recipe = adjustments == null ? recipe : adjustments.apply(recipe);
        this.parallel = parallel;
        parallelLimit = data.hasKey("ParallelLimit") ? data.getInteger("ParallelLimit") : parallel;
        duration = data.getLong("Duration");
        durationMultiplier = data.hasKey("DurationMultiplier") ? data.getDouble("DurationMultiplier") : 1;
        group = data.getInteger("Group");
        ignoreOverflow = data.getBoolean("Overflow");
        multipliers = new double[this.recipe.inputCount() + this.recipe.outputCount()];
        localFactors = data.hasKey("LocalFactor0") ? new double[multipliers.length] : null;
        for (int i = 0; i < multipliers.length; i++) {
            if (localFactors != null) localFactors[i] = data.getDouble("LocalFactor" + i);
            multipliers[i] = data.getDouble("Multiplier" + i);
        }
        lines = compile();
        triggeredMask = data.getLong("TriggeredMask");
        if (extraMasks != null) {
            for (int i = 0; i < extraMasks.length; i++) extraMasks[i] = data.getLong("TriggerWord" + i);
        }
        byte[] outcomes = data.getByteArray("Rolls");
        if (outcomes.length == lines.length && data.hasKey("Rolls")) {
            for (int i = 0; i < lines.length; i++) {
                if ((outcomes[i] & 1) == 0) lines[i].stack = null;
                lines[i].attempted = (outcomes[i] & 2) != 0;
            }
            outputsRolled = data.getBoolean("OutputsRolled");
        } else if (data.hasKey("RollSeed")) {
            Random legacy = new Random(data.getLong("RollSeed"));
            for (Line line : lines) {
                float chance = line.requirement.chance;
                if (chance > 0 && chance < 1 && legacy.nextFloat() >= chance
                        && !line.requirement.perTick && !line.requirement.triggerRepeatable) line.stack = null;
            }
            outputsRolled = true;
        }
        started = inputsRolled = true;
    }

    /** Duration edits apply to new batches. A paid batch may only migrate with identical debits and products. */
    boolean compatible(CompiledRecipe next) {
        if (next != null && adjustments != null) next = adjustments.apply(next);
        if (next == null || next.maxParallel < parallel || recipe.requiredModeMask != next.requiredModeMask
                || !recipe.modeSelections.equals(next.modeSelections)
                || recipe.recipeTick != next.recipeTick || recipe.factoryTick != next.factoryTick
                || !recipe.threadName.equals(next.threadName) || !recipe.commands.equals(next.commands)
                || recipe.inputCount() != next.inputCount() || recipe.outputCount() != next.outputCount()) return false;
        for (int i = 0; i < multipliers.length; i++) {
            CompiledRecipe.Bucket a = bucket(i);
            CompiledRecipe.Bucket b = i < next.inputCount() ? next.input(i) : next.output(i - next.inputCount());
            if (a.type != b.type || a.ordinal != b.ordinal || a.size() != b.size()) return false;
            for (int j = 0; j < a.size(); j++) {
                RecipeRequirement x = a.get(j), y = b.get(j);
                if (x.amountAdd != y.amountAdd || x.fixedAmount != y.fixedAmount || x.perTick != y.perTick || x.chance != y.chance
                        || x.triggerTime != y.triggerTime || x.triggerRepeatable != y.triggerRepeatable
                        || x.ignoreOutputCheck != y.ignoreOutputCheck
                        || !x.selectorTag.equals(y.selectorTag)
                        || x.zeroable != y.zeroable || x.indexable != y.indexable || !sameStack(x, y)) return false;
            }
        }
        return true;
    }

    private static boolean sameStack(RecipeRequirement a, RecipeRequirement b) {
        if (a.stack == b.stack) return true;
        io.netty.buffer.ByteBuf left = io.netty.buffer.Unpooled.buffer();
        io.netty.buffer.ByteBuf right = io.netty.buffer.Unpooled.buffer();
        try {
            a.type.writeStack(left, a.stack);
            b.type.writeStack(right, b.stack);
            return left.equals(right);
        } catch (RuntimeException failure) {
            java.util.logging.Logger.getLogger(RecipeExecution.class.getName()).log(java.util.logging.Level.WARNING,
                    "Cannot compare reload costs for " + a.type.id(), failure);
            return false;
        } finally { left.release(); right.release(); }
    }

    void save(NBTTagCompound data) {
        data.setDouble("LocalTime", localTime);
        data.setDouble("LocalAdd", localAdd);
        if (localFactors != null) for (int i = 0; i < localFactors.length; i++) data.setDouble("LocalFactor" + i, localFactors[i]);
        if (localAdjustments != null) data.setTag("LocalAdjustments", localAdjustments.save());
        if (adjustments != null) data.setTag("Adjustments", adjustments.save());
        data.setInteger("ParallelLimit", parallelLimit);
        data.setDouble("DurationMultiplier", durationMultiplier);
        data.setInteger("Group", group);
        data.setBoolean("Overflow", ignoreOverflow);
        data.setLong("TriggeredMask", triggeredMask);
        if (extraMasks != null) {
            for (int i = 0; i < extraMasks.length; i++) data.setLong("TriggerWord" + i, extraMasks[i]);
        }
        byte[] outcomes = new byte[lines.length];
        for (int i = 0; i < lines.length; i++) {
            Line line = lines[i];
            if (line.stack != null || line.requirement.perTick && !line.requirement.isTriggered()
                    || line.requirement.triggerRepeatable) outcomes[i] = 1;
            if (line.attempted) outcomes[i] |= 2;
        }
        data.setByteArray("Rolls", outcomes);
        data.setBoolean("OutputsRolled", outputsRolled);
        for (int i = 0; i < multipliers.length; i++) data.setDouble("Multiplier" + i, multipliers[i]);
    }

    private CompiledRecipe.Bucket bucket(int i) {
        return i < recipe.inputCount() ? recipe.input(i) : recipe.output(i - recipe.inputCount());
    }

    /** Rebind only on a ledger change. Preserve previously decided rolls and the attempt's own modifiers. */
    long recalculate(com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers modifiers, ResourceTypeRegistry types) {
        duration = Math.max(1, Math.round((base.durationTicks + localAdd + modifiers.durationAdd)
                * modifiers.duration * localTime));
        durationMultiplier = durationMultiplier(base, duration);
        adjustments = CostAdjustments.combine(localAdjustments, modifiers, types);
        recipe = adjustments == null ? base : adjustments.apply(base);
        for (int i = 0; i < multipliers.length; i++) {
            double current = i < recipe.inputCount() ? modifiers.input(bucket(i).ordinal) : modifiers.output(bucket(i).ordinal);
            multipliers[i] = current * (localFactors == null ? 1 : localFactors[i]);
        }
        Line[] previous = lines;
        lines = compile();
        for (int i = 0; i < lines.length; i++) {
            Line old = previous[i], line = lines[i];
            line.attempted = old.attempted;
            if (old.attempted && old.stack == null) line.stack = null;
        }
        return duration;
    }

    private Line[] compile() {
        int count = 0;
        for (int i = 0; i < multipliers.length; i++) count += bucket(i).size();
        Line[] result = new Line[count];
        int k = 0, triggers = 0;
        for (int i = 0; i < multipliers.length; i++) {
            CompiledRecipe.Bucket b = bucket(i);
            for (int j = 0; j < b.size(); j++) {
                RecipeRequirement r = b.get(j);
                result[k++] = new Line(b.ordinal, r, i < recipe.inputCount(), multipliers[i], durationMultiplier,
                        r.isTriggered() ? triggers++ : -1);
            }
        }
        if (triggers > 64 && extraMasks == null) extraMasks = new long[(triggers - 1) >>> 6];
        return result;
    }

    private void rollBatch(boolean input, ResultChance source) {
        for (Line line : lines) {
            RecipeRequirement r = line.requirement;
            if (line.input == input && !r.perTick && !r.isTriggered()) line.roll(source);
        }
    }

    public boolean start() { return start(null); }
    public boolean start(ResultChance source) {
        if (started || initial == null) return false;
        if (!ignoreOverflow && transact(initial, false, false, true) != BlockingReason.NONE) return false;
        if (!inputsRolled) {
            rollBatch(true, source);
            inputsRolled = true;
        }
        if (transact(initial, true, false, false) != BlockingReason.NONE) return false;
        started = true;
        initial = null;
        return true;
    }

    boolean outputsRolled() { return outputsRolled; }
    public boolean finish(RecipeInventory inventory) { return finish(inventory, null); }
    public boolean finish(RecipeInventory inventory, ResultChance source) {
        if (!started || finished) return false;
        if (!outputsRolled) {
            rollBatch(false, source);
            outputsRolled = true;
        }
        RecipeInventory.Scope scope = inventory.group(group);
        if (scope == null || transact(scope, false, false, false) != BlockingReason.NONE) return false;
        finished = true;
        return true;
    }

    private long triggerTick(RecipeRequirement r) {
        return Math.max(1, Math.min(duration, Math.round(r.triggerTime * ((double) duration / recipe.durationTicks))));
    }

    private boolean due(Line line, long tick) {
        int index = line.triggerIndex;
        if (index < 0 || tick != triggerTick(line.requirement)) return false;
        long word = index < 64 ? triggeredMask : extraMasks[(index >>> 6) - 1];
        return (word & (1L << index)) == 0;
    }

    private void mark(int index, boolean value) {
        long bit = 1L << index;
        if (index < 64) triggeredMask = value ? triggeredMask | bit : triggeredMask & ~bit;
        else if (value) extraMasks[(index >>> 6) - 1] |= bit;
        else extraMasks[(index >>> 6) - 1] &= ~bit;
    }

    void progressChanged(long elapsed, long total) {
        duration = total;
        if (!recipe.hasTriggerRequirement) return;
        for (Line line : lines) {
            if (line.requirement.triggerRepeatable && elapsed < triggerTick(line.requirement)) mark(line.triggerIndex, false);
        }
    }

    /** Executes triggered requirements scheduled for {@code elapsedTick} (1-based). */
    public BlockingReason executeTriggers(RecipeInventory inventory, long elapsedTick) {
        if (!recipe.hasTriggerRequirement || elapsedTick <= 0) return BlockingReason.NONE;
        boolean hasDue = false;
        for (Line line : lines) {
            if (due(line, elapsedTick)) {
                hasDue = true;
                break;
            }
        }
        if (!hasDue) return BlockingReason.NONE;
        RecipeInventory.Scope scope = inventory.group(group);
        if (scope == null) return BlockingReason.MISSING_INPUT;
        TransactionLog tx = new TransactionLog();
        try {
            for (Line line : lines) {
                RecipeRequirement r = line.requirement;
                if (!due(line, elapsedTick)) continue;
                if (r.triggerRepeatable || !line.attempted) line.roll(null);
                line.attempted = true;
                if (line.stack == null) continue;
                ResourceType type = r.type;
                List handlers = scope.handlers(line.ordinal, line.input, r.selectorTag);
                int count = r.fixedAmount ? 1 : parallel;
                boolean skipCheck = !line.input && (ignoreOverflow || r.ignoreOutputCheck);
                if (skipCheck) count = type.computeMaxOutputParallel(line.stack, count, handlers);
                if (count == 0) continue;
                boolean accepted = line.input ? type.reserveInput(line.stack, count, handlers, tx)
                        : type.reserveOutput(line.stack, count, handlers, tx);
                if (!accepted && !skipCheck) return failure(line);
            }
            tx.commit();
            for (Line line : lines) if (due(line, elapsedTick)) mark(line.triggerIndex, true);
            return BlockingReason.NONE;
        } finally { tx.clear(); }
    }

    private static BlockingReason failure(Line line) {
        if (!line.input) return BlockingReason.OUTPUT_FULL;
        return line.stack instanceof EnergyRequirementStack ? BlockingReason.ENERGY_INSUFFICIENT : BlockingReason.MISSING_INPUT;
    }

    private BlockingReason transact(RecipeInventory.Scope scope, boolean input, boolean tick, boolean probe) {
        TransactionLog tx = new TransactionLog();
        try {
            if (tick) {
                for (Line line : lines) {
                    if (line.requirement.perTick && !line.requirement.isTriggered()) line.roll(null);
                }
            }
            int allocated = 0;
            if (input) {
                int offset = 0;
                for (int i = 0; i < recipe.inputCount(); i++) {
                    CompiledRecipe.Bucket b = recipe.input(i);
                    if (multipliers[i] > 0 && ItemAllocation.required(b)) {
                        if (!ItemAllocation.current().reserve(b, scope, multipliers[i], parallel, lines, offset, tick, tx))
                            return BlockingReason.MISSING_INPUT;
                        allocated |= 1 << b.ordinal;
                    }
                    offset += b.size();
                }
            }
            for (Line line : lines) {
                RecipeRequirement r = line.requirement;
                if (r.isTriggered()) continue;
                if (line.input && (allocated & (1 << line.ordinal)) != 0) continue;
                if (line.stack == null || (!probe && tick != r.perTick) || (!tick && line.input != input)) continue;
                ResourceType type = r.type;
                List handlers = scope.handlers(line.ordinal, line.input, r.selectorTag);
                int count = r.fixedAmount ? 1 : parallel;
                if ((ignoreOverflow || r.ignoreOutputCheck) && !line.input) {
                    if (probe) continue;
                    count = type.computeMaxOutputParallel(line.stack, count, handlers);
                }
                if (count == 0) continue;
                boolean accepted = line.input ? type.reserveInput(line.stack, count, handlers, tx)
                        : type.reserveOutput(line.stack, count, handlers, tx);
                if (!accepted && (line.input || !(ignoreOverflow || r.ignoreOutputCheck))) return failure(line);
            }
            if (!probe) tx.commit();
            return BlockingReason.NONE;
        } finally { tx.clear(); }
    }

    TickCost bind(RecipeInventory inventory) {
        RecipeInventory.Scope scope = initial != null ? initial : inventory.group(group);
        if (scope == null) return null;
        LongEnergyStorage energy = null;
        FlatFluidStorage fluid = null;
        long fe = 0;
        int tank = 0;
        FluidStack cost = null;
        for (Line line : lines) {
            if (!line.requirement.perTick || line.requirement.isTriggered()) continue;
            if (line.requirement.chance > 0 && line.requirement.chance < 1) return transactionalTick(scope);
            if (line.stack == null) continue;
            if (line.stack instanceof EnergyRequirementStack tickEnergy && tickEnergy.amount() == 0) continue;
            if (!line.input) return transactionalTick(scope);
            List<Object> handlers = scope.handlers(line.ordinal, true, line.requirement.selectorTag);
            if (handlers.size() != 1) return transactionalTick(scope);
            Object handler = handlers.get(0);
            if (handler instanceof LongEnergyStorage && line.stack instanceof EnergyRequirementStack && energy == null) {
                energy = (LongEnergyStorage) handler;
                fe = ResourceAmounts.required(((EnergyRequirementStack) line.stack).amount(), line.requirement.fixedAmount ? 1 : parallel);
                if (fe < 0) return null;
            } else if (handler instanceof FlatFluidStorage && line.stack instanceof FluidRequirementStack && fluid == null) {
                fluid = (FlatFluidStorage) handler;
                FluidRequirementStack stack = (FluidRequirementStack) line.stack;
                NBTTagCompound tag = stack.tag();
                if (tag != null && !tag.isEmpty()) return transactionalTick(scope);
                long volume = ResourceAmounts.required(stack.amount(), line.requirement.fixedAmount ? 1 : parallel);
                if (volume == 0) continue;
                if (volume < 0 || volume > Integer.MAX_VALUE || fluid.getTankCount() != 1) return transactionalTick(scope);
                cost = new FluidStack(stack.fluid(), (int) volume, tag);
            } else return transactionalTick(scope);
        }
        return new TickCost(energy, fe, fluid, tank, cost);
    }

    private TickCost transactionalTick(RecipeInventory.Scope scope) {
        return new TickCost(null, 0, null, 0, null) {
            @Override public BlockingReason debit() {
                return transact(scope, true, true, false);
            }
        };
    }
}
