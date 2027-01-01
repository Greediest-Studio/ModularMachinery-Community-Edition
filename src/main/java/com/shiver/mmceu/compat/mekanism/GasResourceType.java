package com.shiver.mmceu.compat.mekanism;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.resource.BaseResourceType;
import com.shiver.mmceu.hatch.resource.CycleResource;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import io.netty.buffer.ByteBuf;
import java.util.function.Consumer;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import net.minecraft.nbt.NBTTagCompound;

public final class GasResourceType extends BaseResourceType<Gas, GasRequirementStack, FlatGasStorage>
        implements CycleResource<FlatGasStorage, GasRequirementStack> {
    public GasResourceType() {
        super("gas", FlatGasStorage.class);
    }

    static FlatGasStorage view(FlatGasStorage storage, TransactionLog tx) {
        Reservation action = tx == null ? null : tx.find(storage, Reservation.class);
        return action == null ? storage : action.working;
    }

    @Override
    public void debits(FlatGasStorage handler, TransactionLog tx, Debits out) {
        Reservation action = tx.find(handler, Reservation.class);
        if (action == null) {
            return;
        }
        for (int i = 0; i < handler.getTankCount(); i++) {
            Gas before = handler.gasAt(i);
            if (before == null) {
                continue;
            }
            int used = handler.amountAt(i) - action.working.amountAt(i);
            if (used > 0) {
                out.add(i, new GasRequirementStack(before, 1), used);
            }
        }
    }

    @Override
    public NBTTagCompound writeKey(GasRequirementStack stack) {
        NBTTagCompound key = new NBTTagCompound();
        key.setString("Gas", stack.gas().getName());
        return key;
    }

    @Override
    public GasRequirementStack readKey(NBTTagCompound tag) {
        Gas gas = GasRegistry.getGas(tag.getString("Gas"));
        return gas == null ? null : new GasRequirementStack(gas, 1);
    }

    @Override
    public int restore(FlatGasStorage handler, int slot, GasRequirementStack stack, int amount, TransactionLog tx) {
        if (slot < 0 || slot >= handler.getTankCount()) {
            return 0;
        }
        Reservation action = tx.find(handler, Reservation.class);
        if (action == null) {
            action = new Reservation(handler, tx);
            tx.record(action);
        }
        int moved = action.working.fillTank(slot, stack.gas(), amount);
        if (moved != 0 || !handler.isOneGasOneSlot()) {
            return moved;
        }
        for (int i = 0; i < handler.getTankCount(); i++) {
            if (i != slot && action.working.gasAt(i) == stack.gas()) {
                return action.working.fillTank(i, stack.gas(), amount);
            }
        }
        return 0;
    }

    @Override
    public ResourceTopFormatter<FlatGasStorage> topFormatter() {
        return (h, out) -> {
            for (int i = 0; i < h.getTankCount(); i++) {
                GasStack s = h.getTank(i);
                out.accept((s == null ? "Gas 0" : s.getGas().getName() + " " + s.amount) + "/" + h.getCapacity());
            }
        };
    }

    @Override
    protected long amount(GasRequirementStack stack) {
        return stack.amount();
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(FlatGasStorage handler) {
        return true;
    }

    @Override
    public void collectIndexKeys(GasRequirementStack stack, Consumer<Gas> sink) {
        sink.accept(stack.gas());
    }

    @Override
    public GasLedger createLedgerView() {
        return new GasLedger();
    }

    @Override
    public void accumulateIntoLedger(FlatGasStorage handler, ResourceLedgerView<Gas, GasRequirementStack> view) {
        ((GasLedger) view).accumulate(handler);
    }

    @Override
    public int computeMaxInputParallel(
            GasRequirementStack stack, int cap, ResourceLedgerView<Gas, GasRequirementStack> view) {
        return ResourceAmounts.parallel(view.available(stack.gas()), stack.amount(), cap);
    }

    @Override
    protected long stage(
            FlatGasStorage storage, GasRequirementStack stack, long requested, boolean output, TransactionLog tx) {
        Reservation action = tx.find(storage, Reservation.class);
        if (action == null) {
            action = new Reservation(storage, tx);
            tx.record(action);
        }
        return action.stage(stack.gas(), requested, output, tx);
    }

    private static final class Reservation implements TransactionLog.Action {
        private final FlatGasStorage storage, working;
        private final long revision;
        private GasLedger inputs;
        private boolean installed;

        Reservation(FlatGasStorage storage, TransactionLog tx) {
            this.storage = storage;
            revision = storage.getRevision();
            working = storage.fork(tx);
        }

        long stage(Gas gas, long requested, boolean output, TransactionLog tx) {
            if (output) {
                Object lock = storage.exclusiveLock();
                if (lock != null && !tx.isExclusiveAvailable(lock, storage)) {
                    return 0;
                }
                long moved = working.fill(gas, requested, true);
                if (moved > 0 && lock != null) {
                    tx.claimExclusive(lock, storage);
                }
                return moved;
            }
            if (inputs == null) {
                inputs = new GasLedger();
                storage.accumulate(inputs);
            }
            long moved = working.drain(gas, Math.min(requested, inputs.available(gas)), true);
            inputs.deduct(gas, moved);
            return moved;
        }

        @Override
        public Object owner() {
            return storage;
        }

        @Override
        public void validate() {
            if (storage.getRevision() != revision) {
                throw new IllegalStateException("Gas storage changed during reservation");
            }
        }

        @Override
        public void commit() {
            validate();
            installed = true;
            storage.swapContents(working);
        }

        @Override
        public void rollback() {
            if (installed) {
                storage.swapContents(working);
            }
        }
    }

    private static Gas resolve(String name) {
        Gas gas = GasRegistry.getGas(name);
        if (gas == null) {
            throw new IllegalArgumentException("Unknown gas " + name);
        }
        return gas;
    }

    @Override
    public void writeStack(ByteBuf buf, GasRequirementStack stack) {
        PacketBufUtil.writeUtf8(buf, stack.gas().getName());
        PacketBufUtil.writeVarLong(buf, stack.amount());
    }

    @Override
    public GasRequirementStack readStack(ByteBuf buf) {
        return new GasRequirementStack(resolve(PacketBufUtil.readUtf8(buf)), PacketBufUtil.readVarLong(buf));
    }
}
