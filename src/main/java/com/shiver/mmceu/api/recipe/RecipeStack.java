package com.shiver.mmceu.api.recipe;

public interface RecipeStack<S> {
    long amount();

    default boolean advanced() {
        return false;
    }

    default boolean optional() {
        return false;
    }

    default boolean zeroMinimum() {
        return amount() == 0;
    }

    default boolean transformsInput() {
        return false;
    }

    default String displayAmount() {
        return Long.toString(amount());
    }

    default String displayKey() {
        return "";
    }

    default String diagnosticName() {
        return displayKey();
    }

    S withAmount(long amount);

    boolean sameKey(S other);

    default int specificity() {
        return 2;
    }
}
