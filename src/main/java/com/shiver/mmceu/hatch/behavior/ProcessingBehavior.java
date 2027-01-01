package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;

/** Immutable per-block marker. Only the controller of a formed structure applies the factors. */
public final class ProcessingBehavior implements HatchBehavior {
    public final boolean overclock;
    public final int tier;

    public ProcessingBehavior(boolean overclock, int tier) {
        this.overclock = overclock;
        this.tier = tier;
    }

    private static double clampFactor(double value) {
        return Double.isNaN(value) ? 0 : Math.max(0, value);
    }

    public static double multiplier(int[] counts, double[] values, boolean stacking) {
        if (counts == null || values == null) {
            return 1;
        }
        int size = Math.min(counts.length, values.length);
        if (!stacking) {
            for (int i = size - 1; i >= 0; i--) {
                if (counts[i] > 0) {
                    return clampFactor(values[i]);
                }
            }
            return 1;
        }
        double result = 1;
        for (int i = 0; i < size; i++) {
            if (counts[i] <= 0) {
                continue;
            }
            double factor = clampFactor(values[i]);
            if (factor == 0 || result == 0) {
                return 0;
            }
            result = Math.min(Float.MAX_VALUE, result * Math.pow(factor, counts[i]));
        }
        return result;
    }

    public static double threadMultiplier(int[] counts, double[] values, boolean stacking) {
        if (!stacking || counts == null || values == null) {
            return multiplier(counts, values, false);
        }
        int size = Math.min(counts.length, values.length);
        for (int i = 0; i < size; i++) {
            if (counts[i] > 0 && !(values[i] > 0)) {
                return 0;
            }
        }
        double result = 1;
        for (int i = 0; i < size; i++) {
            if (counts[i] <= 0) {
                continue;
            }
            result *= Math.pow(values[i], counts[i]);
            if (result >= Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
        }
        return result;
    }

    public static int capacity(int normal, int custom, double factor) {
        return (int) Math.min(Integer.MAX_VALUE, Math.ceil(normal * factor) + custom);
    }
}
