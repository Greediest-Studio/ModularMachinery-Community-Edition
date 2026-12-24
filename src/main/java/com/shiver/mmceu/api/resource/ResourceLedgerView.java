package com.shiver.mmceu.api.resource;

/** Mutable, thread-confined inventory totals. Keys are for indexing, a stack may refine a key with NBT. */
public interface ResourceLedgerView<K, S> {
    void clear();

    boolean isEmpty();

    long available(K key);

    /** Replace the scratch balances, keeping the original independent of subsequent deductions. */
    void copyResidualsTo(ResourceLedgerView<K, S> scratch);

    /** On failure leave every balance unchanged. */
    boolean tryDeduct(S costPerOp, int parallel);
}
