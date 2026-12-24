package com.shiver.mmceu.benchmark;

import java.util.Random;

/** Reproducible, independent datasets. No world, registries or mod bootstrap required. */
public final class SyntheticMachineFixtures {
    private static final long SEED = 0x4D4D434555L;

    private SyntheticMachineFixtures() {}

    public enum State { SLEEP, TIMED_WAIT, ACTIVE_TICK }

    public enum Ingredient { EXACT_ITEM, ORE_DICT, FLUID, GAS }

    /** Packed local coordinate = (y * size + z) * size + x. Palette 0 is casing, 1..7 are functional slots. */
    public static final class Layout {
        public final int size;
        public final int[] coordinates;
        public final byte[] palette;

        private Layout(int size, int count) {
            this.size = size;
            coordinates = new int[count];
            palette = new byte[count];
        }
    }

    public static Layout structure(int size) {
        if (size < 2 || size > 1290) {
            throw new IllegalArgumentException("Cube must fit in positive int coordinates");
        }
        Layout layout = new Layout(size, 6 * size * (size - 2) + 8);
        Random random = new Random(SEED);
        int index = 0;
        // Interior rows contain only the two boundary cells. Never materialize or scan the volume.
        for (int y = 0; y < size; y++) {
            for (int z = 0; z < size; z++) {
                boolean fullRow = y == 0 || z == 0 || y == size - 1 || z == size - 1;
                for (int x = 0; x < size; x += fullRow ? 1 : size - 1) {
                    layout.coordinates[index] = (y * size + z) * size + x;
                    if (random.nextInt(32) == 0) {
                        layout.palette[index] = (byte) (1 + random.nextInt(7));
                    }
                    index++;
                }
            }
        }
        return layout;
    }

    public static final class Machine {
        public final State state;
        public final int hatchId;
        public final int nextWakeTick;

        private Machine(State state, int hatchId, int nextWakeTick) {
            this.state = state;
            this.hatchId = hatchId;
            this.nextWakeTick = nextWakeTick;
        }
    }

    /** Shares are fractions of machines. Shared machines use pairs, with one triple for an odd count. */
    public static Machine[] machines(int count, double sleep, double timedWait, double active, double shared) {
        if (count < 0 || !fraction(sleep) || !fraction(timedWait) || !fraction(active) || !fraction(shared)
                || Math.abs(sleep + timedWait + active - 1) > 1e-9) {
            throw new IllegalArgumentException("Invalid machine count or fractions");
        }
        Random random = new Random(SEED);
        int[] hatchIds = new int[count];
        int sharing = (int) Math.round(count * shared);
        int groups = sharing / 2;
        for (int i = 0; i < count; i++) {
            hatchIds[i] = i < sharing && groups > 0 ? Math.min(i / 2, groups - 1) : i;
        }
        shuffle(hatchIds, random);
        int sleeping = (int) Math.round(count * sleep);
        int waitingEnd = (int) Math.round(count * (sleep + timedWait));
        Machine[] machines = new Machine[count];
        for (int i = 0; i < count; i++) {
            State state = i < sleeping ? State.SLEEP : i < waitingEnd ? State.TIMED_WAIT : State.ACTIVE_TICK;
            int wakeTick = state == State.TIMED_WAIT ? random.nextInt(200) + 1 : 0;
            int target = random.nextInt(i + 1);
            machines[i] = machines[target];
            machines[target] = new Machine(state, hatchIds[i], wakeTick);
        }
        return machines;
    }

    private static boolean fraction(double value) {
        return value >= 0 && value <= 1;
    }

    private static void shuffle(int[] values, Random random) {
        for (int i = values.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int temporary = values[i];
            values[i] = values[j];
            values[j] = temporary;
        }
    }

    public static final class Recipe {
        public final Ingredient ingredient;
        public final int resourceId;
        public final int amount;
        public final int modeMask;
        public final boolean catalyst;
        public final boolean zeroConsumption;
        public final boolean preCheck;

        private Recipe(Random random) {
            ingredient = INGREDIENTS[random.nextInt(INGREDIENTS.length)];
            resourceId = random.nextInt(1024);
            amount = 1 + random.nextInt(64);
            modeMask = 1 + random.nextInt(255);
            catalyst = random.nextInt(8) == 0;
            zeroConsumption = random.nextInt(10) == 0;
            preCheck = random.nextInt(4) == 0;
        }
    }

    private static final Ingredient[] INGREDIENTS = Ingredient.values();

    public static Recipe[] recipes(int count) {
        if (count < 0) {
            throw new IllegalArgumentException("Negative recipe count");
        }
        Random random = new Random(SEED);
        Recipe[] result = new Recipe[count];
        for (int i = 0; i < count; i++) {
            result[i] = new Recipe(random);
        }
        return result;
    }
}
