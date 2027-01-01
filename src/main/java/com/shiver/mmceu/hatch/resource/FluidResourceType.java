package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import io.netty.buffer.ByteBuf;
import java.util.function.Consumer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;

public final class FluidResourceType extends BaseResourceType<Fluid, FluidRequirementStack, IFluidHandler>
        implements CycleResource<IFluidHandler, FluidRequirementStack> {
    public FluidResourceType() {
        super("fluid", IFluidHandler.class);
    }

    public static FlatFluidStorage view(FlatFluidStorage storage, TransactionLog tx) {
        NativeAction action = tx == null ? null : tx.find(storage, NativeAction.class);
        return action == null ? storage : action.working;
    }

    @Override
    public void debits(IFluidHandler handler, TransactionLog tx, Debits out) {
        NativeAction action = tx.find(handler, NativeAction.class);
        if (action == null) {
            return;
        }
        for (int i = 0; i < action.storage.getTankCount(); i++) {
            FluidStack before = action.storage.getTankDirect(i);
            FluidStack after = action.working.getTankDirect(i);
            if (before == null) {
                continue;
            }
            int used = before.amount - (after == null ? 0 : after.amount);
            if (used > 0) {
                out.add(i, new FluidRequirementStack(before.getFluid(), before.tag, 1), used);
            }
        }
    }

    @Override
    public NBTTagCompound writeKey(FluidRequirementStack stack) {
        return stack.stack(1).writeToNBT(new NBTTagCompound());
    }

    @Override
    public FluidRequirementStack readKey(NBTTagCompound tag) {
        FluidStack stack = FluidStack.loadFluidStackFromNBT(tag);
        return stack == null ? null : new FluidRequirementStack(stack.getFluid(), stack.tag, 1);
    }

    @Override
    public int restore(IFluidHandler handler, int slot, FluidRequirementStack stack, int amount, TransactionLog tx) {
        if (!(handler instanceof FlatFluidStorage storage) || slot < 0 || slot >= storage.getTankCount()) {
            return 0;
        }
        NativeAction action = tx.find(handler, NativeAction.class);
        if (action == null) {
            action = new NativeAction(storage, tx);
            tx.record(action);
        }
        FluidStack product = stack.stack(amount);
        int moved = action.working.fillTank(slot, product, true);
        if (moved != 0 || !storage.isOneFluidOneSlot()) {
            return moved;
        }
        for (int i = 0; i < storage.getTankCount(); i++) {
            if (i != slot && product.isFluidEqual(action.working.getTankDirect(i))) {
                return action.working.fillTank(i, product, true);
            }
        }
        return 0;
    }

    @Override
    public ResourceTopFormatter<IFluidHandler> topFormatter() {
        return (h, out) -> {
            for (IFluidTankProperties tank : h.getTankProperties()) {
                FluidStack s = tank.getContents();
                out.accept((s == null ? "Empty 0" : s.getFluid().getName() + " " + s.amount) + "/" + tank.getCapacity()
                        + " mB");
            }
        };
    }

    @Override
    protected long amount(FluidRequirementStack stack) {
        return stack.amount();
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(IFluidHandler handler) {
        return handler instanceof FlatFluidStorage;
    }

    @Override
    public void collectIndexKeys(FluidRequirementStack stack, Consumer<Fluid> sink) {
        sink.accept(stack.fluid());
    }

    @Override
    public FluidLedger createLedgerView() {
        return new FluidLedger();
    }

    @Override
    public void accumulateIntoLedger(IFluidHandler handler, ResourceLedgerView<Fluid, FluidRequirementStack> view) {
        FluidLedger ledger = (FluidLedger) view;
        if (!ledger.include(handler)) {
            return;
        }
        if (handler instanceof FlatFluidStorage) {
            FlatFluidStorage nativeStorage = (FlatFluidStorage) handler;
            for (int i = 0; i < nativeStorage.getTankCount(); i++) {
                ledger.add(nativeStorage.getTankDirect(i));
            }
        } else {
            for (IFluidTankProperties tank : handler.getTankProperties()) {
                FluidStack stack = tank.getContents();
                if (stack != null && reversible(tank, stack)) {
                    ledger.add(stack);
                }
            }
        }
    }

    private static boolean reversible(IFluidTankProperties tank, FluidStack type) {
        return tank.canFill() && tank.canDrain() && tank.canFillFluidType(type) && tank.canDrainFluidType(type);
    }

    @Override
    public int computeMaxInputParallel(
            FluidRequirementStack cost, int cap, ResourceLedgerView<Fluid, FluidRequirementStack> ledger) {
        return ResourceAmounts.parallel(((FluidLedger) ledger).available(cost), cost.amount(), cap);
    }

    @Override
    protected long stage(
            IFluidHandler handler, FluidRequirementStack stack, long requested, boolean output, TransactionLog tx) {
        if (handler instanceof FlatFluidStorage) {
            NativeAction action = tx.find(handler, NativeAction.class);
            if (action == null) {
                action = new NativeAction((FlatFluidStorage) handler, tx);
                tx.record(action);
            }
            return action.stage(stack, requested, output, tx);
        }
        ForgePlan plan = tx.find(handler, ForgePlan.class);
        if (plan == null) {
            plan = new ForgePlan(handler);
            tx.record(plan);
        }
        return plan.stage(stack, ResourceAmounts.narrow(requested), output, tx);
    }

    private static int transfer(IFluidHandler handler, FluidStack stack, boolean output, boolean execute) {
        if (output) {
            return handler.fill(stack, execute);
        }
        FluidStack drained = handler.drain(stack, execute);
        if (drained == null) {
            return 0;
        }
        check(drained.isFluidEqual(stack));
        return drained.amount;
    }

    private static final class NativeAction implements TransactionLog.Action {
        private final FlatFluidStorage storage, working;
        private final long revision;
        private FluidLedger inputs;
        private boolean installed;

        NativeAction(FlatFluidStorage storage, TransactionLog tx) {
            this.storage = storage;
            revision = storage.getRevision();
            working = storage.fork(tx);
        }

        long stage(FluidRequirementStack stack, long requested, boolean output, TransactionLog tx) {
            Object lock = output ? storage.exclusiveLock() : null;
            if (lock != null && !tx.isExclusiveAvailable(lock, storage)) {
                return 0;
            }
            if (!output) {
                if (inputs == null) {
                    inputs = new FluidLedger();
                    for (int i = 0; i < storage.getTankCount(); i++) {
                        inputs.add(storage.getTankDirect(i));
                    }
                }
                requested = Math.min(requested, inputs.available(stack));
            }
            long left = requested;
            if (!output && stack.tag() != null) {
                for (int i = 0; i < working.getTankCount() && left > 0; i++) {
                    FluidStack tank = working.getTankDirect(i);
                    if (tank == null || tank.getFluid() != stack.fluid() || !stack.matches(tank.tag)) {
                        continue;
                    }
                    int take = ResourceAmounts.narrow(Math.min(left, tank.amount));
                    int moved = transfer(working, new FluidStack(tank.getFluid(), take, tank.tag), false, true);
                    if (moved > 0) {
                        check(inputs.tryDeduct(new FluidRequirementStack(tank.getFluid(), tank.tag, moved), 1));
                        left -= moved;
                    }
                }
                return requested - left;
            }
            while (left > 0) {
                int chunk = ResourceAmounts.narrow(left);
                int moved = transfer(working, stack.stack(chunk), output, true);
                left -= moved;
                if (moved < chunk) {
                    break;
                }
            }
            long moved = requested - left;
            if (output && moved > 0 && lock != null) {
                tx.claimExclusive(lock, storage);
            }
            if (!output) {
                check(inputs.tryDeduct(new FluidRequirementStack(stack.fluid(), stack.tag(), moved), 1));
            }
            return moved;
        }

        @Override
        public Object owner() {
            return storage;
        }

        @Override
        public void validate() {
            check(storage.getRevision() == revision);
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

    private static final class ForgePlan implements TransactionLog.Action {
        private final IFluidHandler handler;
        private final IFluidTankProperties[] tanks;
        private final FluidStack[] before, products;
        private final int[] consumed, filled;

        ForgePlan(IFluidHandler handler) {
            this.handler = handler;
            tanks = handler.getTankProperties();
            before = new FluidStack[tanks.length];
            products = new FluidStack[tanks.length];
            consumed = new int[tanks.length];
            filled = new int[tanks.length];
            for (int i = 0; i < tanks.length; i++) {
                before[i] = tanks[i].getContents();
            }
        }

        int stage(FluidRequirementStack stack, int requested, boolean output, TransactionLog tx) {
            if (!output && stack.tag() != null) {
                int left = requested;
                for (int i = 0; i < tanks.length && left > 0; i++) {
                    if (before[i] == null || before[i].getFluid() != stack.fluid() || !stack.matches(before[i].tag)) {
                        continue;
                    }
                    if (!reversible(tanks[i], before[i])) {
                        continue;
                    }
                    int avail = Math.max(0, before[i].amount - consumed[i]);
                    int want = Math.min(left, avail);
                    if (want <= 0) {
                        continue;
                    }
                    int total = ResourceAmounts.narrow((long) consumed[i] + want);
                    int sim =
                            transfer(handler, new FluidStack(before[i].getFluid(), total, before[i].tag), false, false);
                    int moved = Math.max(0, Math.min(want, sim - consumed[i]));
                    if (moved > 0) {
                        consumed[i] += moved;
                        left -= moved;
                        tx.record(new ForgeTransfer(
                                handler, new FluidStack(before[i].getFluid(), moved, before[i].tag), false));
                    }
                }
                return requested - left;
            }
            FluidStack type = stack.stack(1);
            int already = 0;
            for (int i = 0; i < tanks.length; i++) {
                if (output && type.isFluidEqual(products[i])) {
                    already += filled[i];
                }
                if (!output && type.isFluidEqual(before[i])) {
                    already += consumed[i];
                }
            }
            int total = ResourceAmounts.narrow((long) already + requested);
            int simulated = transfer(handler, stack.stack(total), output, false);
            int allowed = Math.max(0, simulated - already);
            int left = allowed;
            for (int i = 0; i < tanks.length && left > 0; i++) {
                if (!reversible(tanks[i], type)) {
                    continue;
                }
                if (output) {
                    if (before[i] != null && !type.isFluidEqual(before[i])) {
                        continue;
                    }
                    if (products[i] != null && !type.isFluidEqual(products[i])) {
                        continue;
                    }
                    int stored = before[i] == null ? 0 : before[i].amount;
                    int moved = Math.min(left, Math.max(0, tanks[i].getCapacity() - stored - filled[i]));
                    filled[i] += moved;
                    if (moved > 0) {
                        products[i] = type;
                    }
                    left -= moved;
                } else {
                    if (!type.isFluidEqual(before[i])) {
                        continue;
                    }
                    int moved = Math.min(left, before[i].amount - consumed[i]);
                    consumed[i] += moved;
                    left -= moved;
                }
            }
            int staged = allowed - left;
            if (staged > 0) {
                tx.record(new ForgeTransfer(handler, stack.stack(staged), output));
            }
            return staged;
        }

        @Override
        public Object owner() {
            return handler;
        }

        @Override
        public void commit() {}

        @Override
        public void rollback() {}

        @Override
        public void validate() {
            IFluidTankProperties[] current = handler.getTankProperties();
            check(current.length == before.length);
            for (int i = 0; i < current.length; i++) {
                FluidStack now = current[i].getContents();
                check(before[i] == null ? now == null : before[i].isFluidStackIdentical(now));
            }
        }
    }

    private static final class ForgeTransfer implements TransactionLog.Action {
        private final IFluidHandler handler;
        private final FluidStack stack;
        private final boolean output;
        private long before;
        private boolean started;

        ForgeTransfer(IFluidHandler handler, FluidStack stack, boolean output) {
            this.handler = handler;
            this.stack = stack;
            this.output = output;
        }

        @Override
        public void validate() {
            check(transfer(handler, stack, output, false) == stack.amount);
        }

        private long stored() {
            long amount = 0;
            for (IFluidTankProperties tank : handler.getTankProperties()) {
                FluidStack contents = tank.getContents();
                if (stack.isFluidEqual(contents)) {
                    amount += contents.amount;
                }
            }
            return amount;
        }

        @Override
        public void commit() {
            validate();
            before = stored();
            started = true;
            check(transfer(handler, stack, output, true) == stack.amount);
        }

        @Override
        public void rollback() {
            if (!started) {
                return;
            }
            long delta = stored() - before;
            while (delta != 0) {
                int amount = ResourceAmounts.narrow(Math.abs(delta));
                int restored = transfer(handler, new FluidStack(stack, amount), delta < 0, true);
                check(restored > 0 && restored <= amount);
                delta += delta < 0 ? restored : -restored;
            }
            check(stored() == before);
        }
    }

    private static Fluid fluid(String name) {
        Fluid fluid = FluidRegistry.getFluid(name);
        if (fluid == null) {
            throw new IllegalArgumentException("Unknown fluid " + name);
        }
        return fluid;
    }

    @Override
    public void writeStack(ByteBuf buf, FluidRequirementStack stack) {
        PacketBufUtil.writeUtf8(buf, stack.fluid().getName());
        PacketBufUtil.writeVarLong(buf, stack.amount());
        StackTags.write(buf, stack.tag());
    }

    @Override
    public FluidRequirementStack readStack(ByteBuf buf) {
        Fluid fluid = fluid(PacketBufUtil.readUtf8(buf));
        long amount = PacketBufUtil.readVarLong(buf);
        return new FluidRequirementStack(fluid, StackTags.read(buf), amount);
    }
}
