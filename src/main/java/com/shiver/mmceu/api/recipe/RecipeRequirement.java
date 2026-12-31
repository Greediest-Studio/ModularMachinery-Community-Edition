package com.shiver.mmceu.api.recipe;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.resource.ResourceType;
import java.util.Objects;

public final class RecipeRequirement<K, S, H> {
    public final ResourceType<K, S, H> type;
    public final HatchRole io;
    public final S stack;
    public final boolean perTick, indexable, zeroable, fixedAmount, triggerRepeatable, ignoreOutputCheck;
    public final int triggerTime;
    public final double amountAdd;
    public final float chance;
    public final String selectorTag;

    public RecipeRequirement(ResourceType<K, S, H> type, HatchRole io, S stack) {
        this(type, io, stack, false, 1, "", true, false);
    }

    public RecipeRequirement(
            ResourceType<K, S, H> type,
            HatchRole io,
            S stack,
            boolean perTick,
            float chance,
            String selectorTag,
            boolean indexable,
            boolean zeroable) {
        this(type, io, stack, perTick, chance, selectorTag, indexable, zeroable, false, 0, false, false);
    }

    public RecipeRequirement(
            ResourceType<K, S, H> type,
            HatchRole io,
            S stack,
            boolean perTick,
            float chance,
            String selectorTag,
            boolean indexable,
            boolean zeroable,
            boolean fixedAmount) {
        this(type, io, stack, perTick, chance, selectorTag, indexable, zeroable, fixedAmount, 0, false, false);
    }

    public RecipeRequirement(
            ResourceType<K, S, H> type,
            HatchRole io,
            S stack,
            boolean perTick,
            float chance,
            String selectorTag,
            boolean indexable,
            boolean zeroable,
            boolean fixedAmount,
            int triggerTime,
            boolean triggerRepeatable,
            boolean ignoreOutputCheck) {
        this(
                type,
                io,
                stack,
                perTick,
                chance,
                selectorTag,
                indexable,
                zeroable,
                fixedAmount,
                triggerTime,
                triggerRepeatable,
                ignoreOutputCheck,
                0);
    }

    private RecipeRequirement(
            ResourceType<K, S, H> type,
            HatchRole io,
            S stack,
            boolean perTick,
            float chance,
            String selectorTag,
            boolean indexable,
            boolean zeroable,
            boolean fixedAmount,
            int triggerTime,
            boolean triggerRepeatable,
            boolean ignoreOutputCheck,
            double amountAdd) {
        this.amountAdd = amountAdd;
        this.fixedAmount = fixedAmount;
        if (io != HatchRole.INPUT && io != HatchRole.OUTPUT) {
            throw new IllegalArgumentException("Expected input or output");
        }
        if (!(chance >= 0 && chance <= 1)) {
            throw new IllegalArgumentException("Chance outside [0,1]");
        }
        if (triggerTime < 0) {
            throw new IllegalArgumentException("Trigger time must be non-negative");
        }
        this.type = Objects.requireNonNull(type);
        this.stack = Objects.requireNonNull(stack);
        this.io = io;
        this.perTick = perTick;
        this.chance = chance;
        this.selectorTag = selectorTag == null ? "" : selectorTag;
        this.indexable =
                indexable && !(io == HatchRole.INPUT && stack instanceof RecipeStack<?> s && s.transformsInput());
        this.zeroable = zeroable || (stack instanceof RecipeStack && ((RecipeStack<?>) stack).zeroMinimum());
        this.triggerTime = triggerTime;
        this.triggerRepeatable = triggerTime > 0 && triggerRepeatable;
        this.ignoreOutputCheck = io == HatchRole.OUTPUT && ignoreOutputCheck;
    }

    /** Replace the base resource during adaptation, before any runtime amount adjustments. */
    public <K2, S2, H2> RecipeRequirement<K2, S2, H2> remap(
            ResourceType<K2, S2, H2> newType, S2 newStack, float probability, boolean allowZero) {
        return new RecipeRequirement<>(
                newType,
                io,
                newStack,
                perTick,
                probability,
                selectorTag,
                indexable,
                allowZero,
                fixedAmount,
                triggerTime,
                triggerRepeatable,
                ignoreOutputCheck);
    }

    public boolean advanced() {
        return stack instanceof RecipeStack<?> s && s.advanced();
    }

    public boolean optional() {
        return stack instanceof RecipeStack<?> s && s.optional();
    }

    public boolean isTriggered() {
        return triggerTime > 0;
    }

    public RecipeRequirement<K, S, H> withExecutionOptions(
            boolean fixed, int trigger, boolean repeatable, boolean ignoreOutput) {
        return new RecipeRequirement<>(
                type,
                io,
                stack,
                perTick,
                chance,
                selectorTag,
                trigger > 0 ? false : indexable,
                zeroable,
                fixed,
                trigger,
                repeatable,
                ignoreOutput,
                amountAdd);
    }

    public int specificity() {
        return stack instanceof RecipeStack ? ((RecipeStack<?>) stack).specificity() : 0;
    }

    public RecipeRequirement<K, S, H> adjusted(double add, double chanceAdd, double chanceScale) {
        float probability = (float) Math.max(0, Math.min(1, (chance + chanceAdd) * chanceScale));
        return new RecipeRequirement<>(
                type,
                io,
                stack,
                perTick,
                probability,
                selectorTag,
                indexable,
                zeroable,
                fixedAmount,
                triggerTime,
                triggerRepeatable,
                ignoreOutputCheck,
                amountAdd + add);
    }

    @SuppressWarnings("unchecked")
    RecipeRequirement<K, S, H> merge(RecipeRequirement<?, ?, ?> other) {
        if (advanced()
                || other.advanced()
                || amountAdd != 0
                || other.amountAdd != 0
                || fixedAmount
                || other.fixedAmount
                || triggerTime > 0
                || other.triggerTime > 0
                || ignoreOutputCheck
                || other.ignoreOutputCheck
                || type != other.type
                || !(stack instanceof RecipeStack)
                || !stack.getClass().isInstance(other.stack)
                || !selectorTag.equals(other.selectorTag)
                || !indexable
                || !other.indexable
                || perTick
                || other.perTick
                || chance != 1
                || other.chance != 1
                || zeroable
                || other.zeroable) {
            return null;
        }
        RecipeStack<S> a = (RecipeStack<S>) stack;
        if (!a.sameKey((S) other.stack)) {
            return null;
        }
        long b = ((RecipeStack<?>) other.stack).amount();
        if (a.amount() > Long.MAX_VALUE - b) {
            return null;
        }
        return new RecipeRequirement<>(type, io, a.withAmount(a.amount() + b), false, 1, selectorTag, true, false);
    }
}
