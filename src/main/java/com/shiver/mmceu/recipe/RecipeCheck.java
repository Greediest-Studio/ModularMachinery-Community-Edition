package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.machine.MachineHandle;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.PreCheckContext;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

final class RecipeCheck implements PreCheckContext {
    final RecipeQuery query;
    RecipeInventory.Scope scope;
    AdvancedInputs items;
    private String cancellation;
    NBTTagCompound data;

    @Override
    public void recipeData(NBTTagCompound value) {
        data = value.copy();
    }

    private List<RecipeInventory.Source> added;
    private double[] inputs, outputs;
    double time = 1, durationAdd;

    @Override
    public void addDuration(double ticks) {
        durationAdd += ticks;
    }

    int limit = Integer.MAX_VALUE;
    CostAdjustments adjustments, localAdjustments;
    CompiledRecipe base;

    @Override
    public void adjust(ResourceType<?, ?, ?> type, boolean input, double add, double chanceAdd, double chanceScale) {
        ordinal(type);
        if (adjustments == null) {
            adjustments = new CostAdjustments();
        }
        adjustments.adjust(type, input, add, chanceAdd, chanceScale);
    }

    @Override
    public void limitParallelism(int value) {
        limit = Math.min(limit, Math.max(0, value));
    }

    RecipeCheck(RecipeQuery query, RecipeInventory.Scope scope) {
        this.query = query;
        this.scope = scope;
    }

    RecipeCheck copy() {
        RecipeCheck copy = new RecipeCheck(query, scope);
        copy.base = base;
        copy.time = time;
        copy.durationAdd = durationAdd;
        copy.data = data;
        copy.limit = limit;
        copy.inputs = inputs == null ? null : inputs.clone();
        copy.outputs = outputs == null ? null : outputs.clone();
        copy.adjustments = localAdjustments == null ? null : localAdjustments.copy();
        copy.items = items;
        return copy;
    }

    void apply(ItemSpec.Catalyst catalyst) {
        for (var m : catalyst.modifiers) {
            if ("mmceu".equals(m.target().getNamespace())
                    && "duration".equals(m.target().getPath())) {
                if (!m.chance()) {
                    if (m.multiply()) {
                        time *= m.value();
                    } else {
                        addDuration(m.value());
                    }
                }
                continue;
            }
            ResourceType<?, ?, ?> type = resource(m.target());
            if (m.chance()) {
                adjust(type, m.input(), 0, m.multiply() ? 0 : m.value(), m.multiply() ? m.value() : 1);
            } else if (m.multiply()) {
                multiply(type, m.input() ? m.value() : 1, m.input() ? 1 : m.value(), 1);
            } else {
                adjust(type, m.input(), m.value(), 0, 1);
            }
        }
    }

    CompiledRecipe adjusted() {
        localAdjustments = adjustments;
        adjustments = CostAdjustments.combine(adjustments, query.modifiers, scope.registry);
        return adjustments == null ? base : adjustments.apply(base);
    }

    @Override
    public MachineHandle machine() {
        return query.machine;
    }

    @Override
    public ResourceType<?, ?, ?> resource(ResourceLocation id) {
        return Objects.requireNonNull(scope.registry.getById(id), "Unknown resource " + id);
    }

    @SuppressWarnings("unchecked")
    @Override
    public <H> List<H> inputs(ResourceType<?, ?, H> type, String tag) {
        return (List<H>) (List<?>) scope.handlers(ordinal(type), true, tag);
    }

    @Override
    public void require(RecipeRequirement<?, ?, ?> line) {
        if (line.perTick) {
            throw new IllegalArgumentException("A tick cost must be known before scheduling");
        }
        if (adjustments == null) {
            adjustments = new CostAdjustments();
        }
        adjustments.add(line, scope.registry);
    }

    @Override
    public ConditionContext conditions() {
        return query.context;
    }

    @Override
    public int groupId() {
        return scope.group;
    }

    @Override
    public void cancel(String reason) {
        cancellation = Objects.requireNonNull(reason);
    }

    @Override
    public String cancellation() {
        return cancellation;
    }

    @Override
    public boolean inputsMutated() {
        return added != null;
    }

    @Override
    public boolean modifiersMutated() {
        return inputs != null || adjustments != null || durationAdd != 0;
    }

    private int ordinal(ResourceType<?, ?, ?> type) {
        int index = scope.registry.ordinalOf(type);
        if (index < 0) {
            throw new IllegalArgumentException("Unknown type");
        }
        return index;
    }

    @Override
    public <H> void supply(ResourceType<?, ?, H> type, String selector, H source) {
        if (!type.handlerClass().isInstance(source)) {
            throw new IllegalArgumentException("Invalid supplement");
        }
        if (added == null) {
            added = new ArrayList<>(scope.sources);
        }
        added.add(new RecipeInventory.Source(
                ordinal(type), HatchRole.INPUT, selector == null ? "" : selector, groupId(), false, source));
    }

    @Override
    public void multiply(ResourceType<?, ?, ?> type, double input, double output, double duration) {
        if (input < 0 || output < 0 || duration <= 0 || !Double.isFinite(input + output + duration)) {
            throw new IllegalArgumentException("Invalid multipliers");
        }
        if (inputs == null) {
            inputs = new double[scope.registry.size()];
            outputs = new double[inputs.length];
            Arrays.fill(inputs, 1);
            Arrays.fill(outputs, 1);
        }
        int i = ordinal(type);
        inputs[i] *= input;
        outputs[i] *= output;
        time *= duration;
    }

    double factor(int index, boolean input) {
        return inputs == null ? 1 : (input ? inputs : outputs)[index];
    }

    void refresh() {
        if (added != null) {
            scope = new RecipeInventory.Scope(scope.registry, groupId(), added);
            scope.refresh();
        }
    }
}
