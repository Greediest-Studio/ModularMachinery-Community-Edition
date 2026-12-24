package com.shiver.mmceu.compat.mekanism;

import com.google.gson.JsonObject;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.resource.BaseResourceType;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import io.netty.buffer.ByteBuf;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;

import java.util.function.Consumer;

public final class GasResourceType extends BaseResourceType<Gas, GasRequirementStack, FlatGasStorage> {
    public GasResourceType() { super("gas", FlatGasStorage.class); }

    @Override public com.shiver.mmceu.api.resource.ResourceTopFormatter<FlatGasStorage> topFormatter() {
        return (h, out) -> {
            for (int i = 0; i < h.getTankCount(); i++) {
                mekanism.api.gas.GasStack s = h.getTank(i);
                out.accept((s == null ? "Gas 0" : s.getGas().getName() + " " + s.amount) + "/" + h.getCapacity());
            }
        };
    }

    @Override protected long amount(GasRequirementStack stack) { return stack.amount(); }
    @Override public void collectIndexKeys(GasRequirementStack stack, Consumer<Gas> sink) { sink.accept(stack.gas()); }
    @Override public GasLedger createLedgerView() { return new GasLedger(); }

    @Override
    public void accumulateIntoLedger(FlatGasStorage handler, ResourceLedgerView<Gas, GasRequirementStack> view) {
        ((GasLedger) view).accumulate(handler);
    }

    @Override
    public int computeMaxInputParallel(GasRequirementStack stack, int cap, ResourceLedgerView<Gas, GasRequirementStack> view) {
        return ResourceAmounts.parallel(view.available(stack.gas()), stack.amount(), cap);
    }

    @Override
    protected long stage(FlatGasStorage storage, GasRequirementStack stack, long requested, boolean output, TransactionLog tx) {
        Reservation action = tx.find(storage, Reservation.class);
        if (action == null) {
            action = new Reservation(storage);
            tx.record(action);
        }
        return action.stage(stack.gas(), requested, output);
    }

    private static final class Reservation implements TransactionLog.Action {
        private final FlatGasStorage storage, working;
        private final long revision;
        private GasLedger inputs;
        private boolean installed;

        Reservation(FlatGasStorage storage) {
            this.storage = storage;
            revision = storage.getRevision();
            working = storage.fork();
        }

        long stage(Gas gas, long requested, boolean output) {
            if (output) return working.fill(gas, requested, true);
            // Outputs staged in this transaction are never available as ingredients.
            if (inputs == null) {
                inputs = new GasLedger();
                storage.accumulate(inputs);
            }
            long moved = working.drain(gas, Math.min(requested, inputs.available(gas)), true);
            inputs.deduct(gas, moved);
            return moved;
        }

        @Override public Object owner() { return storage; }
        @Override public void validate() {
            if (storage.getRevision() != revision) throw new IllegalStateException("Gas storage changed during reservation");
        }

        @Override public void commit() {
            validate();
            installed = true; // A listener may fail after the swap.
            storage.swapContents(working);
        }

        @Override public void rollback() { if (installed) storage.swapContents(working); }
    }

    private static Gas resolve(String name) {
        Gas gas = GasRegistry.getGas(name);
        if (gas == null) throw new IllegalArgumentException("Unknown gas " + name);
        return gas;
    }

    public JsonObject serializeToJson(GasRequirementStack stack) {
        JsonObject json = new JsonObject();
        json.addProperty("gas", stack.gas().getName());
        json.addProperty("amount", stack.amount());
        return json;
    }

    @Override public GasRequirementStack deserializeFromJson(JsonObject json) {
        return new GasRequirementStack(resolve(json.get("gas").getAsString()), ResourceAmounts.read(json));
    }

    @Override public void writeStack(ByteBuf buf, GasRequirementStack stack) {
        PacketBufUtil.writeUtf8(buf, stack.gas().getName());
        PacketBufUtil.writeVarLong(buf, stack.amount());
    }

    @Override public GasRequirementStack readStack(ByteBuf buf) {
        return new GasRequirementStack(resolve(PacketBufUtil.readUtf8(buf)), PacketBufUtil.readVarLong(buf));
    }
}
