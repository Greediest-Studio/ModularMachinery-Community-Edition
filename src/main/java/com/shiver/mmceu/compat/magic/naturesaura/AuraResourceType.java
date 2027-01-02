package com.shiver.mmceu.compat.magic.naturesaura;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public final class AuraResourceType implements ResourceType<String, AuraResourceType.Cost, AuraResourceType.Handler> {
    public static final String KEY = "aura";
    public static final AuraResourceType INSTANCE = new AuraResourceType();
    private static final ResourceLocation ID = new ResourceLocation(MMCEUConstants.MODID, "aura");

    public interface Handler extends ResourceHandler, ResourceHandler.Gauge, ChangeSource {
        int storedAura();

        int maxAura();

        int drainBuffered(int amount, boolean simulate);

        int storeBuffered(int amount, boolean simulate);

        boolean canForceDrain();

        @Nullable
        default Object forceDrainWorldAt(int amount) {
            forceDrainWorld(amount);
            return null;
        }

        void forceDrainWorld(int amount);

        default void forceRestoreWorldAt(int amount, @Nullable Object spot) {
            forceRestoreWorld(amount);
        }

        void forceRestoreWorld(int amount);

        /** Single-pool handlers can undo by amount. Spatial handlers must capture the actual destination. */
        default Runnable storeWorldWithUndo(int amount) {
            forceRestoreWorldAt(amount, null);
            return () -> forceDrainWorldAt(amount);
        }
    }

    private AuraResourceType() {}

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public Class<Handler> handlerClass() {
        return Handler.class;
    }

    public Cost cost(int amount, boolean force) {
        return new Cost(amount, force);
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final int amount;
        public final boolean force;

        public Cost(int amount, boolean force) {
            if (amount < 0) {
                throw new IllegalArgumentException("Aura amount must be >= 0");
            }
            this.amount = amount;
            this.force = force;
        }

        @Override
        public String diagnosticName() {
            return "craftcheck.failure.mmceu.aura.input";
        }

        @Override
        public String displayKey() {
            return force ? "aura(force)" : "aura";
        }

        @Override
        public long amount() {
            return amount;
        }

        @Override
        public Cost withAmount(long next) {
            return new Cost((int) Math.min(Integer.MAX_VALUE, ResourceAmounts.nonNegative(next)), force);
        }

        @Override
        public boolean sameKey(Cost other) {
            return force == other.force;
        }
    }

    private static final class Ledger extends BaseLedger<String, Cost> {
        private long bufferedTotal;
        private boolean hasForceCapable;
        private Ledger shared;

        @Override
        public boolean supportsSharedInputs() {
            return true;
        }

        @Override
        public Ledger sharedInputs() {
            return shared;
        }

        @Override
        public void shareInputs(BaseLedger<String, Cost> suffix) {
            Ledger inputs = (Ledger) suffix;
            if (inputs == this || inputs.shared != null) {
                throw new IllegalArgumentException("Nested shared ledger");
            }
            shared = inputs;
        }

        @Override
        public void copyLocalTo(BaseLedger<String, Cost> target) {
            Ledger copy = (Ledger) target;
            if (copy == this) return;
            copySourcesTo(copy);
            copy.bufferedTotal = ResourceAmounts.add(copy.bufferedTotal, bufferedTotal);
            copy.hasForceCapable |= hasForceCapable;
        }

        void add(Handler handler) {
            if (include(handler)) {
                bufferedTotal = ResourceAmounts.add(bufferedTotal, Math.max(0, handler.storedAura()));
                hasForceCapable |= handler.canForceDrain();
            }
        }

        @Override
        public int localKeyCount() {
            return (bufferedTotal > 0 || hasForceCapable) ? 1 : 0;
        }

        @Override
        public String localKey(int index) {
            return KEY;
        }

        @Override
        public void clear() {
            super.clear();
            bufferedTotal = 0L;
            hasForceCapable = false;
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return bufferedTotal == 0L && !hasForceCapable && (shared == null || shared.isEmpty());
        }

        boolean canForce() {
            return hasForceCapable || (shared != null && shared.canForce());
        }

        @Override
        public long available(String key) {
            long total = bufferedTotal;
            return shared == null ? total : ResourceAmounts.add(total, shared.available(key));
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            copy.bufferedTotal = ResourceAmounts.add(copy.bufferedTotal, bufferedTotal);
            copy.hasForceCapable |= hasForceCapable;
            if (shared != null) {
                copy.bufferedTotal = ResourceAmounts.add(copy.bufferedTotal, shared.bufferedTotal);
                copy.hasForceCapable |= shared.hasForceCapable;
            }
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            if (shared != null) {
                bufferedTotal = ResourceAmounts.add(bufferedTotal, shared.bufferedTotal);
                hasForceCapable |= shared.hasForceCapable;
                shared = null;
            }
            long need = ResourceAmounts.required(cost.amount, parallel);
            if (need < 0) {
                return false;
            }
            if (need <= bufferedTotal) {
                bufferedTotal -= need;
                return true;
            }
            if (cost.force && hasForceCapable) {
                bufferedTotal = 0L;
                return true;
            }
            return false;
        }
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(Handler handler) {
        return true;
    }

    @Override
    public void collectIndexKeys(Cost cost, Consumer<String> sink) {
        sink.accept(KEY);
    }

    @Override
    public ResourceLedgerView<String, Cost> createLedgerView() {
        return new Ledger();
    }

    @Override
    public void accumulateIntoLedger(Handler handler, ResourceLedgerView<String, Cost> view) {
        ((Ledger) view).add(handler);
    }

    @Override
    public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<String, Cost> view) {
        if (cap <= 0 || cost.amount == 0) {
            return Math.max(cap, 0);
        }
        Ledger ledger = (Ledger) view;
        if (cost.force && ledger.canForce()) {
            return cap;
        }
        return ResourceAmounts.parallel(ledger.available(KEY), cost.amount, cap);
    }

    @Override
    public int computeMaxOutputParallel(Cost cost, int cap, List<Handler> handlers) {
        if (cap <= 0 || cost.amount == 0) {
            return Math.max(cap, 0);
        }
        if (cost.force && !handlers.isEmpty()) {
            return cap;
        }
        long room = 0L;
        for (Handler h : handlers) {
            room = ResourceAmounts.add(room, Math.max(0, h.maxAura() - h.storedAura()));
        }
        return ResourceAmounts.parallel(room, cost.amount, cap);
    }

    @Override
    public boolean reserveInput(Cost cost, int parallel, List<Handler> handlers, TransactionLog tx) {
        tx.requireOpen();
        long required = ResourceAmounts.required(cost.amount, parallel);
        if (required < 0) {
            tx.rollback();
            return false;
        }
        if (required == 0L) {
            return true;
        }
        // Pass 1: drain buffered aura across ALL handlers before forcing world drain
        long remaining = required;
        Handler forceHandler = null;
        for (Handler handler : handlers) {
            if (forceHandler == null && handler.canForceDrain()) {
                forceHandler = handler;
            }
            if (remaining <= 0L) {
                continue;
            }
            Pending pending = tx.find(handler, Pending.class);
            if (pending == null) {
                tx.record(pending = new Pending(handler));
            }
            int fromBuf = (int) Math.min(remaining, Math.max(0, pending.projected));
            if (fromBuf > 0) {
                pending.projected -= fromBuf;
                pending.bufferDelta -= fromBuf;
                remaining -= fromBuf;
            }
        }
        // Pass 2: if force=true and deficit remains, stage world drain on a force-capable handler
        if (remaining > 0L && cost.force && forceHandler != null && remaining <= Integer.MAX_VALUE) {
            Pending pending = tx.find(forceHandler, Pending.class);
            if (pending == null) {
                tx.record(pending = new Pending(forceHandler));
            }
            if (pending.forceWorldDrain <= Integer.MAX_VALUE - remaining) {
                pending.forceWorldDrain += (int) remaining;
                remaining = 0L;
            }
        }
        if (remaining == 0L) {
            return true;
        }
        tx.rollback();
        return false;
    }

    @Override
    public boolean reserveOutput(Cost cost, int parallel, List<Handler> handlers, TransactionLog tx) {
        tx.requireOpen();
        if (stageOutput(cost, parallel, handlers, tx)) return true;
        tx.rollback();
        return false;
    }

    @Override
    public boolean reserveAvailableOutput(Cost cost, int cap, List<Handler> handlers, TransactionLog tx) {
        tx.requireOpen();
        stageOutput(cost, cap, handlers, tx);
        return true;
    }

    private boolean stageOutput(Cost cost, int parallel, List<Handler> handlers, TransactionLog tx) {
        long remaining = ResourceAmounts.required(cost.amount, parallel);
        if (remaining < 0L) return false;
        for (Handler handler : handlers) {
            if (remaining <= 0L) {
                break;
            }
            Pending pending = tx.find(handler, Pending.class);
            if (pending == null) {
                tx.record(pending = new Pending(handler));
            }
            int room = Math.max(0, handler.maxAura() - pending.projected);
            int moved = (int) Math.min(remaining, room);
            if (moved > 0) {
                pending.projected += moved;
                pending.bufferDelta += moved;
                remaining -= moved;
            }
        }
        if (remaining > 0L && cost.force && !handlers.isEmpty() && remaining <= Integer.MAX_VALUE) {
            Handler first = handlers.get(0);
            Pending pending = tx.find(first, Pending.class);
            if (pending == null) {
                tx.record(pending = new Pending(first));
            }
            if (pending.forceWorldStore <= Integer.MAX_VALUE - remaining) {
                pending.forceWorldStore += (int) remaining;
                remaining = 0L;
            }
        }
        return remaining == 0L;
    }

    private static final class Pending implements TransactionLog.Action {
        private final Handler handler;
        private final long expectedRevision;
        private int projected;
        private int bufferDelta;
        private int forceWorldDrain;
        private int forceWorldStore;
        private boolean bufferApplied;
        private boolean worldDrainApplied;

        @Nullable
        private Runnable undoWorldStore;

        @Nullable
        private Object drainedSpot;

        Pending(Handler handler) {
            this.handler = handler;
            this.expectedRevision = handler.getRevision();
            this.projected = handler.storedAura();
        }

        @Override
        public Object owner() {
            return handler;
        }

        @Override
        public void validate() {
            if (handler.getRevision() != expectedRevision) {
                throw new TransactionLog.TransferRejected("Aura buffer changed during reservation");
            }
            if (bufferDelta > 0 && handler.storeBuffered(bufferDelta, true) != bufferDelta) {
                throw new TransactionLog.TransferRejected("Aura output buffer full");
            }
            if (bufferDelta < 0 && handler.drainBuffered(-bufferDelta, true) != -bufferDelta) {
                throw new TransactionLog.TransferRejected("Aura input buffer insufficient");
            }
        }

        @Override
        public void commit() {
            validate();
            if (bufferDelta > 0) {
                int stored = handler.storeBuffered(bufferDelta, false);
                if (stored != bufferDelta) {
                    if (stored > 0) {
                        handler.drainBuffered(stored, false);
                    }
                    throw new TransactionLog.TransferRejected("Incomplete aura store");
                }
                bufferApplied = true;
            } else if (bufferDelta < 0) {
                int drained = handler.drainBuffered(-bufferDelta, false);
                if (drained != -bufferDelta) {
                    if (drained > 0) {
                        handler.storeBuffered(drained, false);
                    }
                    throw new TransactionLog.TransferRejected("Incomplete aura drain");
                }
                bufferApplied = true;
            }
            if (forceWorldDrain > 0) {
                drainedSpot = handler.forceDrainWorldAt(forceWorldDrain);
                worldDrainApplied = true;
            }
            if (forceWorldStore > 0) {
                undoWorldStore = handler.storeWorldWithUndo(forceWorldStore);
            }
        }

        @Override
        public void rollback() {
            if (undoWorldStore != null) {
                undoWorldStore.run();
                undoWorldStore = null;
            }
            if (worldDrainApplied && forceWorldDrain > 0) {
                handler.forceRestoreWorldAt(forceWorldDrain, drainedSpot);
                worldDrainApplied = false;
                drainedSpot = null;
            }
            if (bufferApplied) {
                if (bufferDelta > 0) {
                    handler.drainBuffered(bufferDelta, false);
                } else if (bufferDelta < 0) {
                    handler.storeBuffered(-bufferDelta, false);
                }
                bufferApplied = false;
            }
        }
    }

    @Override
    public void writeStack(ByteBuf buf, Cost cost) {
        PacketBufUtil.writeVarLong(buf, cost.amount);
        buf.writeBoolean(cost.force);
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        return new Cost((int) PacketBufUtil.readVarLong(buf), buf.readBoolean());
    }

    @Override
    public ResourceTopFormatter<Handler> topFormatter() {
        return (handler, out) ->
                out.accept(loc("jei.mmceu.aura") + " " + handler.storedAura() + "/" + handler.maxAura());
    }
}
