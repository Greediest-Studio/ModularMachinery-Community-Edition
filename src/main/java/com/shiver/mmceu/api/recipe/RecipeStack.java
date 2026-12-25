package com.shiver.mmceu.api.recipe;

/** Immutable amount-bearing stacks opt into static merging and modifier scaling. */
public interface RecipeStack<S> {
    long amount();
    default boolean advanced() { return false; }
    default boolean optional() { return false; }
    default boolean zeroMinimum() { return amount() == 0; }
    default boolean transformsInput() { return false; }
    default String displayAmount() { return Long.toString(amount()); }
    /** Optional stable discriminator for stacks sharing the same resource type. */
    default String displayKey() { return ""; }
    /** A translation key or plain text for a missing input or blocked output. */
    default String diagnosticName() { return displayKey(); }
    S withAmount(long amount);
    boolean sameKey(S other);
    /** Exact requirements precede wildcard and dictionary matches when spending a shared balance. */
    default int specificity() { return 2; }
}
