package com.shiver.mmceu.api.resource;

public interface ResourceLedgerView<K, S> {
    void clear();

    boolean isEmpty();

    long available(K key);

    void copyResidualsTo(ResourceLedgerView<K, S> scratch);

    boolean tryDeduct(S costPerOp, int parallel);
}
