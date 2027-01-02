package com.shiver.mmceu.compat.magic.thaumcraft;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.resource.BaseResourceType;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

public final class AspectResourceType extends BaseResourceType<Aspect, AspectResourceType.Cost, AspectList> {
    public static final AspectResourceType INSTANCE = new AspectResourceType();

    /**
     * Marker contract for {@link AspectList} subclasses whose mutations reliably advance their
     * {@link ResourceHandler#getRevision()} and notify their {@link ChangeSource} listener.
     */
    public interface TrackedAspectHandler extends ResourceHandler, ChangeSource {}

    /**
     * Contract for locally buffered aspect outputs (e.g. Thaumcraft jar hatches and ME Essentia
     * output buffers) that control full-buffer blocking and optional overflow handling.
     */
    public interface ManagedOutput extends TrackedAspectHandler, ResourceHandler.Gauge {
        boolean blocksOnFull();

        /** Random spills are released from the tank over subsequent ticks. */
        default boolean buffersOverflow() {
            return false;
        }

        /** Immediate spills are accounted separately from amounts reserved for storage. */
        default float spill(Aspect aspect, long amount) {
            return 0.0F;
        }

        default void batchChanges(Runnable action) {
            action.run();
        }

        default void drainPollutedOverflow(float flux) {}

        void notifyRestored();
    }

    /**
     * Contract for network-backed aspect input handlers (such as AE2 / Thaumic Energistics ME
     * Essentia input buses) that expose a synchronized snapshot for lock-free ledger queries and
     * perform live SIMULATE validation + MODULATE extraction during transaction commit.
     */
    public interface NetworkInput extends TrackedAspectHandler {
        boolean isNetworkOnline();

        /**
         * Identity token for the backing external supply so multiple buses on the same network are
         * never double-counted in ledgers or double-spent within a single transaction.
         */
        Object sharedSupplyKey();

        long snapshotAmount(Aspect aspect);

        /** A stable, immutable view of positive external balances, safe to retain in frozen ledgers. */
        Map<Aspect, Long> networkSnapshot();

        long simulateExtract(Aspect aspect, long amount);

        long modulateExtract(Aspect aspect, long amount);

        long modulateRestore(Aspect aspect, long amount);

        AspectRefundBuffer refunds();

        /** Called once per shared supply, including debits made via other participants. */
        void applyDebits(Object key, Map<Aspect, Long> debits);

        void reconcile(Object key, @Nullable Aspect rejected, long maxExtractable);
    }

    private AspectResourceType() {
        super("aspect", AspectList.class);
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final Aspect aspect;
        private final long amount;

        public Cost(Aspect aspect, long amount) {
            this.aspect = Objects.requireNonNull(aspect);
            this.amount = ResourceAmounts.nonNegative(amount);
        }

        @Override
        public String diagnosticName() {
            return "tc.aspect." + aspect.getTag();
        }

        @Override
        public String displayKey() {
            return aspect.getTag();
        }

        @Override
        public long amount() {
            return amount;
        }

        @Override
        public Cost withAmount(long value) {
            return new Cost(aspect, value);
        }

        @Override
        public boolean sameKey(Cost other) {
            return aspect == other.aspect;
        }
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(AspectList handler) {
        // A plain AspectList exposes a mutable map with no change notifications.
        return handler instanceof TrackedAspectHandler;
    }

    @Override
    protected long amount(Cost cost) {
        return cost.amount;
    }

    @Override
    public void collectIndexKeys(Cost cost, Consumer<Aspect> sink) {
        sink.accept(cost.aspect);
    }

    @Override
    public ResourceLedgerView<Aspect, Cost> createLedgerView() {
        return new AspectLedger();
    }

    @Override
    public void accumulateIntoLedger(AspectList h, ResourceLedgerView<Aspect, Cost> view) {
        ((AspectLedger) view).add(h);
    }

    @Override
    public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<Aspect, Cost> view) {
        return ResourceAmounts.parallel(view.available(cost.aspect), cost.amount, cap);
    }

    @Override
    protected long plan(Cost cost, long target, List<AspectList> handlers, boolean output, TransactionLog tx) {
        long left = target;
        // A local refund must be consumed once, independently of shared network deduplication.
        if (!output) {
            for (int i = 0; i < handlers.size() && left > 0; i++) {
                if (handlers.get(i) instanceof NetworkInput net
                        && !net.refunds().isEmpty()
                        && net.isNetworkOnline()) {
                    left -= net.refunds().reserve(cost.aspect, left, tx);
                }
            }
        }
        if (left > 0) left -= super.plan(cost, left, handlers, output, tx);
        if (output && left > 0) {
            for (int i = 0; i < handlers.size() && left > 0; i++) {
                AspectList handler = handlers.get(i);
                if (handler instanceof ManagedOutput managed && !managed.blocksOnFull()) {
                    left -= AspectTransfer.of(handler, tx).overflow(managed, cost.aspect, left);
                }
            }
        }
        return target - left;
    }

    @Override
    protected long stage(AspectList handler, Cost cost, long requested, boolean output, TransactionLog tx) {
        if (handler instanceof NetworkInput net) {
            return output ? 0L : AspectNetworkTransfer.reserve(net, cost.aspect, requested, tx);
        }
        return AspectTransfer.of(handler, tx).stage(cost.aspect, requested, output);
    }

    @Override
    public com.shiver.mmceu.api.resource.ResourceTopFormatter<AspectList> topFormatter() {
        return (list, out) -> list.aspects.forEach((aspect, amount) -> {
            if (aspect != null && amount > 0) {
                out.accept(com.shiver.mmceu.compat.top.TopLang.loc("tc.aspect." + aspect.getTag()) + " ×" + amount);
            }
        });
    }

    @Override
    public void writeStack(ByteBuf buf, Cost cost) {
        PacketBufUtil.writeUtf8(buf, cost.aspect.getTag());
        PacketBufUtil.writeVarLong(buf, cost.amount);
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        return new Cost(Aspect.getAspect(PacketBufUtil.readUtf8(buf)), PacketBufUtil.readVarLong(buf));
    }
}
