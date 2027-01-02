package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.TransactionLog;
import io.netty.buffer.ByteBuf;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import javax.annotation.Nullable;

public final class DimensionResourceType
        extends BaseResourceType<Integer, DimensionResourceType.Cost, DimensionResourceType.Detector> {

    public interface Detector extends ResourceHandler, com.shiver.mmceu.api.hatch.ChangeSource {
        boolean hasActiveDimension();

        int activeDimensionId();

        boolean isConfigurable();

        @Nullable
        Integer boundDimensionId();

        void bindDimension(@Nullable Integer dimensionId);
    }

    public DimensionResourceType() {
        super("dimension", Detector.class);
    }

    public Cost cost(int dimensionId) {
        return new Cost(dimensionId);
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final int dimensionId;

        public Cost(int dimensionId) {
            this.dimensionId = dimensionId;
        }

        @Override
        public String diagnosticName() {
            return "error.mmceu.requirement.missing.dimension";
        }

        @Override
        public String displayKey() {
            return Integer.toString(dimensionId);
        }

        @Override
        public long amount() {
            return 1L;
        }

        @Override
        public Cost withAmount(long amount) {
            return this;
        }

        @Override
        public boolean sameKey(Cost other) {
            return dimensionId == other.dimensionId;
        }
    }

    private static final class Ledger extends BaseLedger<Integer, Cost> {
        private final Set<Integer> activeDims = new HashSet<>();
        private Integer[] keys = new Integer[4];
        private int keyCount;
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
        public void shareInputs(BaseLedger<Integer, Cost> suffix) {
            Ledger inputs = (Ledger) suffix;
            if (inputs == this || inputs.shared != null) {
                throw new IllegalArgumentException("Nested shared ledger");
            }
            shared = inputs;
        }

        @Override
        public void copyLocalTo(BaseLedger<Integer, Cost> target) {
            Ledger copy = (Ledger) target;
            if (copy == this) return;
            copySourcesTo(copy);
            for (int i = 0; i < keyCount; i++) {
                copy.addKey(keys[i]);
            }
        }

        private void addKey(Integer dim) {
            if (activeDims.add(dim)) {
                if (keyCount == keys.length) {
                    keys = Arrays.copyOf(keys, keys.length * 2);
                }
                keys[keyCount++] = dim;
            }
        }

        void add(Detector detector) {
            if (include(detector) && detector.hasActiveDimension()) {
                addKey(detector.activeDimensionId());
            }
        }

        @Override
        public int localKeyCount() {
            return keyCount;
        }

        @Override
        public Integer localKey(int index) {
            return keys[index];
        }

        @Override
        public void clear() {
            super.clear();
            activeDims.clear();
            Arrays.fill(keys, 0, keyCount, null);
            keyCount = 0;
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return activeDims.isEmpty() && (shared == null || shared.isEmpty());
        }

        @Override
        public long available(Integer key) {
            if (activeDims.contains(key)) {
                return 1L;
            }
            return shared != null && shared.activeDims.contains(key) ? 1L : 0L;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<Integer, Cost> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            for (int i = 0; i < keyCount; i++) {
                copy.addKey(keys[i]);
            }
            if (shared != null) {
                for (int i = 0; i < shared.keyCount; i++) {
                    copy.addKey(shared.keys[i]);
                }
            }
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            return available(cost.dimensionId) > 0L;
        }
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(Detector handler) {
        return true;
    }

    @Override
    public void collectIndexKeys(Cost cost, Consumer<Integer> sink) {
        sink.accept(cost.dimensionId);
    }

    @Override
    public ResourceLedgerView<Integer, Cost> createLedgerView() {
        return new Ledger();
    }

    @Override
    public void accumulateIntoLedger(Detector handler, ResourceLedgerView<Integer, Cost> view) {
        ((Ledger) view).add(handler);
    }

    @Override
    public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<Integer, Cost> view) {
        return cap > 0 && view.available(cost.dimensionId) > 0L ? cap : 0;
    }

    @Override
    protected long amount(Cost cost) {
        return 1L;
    }

    @Override
    protected long stage(Detector handler, Cost cost, long requested, boolean output, TransactionLog tx) {
        if (output) {
            return 0L;
        }
        if (!handler.hasActiveDimension() || handler.activeDimensionId() != cost.dimensionId) {
            return 0L;
        }
        if (tx.find(handler, RevisionCheck.class) == null) {
            tx.record(new RevisionCheck(handler, cost.dimensionId));
        }
        return requested;
    }

    private static final class RevisionCheck implements TransactionLog.Action {
        private final Detector detector;
        private final int expectedDimension;

        RevisionCheck(Detector detector, int expectedDimension) {
            this.detector = detector;
            this.expectedDimension = expectedDimension;
        }

        @Override
        public Object owner() {
            return detector;
        }

        @Override
        public void validate() {
            if (!detector.hasActiveDimension() || detector.activeDimensionId() != expectedDimension) {
                throw new TransactionLog.TransferRejected("Dimension changed during reservation");
            }
        }

        @Override
        public void commit() {
            validate();
        }

        @Override
        public void rollback() {}
    }

    @Override
    public void writeStack(ByteBuf buf, Cost cost) {
        buf.writeInt(cost.dimensionId);
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        return new Cost(buf.readInt());
    }

    @Override
    public ResourceTopFormatter<Detector> topFormatter() {
        return (detector, out) -> {
            if (detector.isConfigurable()) {
                Integer bound = detector.boundDimensionId();
                if (bound == null) {
                    out.accept("{*top.mmceu.detector.unbound*}");
                } else {
                    out.accept("{*top.mmceu.detector.dimension*} " + bound);
                }
            }
            if (detector.hasActiveDimension()) {
                out.accept("{*jei.tooltip.mmceu.dimension*}: " + detector.activeDimensionId());
            }
        };
    }
}
