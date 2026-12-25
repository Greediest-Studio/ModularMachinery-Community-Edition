package com.shiver.mmceu.api.recipe;

import com.shiver.mmceu.api.machine.MachineHandle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

public final class ItemSpec {
    @FunctionalInterface
    public interface Checker {
        boolean matches(MachineHandle machine, ItemStack stack);
    }

    @FunctionalInterface
    public interface Transform {
        ItemStack apply(MachineHandle machine, ItemStack template);
    }

    @com.github.bsideup.jabel.Desugar
    public record Modifier(ResourceLocation target, boolean input, double value, boolean multiply, boolean chance) {}

    public static final class Catalyst {
        public final boolean consumePerParallel;
        public final List<Modifier> modifiers;
        public final List<String> tooltips;

        public Catalyst(boolean consumePerParallel, List<Modifier> modifiers, List<String> tooltips) {
            this.consumePerParallel = consumePerParallel;
            this.modifiers = immutable(modifiers);
            this.tooltips = immutable(tooltips);
        }
    }

    public boolean compatible(ItemSpec other) {
        if (other == null
                || minAmount != other.minAmount
                || maxAmount != other.maxAmount
                || consumeDurability != other.consumeDurability
                || chance != other.chance
                || ingredientArray != other.ingredientArray
                || randomItemOutput != other.randomItemOutput
                || (itemChecker == null) != (other.itemChecker == null)
                || itemModifiers.size() != other.itemModifiers.size()) {
            return false;
        }
        return catalystSpec == other.catalystSpec
                || catalystSpec != null
                        && other.catalystSpec != null
                        && catalystSpec.consumePerParallel == other.catalystSpec.consumePerParallel
                        && catalystSpec.modifiers.equals(other.catalystSpec.modifiers);
    }

    private final NBTTagCompound preview;
    public final boolean explicitRange;
    public final long minAmount, maxAmount;
    public final int consumeDurability;
    public final float chance;
    public final Checker itemChecker;
    public final List<Transform> itemModifiers;
    public final Catalyst catalystSpec;
    public final boolean ingredientArray, randomItemOutput;

    public ItemSpec(
            NBTTagCompound preview,
            long min,
            long max,
            int damage,
            float chance,
            Checker checker,
            List<Transform> transforms,
            Catalyst catalyst,
            boolean array,
            boolean random) {
        this(preview, min, max, damage, chance, checker, transforms, catalyst, array, random, true);
    }

    public ItemSpec(
            NBTTagCompound preview,
            long min,
            long max,
            int damage,
            float chance,
            Checker checker,
            List<Transform> transforms,
            Catalyst catalyst,
            boolean array,
            boolean random,
            boolean explicitRange) {
        this.explicitRange = explicitRange;
        if (min < 0 || max < min || damage < 0 || !(chance >= 0 && chance <= 1)) {
            throw new IllegalArgumentException("Invalid item specification");
        }
        this.preview = preview == null ? null : preview.copy();
        minAmount = min;
        maxAmount = max;
        consumeDurability = damage;
        this.chance = chance;
        itemChecker = checker;
        itemModifiers = immutable(transforms);
        catalystSpec = catalyst;
        ingredientArray = array;
        randomItemOutput = random;
    }

    private static <T> List<T> immutable(List<T> values) {
        return values.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(values));
    }

    public NBTTagCompound previewTag() {
        return preview == null ? null : preview.copy();
    }

    public ItemSpec adjusted(long min, long max, float weight) {
        return new ItemSpec(
                preview,
                min,
                max,
                consumeDurability,
                weight,
                itemChecker,
                itemModifiers,
                catalystSpec,
                ingredientArray,
                randomItemOutput,
                explicitRange);
    }
}
