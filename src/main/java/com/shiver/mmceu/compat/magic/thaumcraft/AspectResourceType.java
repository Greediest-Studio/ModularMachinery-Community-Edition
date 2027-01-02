package com.shiver.mmceu.compat.magic.thaumcraft;

import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.BaseResourceType;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import io.netty.buffer.ByteBuf;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

public final class AspectResourceType extends BaseResourceType<Aspect, AspectResourceType.Cost, AspectList> {
    public static final AspectResourceType INSTANCE = new AspectResourceType();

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

    private static final class Ledger extends BaseLedger<Aspect, Cost> {
        final Map<Aspect, Long> totals = new HashMap<>();
        private Aspect[] uniqueKeys = new Aspect[4];
        private int uniqueCount;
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
        public void shareInputs(BaseLedger<Aspect, Cost> suffix) {
            Ledger inputs = (Ledger) suffix;
            if (inputs == this || inputs.shared != null) {
                throw new IllegalArgumentException("Nested shared ledger");
            }
            shared = inputs;
        }

        @Override
        public void copyLocalTo(BaseLedger<Aspect, Cost> target) {
            Ledger copy = (Ledger) target;
            if (copy == this) return;
            copySourcesTo(copy);
            copy.append(this, true);
        }

        private void recordKey(Aspect aspect) {
            if (uniqueCount == uniqueKeys.length) {
                uniqueKeys = Arrays.copyOf(uniqueKeys, uniqueKeys.length * 2);
            }
            uniqueKeys[uniqueCount++] = aspect;
        }

        @Override
        public int localKeyCount() {
            return uniqueCount;
        }

        @Override
        public Aspect localKey(int index) {
            return uniqueKeys[index];
        }

        void add(AspectList list) {
            if (include(list)) {
                list.aspects.forEach((key, n) -> {
                    if (n > 0) {
                        Long previous = totals.get(key);
                        if (previous == null) {
                            totals.put(key, n.longValue());
                            recordKey(key);
                        } else {
                            totals.put(key, ResourceAmounts.add(previous, n.longValue()));
                        }
                    }
                });
            }
        }

        @Override
        public void clear() {
            super.clear();
            totals.clear();
            Arrays.fill(uniqueKeys, 0, uniqueCount, null);
            uniqueCount = 0;
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return totals.isEmpty() && (shared == null || shared.isEmpty());
        }

        @Override
        public long available(Aspect key) {
            long local = totals.getOrDefault(key, 0L);
            return shared == null ? local : ResourceAmounts.add(local, shared.available(key));
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<Aspect, Cost> view) {
            if (view == this) return;
            Ledger copy = (Ledger) view;
            copySourcesTo(copy);
            copy.append(this, false);
            if (shared != null) {
                copy.append(shared, false);
            }
        }

        private void append(Ledger source, boolean copyKeys) {
            if (totals.isEmpty()) {
                totals.putAll(source.totals);
                if (copyKeys && source.uniqueCount > 0) {
                    if (uniqueKeys.length < source.uniqueCount) {
                        uniqueKeys = new Aspect[source.uniqueCount];
                    }
                    System.arraycopy(source.uniqueKeys, 0, uniqueKeys, 0, source.uniqueCount);
                    uniqueCount = source.uniqueCount;
                }
            } else {
                for (Map.Entry<Aspect, Long> entry : source.totals.entrySet()) {
                    Aspect key = entry.getKey();
                    long value = entry.getValue();
                    Long previous = totals.get(key);
                    if (previous == null) {
                        totals.put(key, value);
                        if (copyKeys && value > 0) recordKey(key);
                    } else {
                        if (copyKeys && previous == 0 && value > 0) recordKey(key);
                        totals.put(key, ResourceAmounts.add(previous, value));
                    }
                }
            }
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            if (shared != null) {
                append(shared, false);
                shared = null;
            }
            long n = ResourceAmounts.required(cost.amount, parallel), have = totals.getOrDefault(cost.aspect, 0L);
            if (n < 0 || n > have) {
                return false;
            }
            totals.put(cost.aspect, have - n);
            return true;
        }
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(AspectList handler) {
        // A plain AspectList exposes a mutable map with no change notifications.
        return handler instanceof ThaumcraftPlugin.Tank;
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
        return new Ledger();
    }

    @Override
    public void accumulateIntoLedger(AspectList h, ResourceLedgerView<Aspect, Cost> view) {
        ((Ledger) view).add(h);
    }

    @Override
    public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<Aspect, Cost> view) {
        return ResourceAmounts.parallel(view.available(cost.aspect), cost.amount, cap);
    }

    @Override
    protected long stage(AspectList h, Cost cost, long requested, boolean output, TransactionLog tx) {
        Transfer t = tx.find(h, Transfer.class);
        if (t == null) {
            tx.record(t = new Transfer(h));
        }
        Aspect key = cost.aspect;
        int old = t.after.getOrDefault(key, 0);
        long room = Integer.MAX_VALUE - (long) old;
        if (h instanceof com.shiver.mmceu.api.resource.ResourceHandler.Gauge gauge) {
            if (output && h instanceof ThaumcraftPlugin.Tank tank && !tank.blocksOnFull()) {
                room = Integer.MAX_VALUE - (long) old;
            } else {
                room = Math.min(room, gauge.capacity() - t.total);
            }
        }
        long limit = output ? room : t.inputs.getOrDefault(key, 0);
        int n = (int) Math.min(requested, Math.max(0, limit));
        if (n > 0) {
            if (!output) {
                t.inputs.put(key, t.inputs.get(key) - n);
            }
            t.after.put(key, output ? old + n : old - n);
            t.total += output ? n : -n;
        }
        return n;
    }

    private static final class Transfer implements TransactionLog.Action {
        final AspectList list;
        final Map<Aspect, Integer> before, after, inputs;
        boolean changed;
        long total;
        float pollutedFlux;

        Transfer(AspectList list) {
            this.list = list;
            before = new HashMap<>(list.aspects);
            after = new HashMap<>(before);
            inputs = new HashMap<>(before);
            for (int n : before.values()) {
                total += n;
            }
        }

        public Object owner() {
            return list;
        }

        public void validate() {
            if (!list.aspects.equals(before)) {
                throw new TransactionLog.TransferRejected("Aspect supply changed");
            }
        }

        public void commit() {
            validate();
            changed = true;
            pollutedFlux = 0.0F;
            after.forEach((a, n) -> {
                int delta = n - list.getAmount(a);
                if (delta > 0) {
                    if (list instanceof ThaumcraftPlugin.Tank tank) {
                        pollutedFlux += tank.addOutput(a, delta);
                    } else {
                        list.add(a, delta);
                    }
                }
                if (delta < 0 && !list.reduce(a, -delta)) {
                    throw new TransactionLog.TransferRejected("Aspect debit failed");
                }
            });
        }

        public void rollback() {
            if (changed) {
                list.aspects.clear();
                list.aspects.putAll(before);
                if (list instanceof ThaumcraftPlugin.Tank tank) {
                    if (pollutedFlux > 0.0F) {
                        tank.drainPollutedOverflow(pollutedFlux);
                        pollutedFlux = 0.0F;
                    }
                    tank.notifyRestored();
                }
            }
        }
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
