package com.shiver.mmceu.api.recipe;

import java.util.Random;

public class ResultChance {
    public static final ResultChance GUARANTEED = new ResultChance(0) {
        @Override
        public boolean canWork(float chance) {
            return true;
        }

        @Override
        public boolean canProduce(float chance) {
            return true;
        }
    };
    private final Random random;

    public ResultChance(long seed) {
        random = new Random(seed);
    }

    public boolean canWork(float chance) {
        return chance >= 1 || (chance > 0 && random.nextFloat() < chance);
    }

    @Deprecated
    public boolean canProduce(float chance) {
        return !canWork(chance);
    }
}
