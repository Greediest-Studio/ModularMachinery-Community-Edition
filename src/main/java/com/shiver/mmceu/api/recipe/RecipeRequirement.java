package com.shiver.mmceu.api.recipe;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.resource.ResourceType;

import java.util.Objects;

public final class RecipeRequirement<K, S, H> {
    public final ResourceType<K, S, H> type;
    public final HatchRole io;
    public final S stack;
    public final boolean perTick, indexable, zeroable, fixedAmount;
    public final float chance;
    public final String selectorTag;

    public RecipeRequirement(ResourceType<K, S, H> type, HatchRole io, S stack) {
        this(type, io, stack, false, 1, "", true, false);
    }

    public RecipeRequirement(ResourceType<K, S, H> type, HatchRole io, S stack, boolean perTick, float chance,
                             String selectorTag, boolean indexable, boolean zeroable) {
        this(type, io, stack, perTick, chance, selectorTag, indexable, zeroable, false);
    }

    public RecipeRequirement(ResourceType<K, S, H> type, HatchRole io, S stack, boolean perTick, float chance,
                             String selectorTag, boolean indexable, boolean zeroable, boolean fixedAmount) {
        this.fixedAmount = fixedAmount;
        if (io != HatchRole.INPUT && io != HatchRole.OUTPUT) throw new IllegalArgumentException("Expected input or output");
        if (!(chance >= 0 && chance <= 1)) throw new IllegalArgumentException("Chance outside [0,1]");
        this.type = Objects.requireNonNull(type);
        this.stack = Objects.requireNonNull(stack);
        this.io = io;
        this.perTick = perTick;
        this.chance = chance;
        this.selectorTag = selectorTag == null ? "" : selectorTag;
        this.indexable = indexable;
        this.zeroable = zeroable || (stack instanceof RecipeStack && ((RecipeStack<?>) stack).amount() == 0);
    }

    public int specificity() { return stack instanceof RecipeStack ? ((RecipeStack<?>) stack).specificity() : 0; }

    @SuppressWarnings("unchecked")
    public RecipeRequirement<K, S, H> adjusted(double add, double chanceAdd, double chanceScale) {
        S value = stack;
        if (add != 0 && stack instanceof RecipeStack) {
            RecipeStack<S> original = (RecipeStack<S>) stack;
            value = original.withAmount(Math.max(0, (long) Math.ceil(original.amount() + add)));
        }
        float probability = (float) Math.max(0, Math.min(1, (chance + chanceAdd) * chanceScale));
        return new RecipeRequirement<>(type, io, value, perTick, probability, selectorTag, indexable, zeroable, fixedAmount);
    }

    @SuppressWarnings("unchecked")
    RecipeRequirement<K, S, H> merge(RecipeRequirement<?, ?, ?> other) {
        if (fixedAmount || other.fixedAmount || type != other.type || !(stack instanceof RecipeStack) || !stack.getClass().isInstance(other.stack)
                || !selectorTag.equals(other.selectorTag) || !indexable || !other.indexable || perTick || other.perTick
                || chance != 1 || other.chance != 1 || zeroable || other.zeroable) return null;
        RecipeStack<S> a = (RecipeStack<S>) stack;
        if (!a.sameKey((S) other.stack)) return null;
        long b = ((RecipeStack<?>) other.stack).amount();
        // Preserve the separate lines on overflow so cumulative checking can still reject the demand.
        if (a.amount() > Long.MAX_VALUE - b) return null;
        return new RecipeRequirement<>(type, io, a.withAmount(a.amount() + b), false, 1, selectorTag, true, false);
    }
}
