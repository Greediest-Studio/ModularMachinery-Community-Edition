package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.PreCheckContext;
import com.shiver.mmceu.api.resource.ResourceType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** An attempt owns its supplemental sources and multipliers, even if checking another group next. */
final class RecipeCheck implements PreCheckContext {
    final RecipeQuery query;
    RecipeInventory.Scope scope;
    private String cancellation;
    private List<RecipeInventory.Source> added;
    private double[] inputs, outputs;
    double time = 1;

    RecipeCheck(RecipeQuery query, RecipeInventory.Scope scope) {
        this.query = query;
        this.scope = scope;
    }

    @Override public ConditionContext conditions() { return query.context; }
    @Override public int groupId() { return scope.group; }
    @Override public void cancel(String reason) { cancellation = Objects.requireNonNull(reason); }
    @Override public String cancellation() { return cancellation; }
    @Override public boolean inputsMutated() { return added != null; }
    @Override public boolean modifiersMutated() { return inputs != null; }

    private int ordinal(ResourceType<?, ?, ?> type) {
        int index = scope.registry.ordinalOf(type);
        if (index < 0) throw new IllegalArgumentException("Unknown type");
        return index;
    }
    @Override public <H> void supply(ResourceType<?, ?, H> type, String selector, H source) {
        if (!type.handlerClass().isInstance(source)) throw new IllegalArgumentException("Invalid supplement");
        if (added == null) added = new ArrayList<>(scope.sources);
        added.add(new RecipeInventory.Source(ordinal(type), HatchRole.INPUT, selector == null ? "" : selector,
                groupId(), false, source));
    }
    @Override public void multiply(ResourceType<?, ?, ?> type, double input, double output, double duration) {
        if (input < 0 || output < 0 || duration <= 0 || !Double.isFinite(input + output + duration))
            throw new IllegalArgumentException("Invalid multipliers");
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
