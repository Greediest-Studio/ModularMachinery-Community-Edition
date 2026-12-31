package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.energy.IEnergyStorage;

public final class EnergyResourceType
        extends BaseResourceType<ResourceLocation, EnergyRequirementStack, IEnergyStorage> {
    public EnergyResourceType() {
        super("energy", IEnergyStorage.class);
    }

    public EnergyResourceType(ResourceLocation id) {
        super(id, IEnergyStorage.class);
    }

    @Override
    public com.shiver.mmceu.api.resource.ResourceTopFormatter<IEnergyStorage> topFormatter() {
        return (h, out) -> {
            if (h instanceof com.shiver.mmceu.hatch.storage.LongEnergyStorage buffer) {
                out.accept(buffer.getEnergyLong() + "/" + buffer.getCapacityLong() + " FE");
            } else {
                out.accept(h.getEnergyStored() + "/" + h.getMaxEnergyStored() + " FE");
            }
        };
    }

    @Override
    protected long amount(EnergyRequirementStack stack) {
        return stack.amount();
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(IEnergyStorage handler) {
        return handler instanceof com.shiver.mmceu.hatch.storage.LongEnergyStorage;
    }

    @Override
    public void collectIndexKeys(EnergyRequirementStack stack, Consumer<ResourceLocation> sink) {
        sink.accept(id());
    }

    @Override
    public EnergyLedger createLedgerView() {
        return new EnergyLedger(id());
    }

    @Override
    public void accumulateIntoLedger(
            IEnergyStorage handler, ResourceLedgerView<ResourceLocation, EnergyRequirementStack> view) {
        EnergyLedger ledger = (EnergyLedger) view;
        ledger.requireKey(id());
        if (ledger.include(handler) && reversible(handler)) {
            ledger.add(transfer(handler, false, Long.MAX_VALUE, true));
        }
    }

    private static boolean reversible(IEnergyStorage handler) {
        return handler instanceof LongEnergyStorage || (handler.canReceive() && handler.canExtract());
    }

    @Override
    public int computeMaxInputParallel(
            EnergyRequirementStack cost, int cap, ResourceLedgerView<ResourceLocation, EnergyRequirementStack> ledger) {
        return ResourceAmounts.parallel(ledger.available(id()), cost.amount(), cap);
    }

    public boolean reserveEnergy(
            EnergyRequirementStack stack,
            long unit,
            int parallel,
            List<IEnergyStorage> handlers,
            boolean output,
            TransactionLog tx) {
        return reserveAmount(stack, ResourceAmounts.required(unit, parallel), handlers, output, tx);
    }

    private static long stored(IEnergyStorage handler) {
        return handler instanceof LongEnergyStorage
                ? ((LongEnergyStorage) handler).getEnergyLong()
                : handler.getEnergyStored();
    }

    private static long transfer(IEnergyStorage handler, boolean output, long amount, boolean simulate) {
        if (handler instanceof LongEnergyStorage) {
            LongEnergyStorage nativeStorage = (LongEnergyStorage) handler;
            return output
                    ? nativeStorage.receiveEnergyLong(amount, simulate)
                    : nativeStorage.extractEnergyLong(amount, simulate);
        }
        int request = ResourceAmounts.narrow(amount);
        return output ? handler.receiveEnergy(request, simulate) : handler.extractEnergy(request, simulate);
    }

    @Override
    protected long stage(
            IEnergyStorage handler, EnergyRequirementStack stack, long requested, boolean output, TransactionLog tx) {
        if (!reversible(handler)) {
            return 0;
        }
        EnergyAction action = tx.find(handler, EnergyAction.class);
        if (action == null) {
            action = new EnergyAction(handler);
            tx.record(action);
        }
        long reserved = output ? action.incoming : action.outgoing;
        long simulated = transfer(handler, output, ResourceAmounts.add(reserved, requested), true);
        long added = Math.max(0, simulated - reserved);
        if (output) {
            action.incoming += added;
        } else {
            action.outgoing += added;
        }
        return added;
    }

    /** One deterministic per-tick line, bound to a single execution slot on the server thread. */
    public static java.util.function.BooleanSupplier bindNativeTick(List<?> handlers, boolean output, long amount) {
        if (output && handlers.size() == 1 && handlers.get(0) instanceof LongEnergyStorage target) {
            return () -> produceExact(target, amount);
        }
        EnergyAction[] actions = new EnergyAction[handlers.size()];
        for (int i = 0; i < actions.length; i++) {
            if (!(handlers.get(i) instanceof LongEnergyStorage storage)) return null;
            for (int j = 0; j < i; j++) if (actions[j].handler == storage) return null;
            actions[i] = new EnergyAction(storage);
        }
        TransactionLog log = new TransactionLog();
        return () -> {
            long remaining = amount;
            log.requireOpen();
            try {
                for (EnergyAction action : actions) {
                    action.reset();
                    long moved = transfer(action.handler, output, remaining, true);
                    if (output) action.incoming = moved;
                    else action.outgoing = moved;
                    log.record(action);
                    remaining -= moved;
                    if (remaining == 0) {
                        log.commit();
                        return true;
                    }
                }
                return false;
            } finally {
                log.clear();
            }
        };
    }

    private static boolean produceExact(LongEnergyStorage target, long amount) {
        // Simulation and transfer run back-to-back on the server thread. A change listener can
        // throw after the write, so preserve the same rollback semantics as the multi-hatch log.
        if (target.receiveEnergyLong(amount, true) != amount) return false;
        long before = target.getEnergyLong();
        try {
            target.receiveEnergyLong(amount, false);
            return true;
        } catch (RuntimeException | Error failure) {
            try {
                target.setEnergyLong(before);
            } catch (RuntimeException | Error rollback) {
                if (failure != rollback) failure.addSuppressed(rollback);
            }
            throw failure;
        }
    }

    private static final class EnergyAction implements TransactionLog.Action {
        private final IEnergyStorage handler;
        private long before;
        private long incoming, outgoing;
        private boolean started;

        EnergyAction(IEnergyStorage handler) {
            this.handler = handler;
            reset();
        }

        void reset() {
            before = stored(handler);
            incoming = outgoing = 0;
            started = false;
        }

        @Override
        public Object owner() {
            return handler;
        }

        @Override
        public void validate() {
            check(stored(handler) == before);
            if (outgoing > 0) {
                check(transfer(handler, false, outgoing, true) == outgoing);
            }
            if (incoming > 0) {
                check(transfer(handler, true, incoming, true) == incoming);
            }
        }

        @Override
        public void commit() {
            validate();
            started = true;
            if (outgoing > 0) {
                check(transfer(handler, false, outgoing, false) == outgoing);
            }
            if (incoming > 0) {
                check(transfer(handler, true, incoming, false) == incoming);
            }
        }

        @Override
        public void rollback() {
            if (!started) {
                return;
            }
            if (handler instanceof LongEnergyStorage) {
                ((LongEnergyStorage) handler).setEnergyLong(before);
                return;
            }
            long delta = stored(handler) - before;
            while (delta != 0) {
                long restored = transfer(handler, delta < 0, Math.abs(delta), false);
                check(restored > 0 && restored <= Math.abs(delta));
                delta += delta < 0 ? restored : -restored;
            }
            check(stored(handler) == before);
        }
    }

    @Override
    public void writeStack(ByteBuf buf, EnergyRequirementStack stack) {
        PacketBufUtil.writeVarLong(buf, stack.amount());
        buf.writeBoolean(stack.perTick());
    }

    @Override
    public EnergyRequirementStack readStack(ByteBuf buf) {
        return new EnergyRequirementStack(PacketBufUtil.readVarLong(buf), buf.readBoolean());
    }
}
