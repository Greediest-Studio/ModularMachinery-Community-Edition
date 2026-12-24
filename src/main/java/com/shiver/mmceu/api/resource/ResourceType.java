package com.shiver.mmceu.api.resource;

import com.google.gson.JsonObject;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Consumer;

/** One transaction spans all resource types participating in a single operation. */
public interface ResourceType<K, S, H> {
    ResourceLocation id();

    Class<H> handlerClass();

    void collectIndexKeys(S requirementStack, Consumer<K> keySink);

    ResourceLedgerView<K, S> createLedgerView();

    void accumulateIntoLedger(H handler, ResourceLedgerView<K, S> ledger);

    int computeMaxInputParallel(S costPerOp, int cap, ResourceLedgerView<K, S> ledger);

    int computeMaxOutputParallel(S outPerOp, int cap, List<H> outputHandlers);

    /** Test all outputs against the same reservations, including competition for empty slots. */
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
            if (fits) low = mid;
            else high = mid - 1;
        }
        return low;
    }

    /** Stage only. A failed reservation aborts the entire log, including earlier resources. */
    boolean reserveInput(S costPerOp, int parallel, List<H> inputHandlers, TransactionLog tx);

    boolean reserveOutput(S outPerOp, int parallel, List<H> outputHandlers, TransactionLog tx);

    default void commit(TransactionLog tx) { tx.commit(); }

    default void rollback(TransactionLog tx) { tx.rollback(); }

    S deserializeFromJson(JsonObject json);

    void writeStack(ByteBuf buf, S stack);

    S readStack(ByteBuf buf);

    @Nullable
    default ResourceJeiRenderer<S> jeiRenderer() { return null; }

    @Nullable
    default ResourceTopFormatter<H> topFormatter() { return null; }
}
