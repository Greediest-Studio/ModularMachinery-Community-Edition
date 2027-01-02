package com.shiver.mmceu.api.resource;

import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public interface ResourceType<K, S, H> {
    ResourceLocation id();

    Class<H> handlerClass();

    void collectIndexKeys(S requirementStack, Consumer<K> keySink);

    ResourceLedgerView<K, S> createLedgerView();

    /** Opt in only if detached ledger copies are reusable and input estimates depend solely on them. */
    default boolean reusableInputSnapshots() {
        return false;
    }

    /** True if every change to this handler's input ledger advances its ResourceHandler revision. */
    default boolean tracksInputRevision(H handler) {
        return false;
    }

    void accumulateIntoLedger(H handler, ResourceLedgerView<K, S> ledger);

    int computeMaxInputParallel(S costPerOp, int cap, ResourceLedgerView<K, S> ledger);

    int computeMaxOutputParallel(S outPerOp, int cap, List<H> outputHandlers);

    default int computeMaxOutputParallel(List<S> outputs, int cap, List<H> handlers) {
        int low = 0, high = Math.max(0, cap);
        TransactionLog probe = new TransactionLog();
        while (low < high) {
            int mid = low + (int) (((long) high - low + 1) / 2);
            boolean fits = true;
            try {
                for (S output : outputs) {
                    if (!reserveOutput(output, mid, handlers, probe)) {
                        fits = false;
                        break;
                    }
                }
            } finally {
                probe.clear();
            }
            if (fits) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return low;
    }

    boolean reserveInput(S costPerOp, int parallel, List<H> inputHandlers, TransactionLog tx);

    boolean reserveOutput(S outPerOp, int parallel, List<H> outputHandlers, TransactionLog tx);

    /**
     * Stage optional output. Implementations with shared balances should override this fallback
     * to account for earlier reservations and leave excess output unstaged.
     * Return false if the transaction must be aborted.
     */
    default boolean reserveAvailableOutput(S stack, int cap, List<H> handlers, TransactionLog tx) {
        tx.requireOpen();
        int count = computeMaxOutputParallel(stack, cap, handlers);
        return count == 0 || reserveOutput(stack, count, handlers, tx);
    }

    default void commit(TransactionLog tx) {
        tx.commit();
    }

    default void rollback(TransactionLog tx) {
        tx.rollback();
    }

    void writeStack(ByteBuf buf, S stack);

    S readStack(ByteBuf buf);

    @Nullable
    default ResourceTopFormatter<H> topFormatter() {
        return null;
    }
}
