package com.shiver.mmceu.compat.nuclearcraft;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.multichunk.ChunkRangeReader;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.BaseResourceType;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.world.World;

public final class ScrubberResourceType
        extends BaseResourceType<String, ScrubberResourceType.Cost, ScrubberResourceType.ScrubberBehavior> {
    public static final String KEY = "scrubber";
    public static final ScrubberResourceType INSTANCE = new ScrubberResourceType();

    private ScrubberResourceType() {
        super("scrubber", ScrubberBehavior.class);
    }

    public Cost cost(int chunkRange) {
        return new Cost(chunkRange);
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final int chunkRange;

        public Cost(int chunkRange) {
            if (chunkRange < 0 || chunkRange > ChunkRangeReader.MAX_CHUNK_RANGE) {
                throw new IllegalArgumentException(
                        "Scrubber chunk range must be in 0.." + ChunkRangeReader.MAX_CHUNK_RANGE);
            }
            this.chunkRange = chunkRange;
        }

        @Override
        public String diagnosticName() {
            return "error.mmceu.component.invalid.scrubber";
        }

        @Override
        public String displayKey() {
            return "scrubber@" + chunkRange;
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
            return chunkRange == other.chunkRange;
        }
    }

    public static final class ScrubberBehavior implements HatchBehavior, ResourceHandler, ChangeSource {
        private static final int LEASE_TICKS = 4;
        private HatchContext context;
        private boolean loaded = true;
        private final Map<Integer, Integer> rangeLeases = new HashMap<>(2);
        private int activeRange = -1;
        private List<ScrubbedChunksCache.Key> activeChunks = Collections.emptyList();
        private long revision;
        private Runnable listener;

        @Override
        public HatchBehavior newInstance() {
            return new ScrubberBehavior();
        }

        @Override
        public boolean requiresTick() {
            return true;
        }

        @Override
        public void onAttach(HatchContext ctx) {
            this.context = ctx;
            this.loaded = true;
        }

        @Override
        public void onLoad(HatchContext ctx) {
            this.loaded = true;
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (ctx.world() == null || ctx.world().isRemote) {
                return;
            }
            if (rangeLeases.isEmpty()) {
                return;
            }
            boolean removed = false;
            Iterator<Map.Entry<Integer, Integer>> it = rangeLeases.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Integer, Integer> entry = it.next();
                int next = entry.getValue() - 1;
                if (next <= 0) {
                    it.remove();
                    removed = true;
                } else {
                    entry.setValue(next);
                }
            }
            if (removed) {
                syncActiveRange();
            }
        }

        @Override
        public void onUnload(HatchContext ctx) {
            loaded = false;
            clearScrubbedChunks();
        }

        @Override
        public void onBroken(HatchContext ctx) {
            loaded = false;
            clearScrubbedChunks();
        }

        public int renewScrubbing(int range) {
            if (!loaded) {
                return 0;
            }
            if (context != null
                    && context.world() != null
                    && context.pos() != null
                    && !context.world().isBlockLoaded(context.pos())) {
                return 0;
            }
            Integer prev = rangeLeases.put(range, LEASE_TICKS);
            syncActiveRange();
            return prev == null ? 0 : prev;
        }

        void restoreLease(int range, int previousTicks) {
            if (!loaded) {
                return;
            }
            if (previousTicks <= 0) {
                rangeLeases.remove(range);
            } else {
                rangeLeases.put(range, previousTicks);
            }
            syncActiveRange();
        }

        private void syncActiveRange() {
            int maxRange = -1;
            for (int r : rangeLeases.keySet()) {
                if (r > maxRange) {
                    maxRange = r;
                }
            }
            if (maxRange < 0) {
                clearChunksOnly();
                return;
            }
            if (maxRange == activeRange && !activeChunks.isEmpty()) {
                return;
            }
            replaceScrubbedChunks(maxRange);
        }

        private void replaceScrubbedChunks(int range) {
            clearChunksOnly();
            if (!loaded || context == null || context.world() == null || context.pos() == null) {
                return;
            }
            World world = context.world();
            if (!world.isBlockLoaded(context.pos())) {
                return;
            }
            int dim = world.provider == null ? 0 : world.provider.getDimension();
            int cx = context.pos().getX() >> 4;
            int cz = context.pos().getZ() >> 4;
            List<ScrubbedChunksCache.Key> next = new ArrayList<>(ChunkRangeReader.chunkCount(range));
            ChunkRangeReader.forEachChunk(
                    cx, cz, range, (x, z) -> next.add(ScrubbedChunksCache.Key.of(dim, ChunkRangeReader.pack(x, z))));
            ScrubbedChunksCache.addChunks(next);
            activeChunks = next;
            activeRange = range;
            notifyChanged();
        }

        private void clearChunksOnly() {
            if (!activeChunks.isEmpty()) {
                ScrubbedChunksCache.removeChunks(activeChunks);
                activeChunks = Collections.emptyList();
                activeRange = -1;
                notifyChanged();
            }
        }

        public void clearScrubbedChunks() {
            rangeLeases.clear();
            clearChunksOnly();
        }

        public int activeRange() {
            return activeRange;
        }

        public boolean isScrubbing() {
            return !activeChunks.isEmpty();
        }

        private void notifyChanged() {
            revision++;
            if (listener != null) {
                listener.run();
            }
        }

        @Override
        public long getRevision() {
            return revision;
        }

        @Override
        public void setChangeListener(Runnable callback) {
            this.listener = callback;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {
            if (type == INSTANCE) {
                out.add((H) this);
            }
        }
    }

    private static final class Ledger extends BaseLedger<String, Cost> {
        private int count;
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
            copy.count += count;
        }

        void add(ScrubberBehavior handler) {
            if (include(handler)) {
                count++;
            }
        }

        @Override
        public int localKeyCount() {
            return count > 0 ? 1 : 0;
        }

        @Override
        public String localKey(int index) {
            return KEY;
        }

        @Override
        public void clear() {
            super.clear();
            count = 0;
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return count == 0 && (shared == null || shared.isEmpty());
        }

        @Override
        public long available(String key) {
            return (count > 0 || (shared != null && !shared.isEmpty())) ? 1L : 0L;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            copy.count += count;
            if (shared != null) {
                copy.count += shared.count;
            }
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            return available(KEY) > 0L;
        }
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(ScrubberBehavior handler) {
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
    public void accumulateIntoLedger(ScrubberBehavior handler, ResourceLedgerView<String, Cost> view) {
        ((Ledger) view).add(handler);
    }

    @Override
    public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<String, Cost> view) {
        return cap > 0 && view.available(KEY) > 0L ? cap : 0;
    }

    @Override
    protected long amount(Cost cost) {
        return 1L;
    }

    @Override
    protected long stage(ScrubberBehavior handler, Cost cost, long requested, boolean output, TransactionLog tx) {
        if (output) {
            return 0L;
        }
        tx.record(new TransactionLog.Action() {
            private int previousLease;
            private boolean committed;

            @Override
            public void commit() {
                previousLease = handler.renewScrubbing(cost.chunkRange);
                committed = true;
            }

            @Override
            public void rollback() {
                if (committed) {
                    handler.restoreLease(cost.chunkRange, previousLease);
                    committed = false;
                }
            }
        });
        return requested;
    }

    @Override
    public void writeStack(ByteBuf buf, Cost cost) {
        buf.writeInt(cost.chunkRange);
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        return new Cost(buf.readInt());
    }

    @Override
    public ResourceTopFormatter<ScrubberBehavior> topFormatter() {
        return (behavior, out) -> {
            if (behavior.isScrubbing()) {
                out.accept(loc("jei.tooltip.mmceu.chunk_range") + ": " + behavior.activeRange());
            }
        };
    }
}
