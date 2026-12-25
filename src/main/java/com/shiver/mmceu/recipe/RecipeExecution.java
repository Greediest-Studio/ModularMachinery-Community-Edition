package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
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

/** One slot's frozen costs. A probabilistic line rolls once per batch, including across blocked output retries. */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class RecipeExecution {
    public final CompiledRecipe recipe;
    public final int parallel, group;
    public final long duration;
    private final boolean ignoreOverflow;
    private final CostAdjustments adjustments;
    private final long seed;
    private final double[] multipliers;
    private final Line[] lines;
    private RecipeInventory.Scope initial;
    private boolean started, finished;

    static final class Line {
        final int ordinal;
        final RecipeRequirement requirement;
        final Object stack;
        final boolean input;
        Line(int ordinal, RecipeRequirement r, boolean input, double multiplier, Random random) {
            this.ordinal = ordinal;
            requirement = r;
            this.input = input;
            stack = r.chance == 0 || (r.chance < 1 && random.nextFloat() >= r.chance) ? null : scaled(r, multiplier);
        }
    }

    RecipeExecution(Match match) {
        recipe = match.recipe;
        adjustments = match.check == null ? null : match.check.adjustments;
        parallel = match.parallel;
        duration = match.duration;
        group = match.group;
        initial = match.scope;
        ignoreOverflow = match.query.ignoreOverflow;
        seed = ThreadLocalRandom.current().nextLong();
        multipliers = new double[this.recipe.inputCount() + this.recipe.outputCount()];
        for (int i = 0; i < multipliers.length; i++) {
            multipliers[i] = factor(match.query.modifiers, match.check, bucket(i).ordinal, i < recipe.inputCount());
        }
        lines = compile();
    }

    RecipeExecution(CompiledRecipe recipe, int parallel, NBTTagCompound data, ResourceTypeRegistry types) {
        adjustments = data.hasKey("Adjustments") ? CostAdjustments.read(data.getCompoundTag("Adjustments"), types) : null;
        this.recipe = adjustments == null ? recipe : adjustments.apply(recipe);
        this.parallel = parallel;
        duration = data.getLong("Duration");
        group = data.getInteger("Group");
        ignoreOverflow = data.getBoolean("Overflow");
        seed = data.getLong("RollSeed");
        multipliers = new double[this.recipe.inputCount() + this.recipe.outputCount()];
        for (int i = 0; i < multipliers.length; i++) multipliers[i] = data.getDouble("Multiplier" + i);
        lines = compile();
        started = true;
    }

    /** Duration edits apply to new batches. A paid batch may only migrate with identical debits and products. */
    boolean compatible(CompiledRecipe next) {
        if (next != null && adjustments != null) next = adjustments.apply(next);
        if (next == null || next.maxParallel < parallel || recipe.requiredModeMask != next.requiredModeMask
                || recipe.recipeTick != next.recipeTick || recipe.factoryTick != next.factoryTick
                || !recipe.threadName.equals(next.threadName) || !recipe.commands.equals(next.commands)
                || recipe.inputCount() != next.inputCount() || recipe.outputCount() != next.outputCount()) return false;
        for (int i = 0; i < multipliers.length; i++) {
            CompiledRecipe.Bucket a = bucket(i);
            CompiledRecipe.Bucket b = i < next.inputCount() ? next.input(i) : next.output(i - next.inputCount());
            if (a.type != b.type || a.ordinal != b.ordinal || a.size() != b.size()) return false;
            for (int j = 0; j < a.size(); j++) {
                RecipeRequirement x = a.get(j), y = b.get(j);
                if (x.fixedAmount != y.fixedAmount || x.perTick != y.perTick || x.chance != y.chance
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
        if (adjustments != null) data.setTag("Adjustments", adjustments.save());
        data.setInteger("Group", group);
        data.setBoolean("Overflow", ignoreOverflow);
        data.setLong("RollSeed", seed);
        for (int i = 0; i < multipliers.length; i++) data.setDouble("Multiplier" + i, multipliers[i]);
    }

    private CompiledRecipe.Bucket bucket(int i) {
        return i < recipe.inputCount() ? recipe.input(i) : recipe.output(i - recipe.inputCount());
    }

    private Line[] compile() {
        int count = 0;
        for (int i = 0; i < multipliers.length; i++) count += bucket(i).size();
        Line[] result = new Line[count];
        Random random = new Random(seed);
        int k = 0;
        for (int i = 0; i < multipliers.length; i++) {
            CompiledRecipe.Bucket b = bucket(i);
            for (int j = 0; j < b.size(); j++)
                result[k++] = new Line(b.ordinal, b.get(j), i < recipe.inputCount(), multipliers[i], random);
        }
        return result;
    }

    /** Probe capacity again at startup. Products are never published until their actual due time. */
    public boolean start() {
        if (started || initial == null) return false;
        if (!ignoreOverflow && !transact(initial, false, false, true)) return false;
        if (!transact(initial, true, false, false)) return false;
        started = true;
        initial = null;
        return true;
    }

    public boolean finish(RecipeInventory inventory) {
        if (!started || finished) return false;
        RecipeInventory.Scope scope = inventory.group(group);
        if (scope == null || !transact(scope, false, false, false)) return false;
        finished = true;
        return true;
    }

    /** Executes triggered requirements scheduled for {@code elapsedTick} (1-based). */
    public BlockingReason executeTriggers(RecipeInventory inventory, long elapsedTick) {
        if (!recipe.hasTriggerRequirement || elapsedTick <= 0) return BlockingReason.NONE;
        boolean hasDue = false;
        for (Line line : lines) {
            if (isDueAt(line.requirement, elapsedTick)) {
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
                if (line.stack == null || !isDueAt(r, elapsedTick)) continue;
                ResourceType type = r.type;
                List handlers = scope.handlers(line.ordinal, line.input, r.selectorTag);
                int count = r.fixedAmount ? 1 : parallel;
                boolean skipCheck = !line.input && (ignoreOverflow || r.ignoreOutputCheck);
                if (skipCheck) count = type.computeMaxOutputParallel(line.stack, count, handlers);
                if (count == 0) continue;
                boolean accepted = line.input ? type.reserveInput(line.stack, count, handlers, tx)
                        : type.reserveOutput(line.stack, count, handlers, tx);
                if (!accepted) {
                    return line.input ? BlockingReason.MISSING_INPUT : BlockingReason.OUTPUT_FULL;
                }
            }
            tx.commit();
            return BlockingReason.NONE;
        } finally { tx.clear(); }
    }

    private static boolean isDueAt(RecipeRequirement r, long elapsedTick) {
        if (r.triggerTime <= 0 || elapsedTick <= 0) return false;
        return r.triggerRepeatable ? (elapsedTick % r.triggerTime == 0) : (elapsedTick == r.triggerTime);
    }

    private boolean transact(RecipeInventory.Scope scope, boolean input, boolean tick, boolean probe) {
        TransactionLog tx = new TransactionLog();
        try {
            int allocated = 0;
            if (input) {
                int offset = 0;
                for (int i = 0; i < recipe.inputCount(); i++) {
                    CompiledRecipe.Bucket b = recipe.input(i);
                    if (multipliers[i] > 0 && ItemAllocation.required(b)) {
                        if (!ItemAllocation.current().reserve(b, scope, multipliers[i], parallel, lines, offset, tick, tx))
                            return false;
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
                if (!accepted) return false;
            }
            if (!probe) tx.commit();
            return true;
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
            if (!line.requirement.perTick || line.stack == null) continue;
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
                long volume = ResourceAmounts.required(stack.amount(), line.requirement.fixedAmount ? 1 : parallel);
                if (volume == 0) continue;
                if (volume < 0 || volume > Integer.MAX_VALUE || fluid.getTankCount() != 1) return transactionalTick(scope);
                cost = new FluidStack(stack.fluid(), (int) volume, stack.tag());
            } else return transactionalTick(scope);
        }
        return new TickCost(energy, fe, fluid, tank, cost);
    }

    private TickCost transactionalTick(RecipeInventory.Scope scope) {
        return new TickCost(null, 0, null, 0, null) {
            @Override public BlockingReason debit() {
                return transact(scope, true, true, false) ? BlockingReason.NONE : BlockingReason.MISSING_INPUT;
            }
        };
    }
}
