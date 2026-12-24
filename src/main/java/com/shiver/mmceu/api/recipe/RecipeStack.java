package com.shiver.mmceu.api.recipe;

/** Immutable amount-bearing stacks opt into static merging and modifier scaling. */
public interface RecipeStack<S> {
    long amount();
    S withAmount(long amount);
    boolean sameKey(S other);
    /** Exact requirements precede wildcard and dictionary matches when spending a shared balance. */
    default int specificity() { return 2; }
}
