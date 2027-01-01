package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.logging.Level;
import java.util.logging.Logger;

@SuppressWarnings({"rawtypes", "unchecked"})
final class RecipeReloadCompatibility {
    private RecipeReloadCompatibility() {}

    static boolean compatible(RecipeExecution execution, CompiledRecipe next) {
        if (next != null && execution.adjustments != null) {
            next = execution.adjustments.apply(next);
        }
        CompiledRecipe current = execution.recipe;
        if (next == null
                || next.maxParallel < execution.parallel
                || current.requiredModeMask != next.requiredModeMask
                || !current.modeSelections.equals(next.modeSelections)
                || current.callbacks.dynamicOutputs.size() != next.callbacks.dynamicOutputs.size()
                || current.factoryTick != next.factoryTick
                || !current.threadName.equals(next.threadName)
                || !current.commands.equals(next.commands)
                || current.inputCount() != next.inputCount()
                || current.outputCount() != next.outputCount()) {
            return false;
        }
        for (int i = 0; i < execution.multipliers.length; i++) {
            CompiledRecipe.Bucket a = execution.bucket(i);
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
        ByteBuf left = Unpooled.buffer();
        ByteBuf right = Unpooled.buffer();
        try {
            a.type.writeStack(left, a.stack);
            b.type.writeStack(right, b.stack);
            return left.equals(right);
        } catch (RuntimeException failure) {
            Logger.getLogger(RecipeReloadCompatibility.class.getName())
                    .log(Level.WARNING, "Cannot compare reload costs for " + a.type.id(), failure);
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
}
