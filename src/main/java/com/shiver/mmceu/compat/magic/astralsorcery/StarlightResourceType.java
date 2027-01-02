package com.shiver.mmceu.compat.magic.astralsorcery;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.BaseResourceType;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import javax.annotation.Nullable;

public final class StarlightResourceType
        extends BaseResourceType<String, StarlightResourceType.Cost, StarlightResourceType.Handler> {
    public static final String ANY_KEY = "";
    public static final StarlightResourceType INSTANCE = new StarlightResourceType();

    public interface Handler extends ResourceHandler, ResourceHandler.Gauge, ChangeSource {
        int starlightStored();

        int maxStarlight();

        @Nullable
        String focusedConstellationKey();

        void recordRequirement(int required, boolean consuming);
    }

    private StarlightResourceType() {
        super("starlight", Handler.class);
    }

    @Nullable
    public static String normalizeConstellation(@Nullable String name) {
        if (name == null) {
            return null;
        }
        String trimmed = name.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            return null;
        }
        int dot = trimmed.lastIndexOf('.');
        return dot >= 0 ? trimmed.substring(dot + 1) : trimmed;
    }

    public Cost cost(int starlight, @Nullable String constellation) {
        return new Cost(starlight, normalizeConstellation(constellation));
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final int starlight;

        @Nullable
        public final String constellation;

        public Cost(int starlight, @Nullable String constellation) {
            if (starlight < 0) {
                throw new IllegalArgumentException("Starlight amount must be >= 0");
            }
            this.starlight = starlight;
            this.constellation = normalizeConstellation(constellation);
        }

        public boolean matches(Handler handler) {
            return handler != null && matches(handler.starlightStored(), handler.focusedConstellationKey());
        }

        private boolean matches(int stored, @Nullable String focused) {
            return stored >= starlight
                    && (constellation == null || constellation.equals(normalizeConstellation(focused)));
        }

        @Override
        public String diagnosticName() {
            return constellation == null
                    ? "craftcheck.failure.mmceu.starlight.input"
                    : "craftcheck.failure.mmceu.starlight.input.wrong_constellation";
        }

        @Override
        public String displayKey() {
            return constellation == null ? "starlight" : "starlight:" + constellation;
        }

        @Override
        public long amount() {
            return starlight;
        }

        @Override
        public Cost withAmount(long amount) {
            return new Cost((int) Math.min(Integer.MAX_VALUE, Math.max(0L, amount)), constellation);
        }

        @Override
        public boolean sameKey(Cost other) {
            return Objects.equals(constellation, other.constellation);
        }
    }

    @Desugar
    private record Reading(int stored, String focused) {}

    private static final class Ledger extends BaseLedger<String, Cost> {
        private final List<Reading> readings = new ArrayList<>(1);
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
            copy.readings.addAll(readings);
        }

        void add(Handler handler) {
            if (include(handler)) {
                readings.add(new Reading(handler.starlightStored(), handler.focusedConstellationKey()));
            }
        }

        boolean matchesAny(Cost cost) {
            for (Reading reading : readings) {
                if (cost.matches(reading.stored(), reading.focused())) {
                    return true;
                }
            }
            return shared != null && shared.matchesAny(cost);
        }

        @Override
        public int localKeyCount() {
            return readings.isEmpty() ? 0 : 1;
        }

        @Override
        public String localKey(int index) {
            return ANY_KEY;
        }

        @Override
        public void clear() {
            super.clear();
            readings.clear();
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return readings.isEmpty() && (shared == null || shared.isEmpty());
        }

        @Override
        public long available(String key) {
            long max = 0L;
            for (Reading reading : readings) {
                max = Math.max(max, reading.stored());
            }
            if (shared != null) {
                max = Math.max(max, shared.available(key));
            }
            return max;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            copy.readings.addAll(readings);
            if (shared != null) {
                copy.readings.addAll(shared.readings);
            }
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            return matchesAny(cost);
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
        sink.accept(ANY_KEY);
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
        return cap > 0 && ((Ledger) view).matchesAny(cost) ? cap : 0;
    }

    @Override
    protected long amount(Cost cost) {
        return 1L;
    }

    @Override
    protected long stage(Handler handler, Cost cost, long requested, boolean output, TransactionLog tx) {
        if (output) {
            return 0L;
        }
        handler.recordRequirement(cost.starlight, false);
        if (!cost.matches(handler)) {
            return 0L;
        }
        tx.record(new TransactionLog.Action() {
            @Override
            public void validate() {
                if (!cost.matches(handler)) {
                    throw new TransactionLog.TransferRejected("Starlight requirement no longer satisfied");
                }
            }

            @Override
            public void commit() {
                validate();
                handler.recordRequirement(cost.starlight, true);
            }

            @Override
            public void rollback() {}
        });
        return requested;
    }

    @Override
    public void writeStack(ByteBuf buf, Cost cost) {
        PacketBufUtil.writeVarLong(buf, cost.starlight);
        PacketBufUtil.writeUtf8(buf, cost.constellation == null ? "" : cost.constellation);
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        int amount = (int) PacketBufUtil.readVarLong(buf);
        String c = PacketBufUtil.readUtf8(buf);
        return new Cost(amount, c.isEmpty() ? null : c);
    }

    @Override
    public ResourceTopFormatter<Handler> topFormatter() {
        return (handler, out) -> {
            String base = loc("jei.mmceu.starlight") + " " + handler.starlightStored() + "/" + handler.maxStarlight();
            String focused = handler.focusedConstellationKey();
            if (focused != null && !focused.isEmpty()) {
                base += " (" + loc("astralsorcery.constellation." + focused) + ")";
            }
            out.accept(base);
        };
    }
}
