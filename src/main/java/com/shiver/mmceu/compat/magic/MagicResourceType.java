package com.shiver.mmceu.compat.magic;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.*;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.BaseResourceType;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public final class MagicResourceType extends BaseResourceType<String, MagicResourceType.Cost, MagicBuffer> {
    public enum Mode {
        STORED,
        DETECTOR,
        PULSE,
        LIVE,
        SHARED_WORLD
    }

    public static final class Spec {
        private static final UnaryOperator<String> IDENTITY = s -> s;

        public final String id;
        public final int scale;
        public final Mode mode;
        public final UnaryOperator<String> normalizer;
        public final UnaryOperator<String> variantLabeler;
        public final boolean defaultUnaffected;
        public final boolean enforceCeilingOnDebit;

        private Spec(Builder b) {
            this.id = b.id;
            this.scale = b.scale;
            this.mode = b.mode;
            this.normalizer = b.normalizer;
            this.variantLabeler = b.variantLabeler;
            this.defaultUnaffected = b.defaultUnaffected;
            this.enforceCeilingOnDebit = b.enforceCeilingOnDebit;
        }

        public static Builder builder(String id) {
            return new Builder(id);
        }

        public static Spec stored(String id) {
            return builder(id).build();
        }

        public static final class Builder {
            private final String id;
            private int scale = 1;
            private Mode mode = Mode.STORED;
            private UnaryOperator<String> normalizer = IDENTITY;
            private UnaryOperator<String> variantLabeler = IDENTITY;
            private boolean defaultUnaffected;
            private boolean enforceCeilingOnDebit = true;

            private Builder(String id) {
                Objects.requireNonNull(id, "id");
                String trimmed = id.trim().toLowerCase(Locale.ROOT);
                if (!trimmed.matches("[a-z0-9_./-]+")) {
                    throw new IllegalArgumentException("Invalid magic resource id: " + id);
                }
                this.id = trimmed;
            }

            public Builder scale(int value) {
                if (value < 1) {
                    throw new IllegalArgumentException("Scale must be >= 1");
                }
                this.scale = value;
                return this;
            }

            public Builder mode(Mode value) {
                this.mode = Objects.requireNonNull(value);
                return this;
            }

            /** Sets the variant normalizer applied after trimming and lowercasing; should be idempotent. */
            public Builder normalizer(UnaryOperator<String> value) {
                this.normalizer = Objects.requireNonNull(value);
                return this;
            }

            public Builder variantLabeler(UnaryOperator<String> value) {
                this.variantLabeler = Objects.requireNonNull(value);
                return this;
            }

            public Builder defaultUnaffected(boolean value) {
                this.defaultUnaffected = value;
                return this;
            }

            public Builder enforceCeilingOnDebit(boolean value) {
                this.enforceCeilingOnDebit = value;
                return this;
            }

            public Spec build() {
                return new Spec(this);
            }
        }
    }

    private static final Map<String, MagicResourceType> BUILTINS;

    static {
        Map<String, MagicResourceType> defaults = new HashMap<>();
        addBuiltin(
                defaults,
                Spec.builder("starlight")
                        .scale(1_000_000)
                        .mode(Mode.PULSE)
                        .defaultUnaffected(true)
                        .build());
        addBuiltin(
                defaults,
                Spec.builder("constellation")
                        .mode(Mode.DETECTOR)
                        .normalizer(key -> key.substring(key.lastIndexOf('.') + 1))
                        .variantLabeler(key -> loc("astralsorcery.constellation." + key))
                        .build());
        addBuiltin(defaults, Spec.stored("life_essence"));
        addBuiltin(
                defaults,
                Spec.builder("will")
                        .scale(1_000_000)
                        .mode(Mode.SHARED_WORLD)
                        .normalizer(key -> key.equals("raw") ? "default" : key)
                        .variantLabeler(key -> key.matches("default|corrosive|destructive|vengeful|steadfast")
                                ? loc("top.mmceu.will." + key)
                                : key)
                        .enforceCeilingOnDebit(false)
                        .build());
        addBuiltin(defaults, Spec.stored("mana"));
        addBuiltin(
                defaults,
                Spec.builder("aura")
                        .mode(Mode.LIVE)
                        .normalizer(
                                key -> key.startsWith("naturesaura:") ? key.substring("naturesaura:".length()) : key)
                        .variantLabeler(key -> key.matches("overworld|nether|end") ? loc("top.mmceu.aura." + key) : key)
                        .build());
        addBuiltin(defaults, Spec.stored("impetus"));
        BUILTINS = Collections.unmodifiableMap(defaults);
    }

    private static void addBuiltin(Map<String, MagicResourceType> target, Spec spec) {
        target.put(spec.id, new MagicResourceType(spec));
    }

    /**
     * Creates a {@link MagicResourceType} for registration into a {@link ResourceTypeRegistry}.
     * Does not mutate global state; committed types in {@link ResourceTypeRegistry#GLOBAL} are
     * resolved automatically by {@link #of(String)}.
     */
    public static MagicResourceType create(Spec spec) {
        Objects.requireNonNull(spec, "spec");
        if (BUILTINS.containsKey(spec.id)) {
            throw new IllegalStateException("Built-in magic resource cannot be redefined: " + spec.id);
        }
        return new MagicResourceType(spec);
    }

    @Nullable
    private static String normalizeId(@Nullable String id) {
        if (id == null) {
            return null;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        return key.isEmpty() ? null : key;
    }

    @Nullable
    private static MagicResourceType resolve(ResourceTypeRegistry registry, @Nullable String id) {
        String key = normalizeId(id);
        if (key == null) {
            return null;
        }
        ResourceType<?, ?, ?> registered = registry.getById(new ResourceLocation("mmceu", key));
        if (registered instanceof MagicResourceType magic) {
            return magic;
        }
        return BUILTINS.get(key);
    }

    public static boolean isRegistered(String id) {
        return resolve(ResourceTypeRegistry.GLOBAL, id) != null;
    }

    public static MagicResourceType of(String id) {
        return of(ResourceTypeRegistry.GLOBAL, id);
    }

    public static MagicResourceType of(ResourceTypeRegistry registry, String id) {
        MagicResourceType type = resolve(Objects.requireNonNull(registry, "registry"), id);
        if (type == null) {
            throw new IllegalArgumentException("Unknown magic resource " + id);
        }
        return type;
    }

    public final Spec spec;
    public final boolean detector;
    public final int scale;

    private MagicResourceType(Spec spec) {
        super(spec.id, MagicBuffer.class);
        this.spec = spec;
        this.detector = spec.mode == Mode.DETECTOR;
        this.scale = spec.scale;
    }

    public Mode mode() {
        return spec.mode;
    }

    public boolean defaultUnaffected() {
        return spec.defaultUnaffected;
    }

    public MagicBuffer createBuffer(long capacity) {
        return switch (spec.mode) {
            case STORED -> new StoredMagicBuffer(this, capacity);
            case DETECTOR -> new DetectorMagicBuffer(this, capacity);
            case PULSE -> new PulseMagicBuffer(this, capacity);
            case LIVE -> new LiveMagicBuffer(this, capacity);
            case SHARED_WORLD -> new SharedWorldMagicBuffer(this, capacity);
        };
    }

    public String normalize(String name) {
        String key = name.trim().toLowerCase(Locale.ROOT);
        return spec.normalizer.apply(key);
    }

    public String format(long units) {
        if (scale == 1) {
            return Long.toString(units);
        }
        BigDecimal num = BigDecimal.valueOf(units);
        BigDecimal den = BigDecimal.valueOf(scale);
        try {
            return num.divide(den).stripTrailingZeros().toPlainString();
        } catch (ArithmeticException nonTerminating) {
            int precision = Math.max(6, Integer.toString(scale).length());
            return num.divide(den, precision, RoundingMode.HALF_UP)
                    .stripTrailingZeros()
                    .toPlainString();
        }
    }

    public Cost cost(String variant, double value, int min, int max) {
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException("Invalid magic amount");
        }
        return cost(variant, BigDecimal.valueOf(value), min, max);
    }

    private Cost cost(String variant, BigDecimal value, int min, int max) {
        if (value.signum() < 0) {
            throw new IllegalArgumentException("Negative magic amount");
        }
        long units = value.multiply(BigDecimal.valueOf(scale))
                .setScale(0, RoundingMode.CEILING)
                .longValueExact();
        return new Cost(normalize(variant), detector ? 1 : units, min, max);
    }

    public final class Cost implements RecipeStack<Cost> {
        public final String variant;
        public final int min, max;
        private final long units;

        private Cost(String variant, long units, int min, int max) {
            if (min > max || units < 0) {
                throw new IllegalArgumentException("Invalid magic bounds");
            }
            this.variant = variant;
            this.min = min;
            this.max = max;
            this.units = units;
        }

        long floor() {
            return min == Integer.MIN_VALUE ? 0L : (long) min * scale;
        }

        long ceiling() {
            return max == Integer.MAX_VALUE ? Long.MAX_VALUE : (long) max * scale;
        }

        long debit(long have, long requested, long minimumBalance) {
            long floor = Math.max(minimumBalance, floor());
            long moved = Math.min(requested, Math.max(0, have - floor));
            return spec.enforceCeilingOnDebit && max != Integer.MAX_VALUE && have - moved > ceiling() ? 0 : moved;
        }

        public String key() {
            return id() + "/" + variant + "/" + units + "/" + min + "/" + max;
        }

        @Override
        public String diagnosticName() {
            return "jei.mmceu." + id().getPath();
        }

        @Override
        public String displayKey() {
            return id().getPath() + (variant.isEmpty() ? "" : " " + variant);
        }

        @Override
        public String displayAmount() {
            return format(units);
        }

        @Override
        public long amount() {
            return units;
        }

        @Override
        public Cost withAmount(long amount) {
            return new Cost(variant, amount, min, max);
        }

        @Override
        public boolean sameKey(Cost other) {
            return variant.equals(other.variant) && min == other.min && max == other.max;
        }
    }

    private static final class Ledger extends BaseLedger<String, Cost> {
        private final Map<String, LongArrayList> balances = new HashMap<>();
        private final Map<String, LongArrayList> floors = new HashMap<>();
        private final boolean detector, threshold, composable;
        private final Set<Object> sampled = new HashSet<>();
        private String[] uniqueKeys = new String[4];
        private int uniqueCount;
        private Ledger shared;

        Ledger(boolean detector, boolean threshold, boolean composable) {
            this.threshold = threshold;
            this.detector = detector;
            this.composable = composable;
        }

        @Override
        public boolean supportsSharedInputs() {
            return composable;
        }

        @Override
        public Ledger sharedInputs() {
            return shared;
        }

        @Override
        public void shareInputs(BaseLedger<String, Cost> suffix) {
            if (!composable) {
                throw new UnsupportedOperationException("Shared world magic ledger is not composable");
            }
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
            copy.append(this, true);
        }

        private void recordKey(String key) {
            if (uniqueCount == uniqueKeys.length) {
                uniqueKeys = Arrays.copyOf(uniqueKeys, uniqueKeys.length * 2);
            }
            uniqueKeys[uniqueCount++] = key;
        }

        private void recordKeyUnique(String key) {
            for (int i = 0; i < uniqueCount; i++) {
                if (uniqueKeys[i].equals(key)) return;
            }
            recordKey(key);
        }

        @Override
        public int localKeyCount() {
            return uniqueCount;
        }

        @Override
        public String localKey(int index) {
            return uniqueKeys[index];
        }

        void add(MagicBuffer handler) {
            Object sharedLoc = handler.sharedLocation();
            if (include(handler) && (sharedLoc == null || sampled.add(sharedLoc))) {
                boolean live = handler.isLive();
                long floor = live ? handler.minimumBalance() : 0L;
                handler.balances().forEach((key, n) -> {
                    LongArrayList slots = balances.computeIfAbsent(key, ignored -> new LongArrayList(1));
                    long value = n.longValue();
                    if (detector || (live ? value > floor : value > 0)) {
                        recordKeyUnique(key);
                    }
                    if (live) {
                        LongArrayList bounds = floors.computeIfAbsent(key, ignored -> new LongArrayList(1));
                        bounds.size(slots.size());
                        bounds.add(floor);
                    }
                    slots.add(value);
                });
            }
        }

        @Override
        public void clear() {
            super.clear();
            balances.clear();
            floors.clear();
            sampled.clear();
            Arrays.fill(uniqueKeys, 0, uniqueCount, null);
            uniqueCount = 0;
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return balances.isEmpty() && (shared == null || shared.isEmpty());
        }

        @Override
        public long available(String key) {
            long total = localAvailable(key);
            return shared == null ? total : ResourceAmounts.add(total, shared.available(key));
        }

        private static long aboveFloor(long have, long floor) {
            if (have <= floor) return 0;
            long diff = have - floor;
            return diff < 0 ? Long.MAX_VALUE : diff;
        }

        private long localAvailable(String key) {
            LongArrayList slots = balances.get(key);
            long total = 0;
            if (slots != null) {
                LongArrayList bounds = floors.get(key);
                for (int i = 0; i < slots.size(); i++) {
                    long have = slots.getLong(i);
                    long floor = bounds != null && i < bounds.size() ? bounds.getLong(i) : 0;
                    long usable = floor < 0 ? aboveFloor(have, floor) : Math.max(0, have);
                    total = ResourceAmounts.add(total, usable);
                }
            }
            return total;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            copy.append(this, false);
            if (shared != null) {
                copy.append(shared, false);
            }
        }

        private void append(Ledger source, boolean copyKeys) {
            source.balances.forEach((key, srcSlots) -> {
                LongArrayList dstSlots = balances.get(key);
                int offset = dstSlots == null ? 0 : dstSlots.size();
                if (dstSlots == null) {
                    balances.put(key, srcSlots.clone());
                } else {
                    dstSlots.addAll(srcSlots);
                }
                LongArrayList srcBounds = source.floors.get(key);
                if (srcBounds != null) {
                    LongArrayList dstBounds =
                            floors.computeIfAbsent(key, ignored -> new LongArrayList(offset + srcBounds.size()));
                    dstBounds.size(offset);
                    dstBounds.addAll(srcBounds);
                }
            });
            if (!copyKeys) return;
            if (uniqueCount == 0 && source.uniqueCount > 0) {
                if (uniqueKeys.length < source.uniqueCount) {
                    uniqueKeys = new String[source.uniqueCount];
                }
                System.arraycopy(source.uniqueKeys, 0, uniqueKeys, 0, source.uniqueCount);
                uniqueCount = source.uniqueCount;
            } else {
                for (int i = 0; i < source.uniqueCount; i++) {
                    recordKeyUnique(source.uniqueKeys[i]);
                }
            }
        }

        long spend(Cost cost, long requested, boolean apply) {
            if (shared != null) {
                if (apply) {
                    append(shared, false);
                    shared = null;
                } else {
                    if (threshold) {
                        long own = localSpend(cost, requested, false);
                        return own >= requested ? requested : Math.max(own, shared.localSpend(cost, requested, false));
                    }
                    if (detector) {
                        return balances.containsKey(cost.variant) || shared.balances.containsKey(cost.variant)
                                ? requested
                                : 0;
                    }
                    long own = localSpend(cost, requested, false);
                    return own >= requested ? requested : own + shared.localSpend(cost, requested - own, false);
                }
            }
            return localSpend(cost, requested, apply);
        }

        private long localSpend(Cost cost, long requested, boolean apply) {
            LongArrayList slots = balances.get(cost.variant);
            if (slots == null) {
                return 0;
            }
            if (threshold) {
                long largest = 0;
                for (int i = 0; i < slots.size(); i++) {
                    largest = Math.max(largest, slots.getLong(i));
                    if (largest >= requested) return requested;
                }
                return largest;
            }
            if (detector) {
                return requested;
            }
            LongArrayList bounds = floors.get(cost.variant);
            long left = requested;
            for (int i = 0; i < slots.size() && left > 0; i++) {
                long have = slots.getLong(i);
                long floor = bounds != null && i < bounds.size() ? bounds.getLong(i) : 0;
                long debit = cost.debit(have, left, floor);
                if (apply) {
                    slots.set(i, have - debit);
                }
                left -= debit;
            }
            return requested - left;
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            if (shared != null) {
                append(shared, false);
                shared = null;
            }
            long n = ResourceAmounts.required(cost.units, parallel);
            if (n < 0 || localSpend(cost, n, false) != n) {
                return false;
            }
            localSpend(cost, n, true);
            return true;
        }
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(MagicBuffer handler) {
        return handler instanceof StoredMagicBuffer
                || handler instanceof DetectorMagicBuffer
                || handler instanceof PulseMagicBuffer
                || handler instanceof LiveMagicBuffer
                || handler instanceof SharedWorldMagicBuffer;
    }

    @Override
    public void collectIndexKeys(Cost c, Consumer<String> sink) {
        sink.accept(c.variant);
    }

    @Override
    public ResourceLedgerView<String, Cost> createLedgerView() {
        return new Ledger(detector, spec.mode == Mode.PULSE, spec.mode != Mode.SHARED_WORLD);
    }

    @Override
    public void accumulateIntoLedger(MagicBuffer h, ResourceLedgerView<String, Cost> view) {
        if (h.type != this) {
            throw new IllegalArgumentException("Mismatched magic resource");
        }
        ((Ledger) view).add(h);
    }

    @Override
    public int computeMaxInputParallel(Cost c, int cap, ResourceLedgerView<String, Cost> view) {
        if (cap <= 0 || c.units == 0) {
            return Math.max(cap, 0);
        }
        long requested = ResourceAmounts.required(c.units, cap);
        long available = ((Ledger) view).spend(c, requested < 0 ? Long.MAX_VALUE : requested, false);
        int possible = ResourceAmounts.parallel(available, c.units, cap);
        long debit = c.units * possible;
        return ((Ledger) view).spend(c, debit, false) == debit ? possible : 0;
    }

    @Override
    protected long amount(Cost cost) {
        return cost.units;
    }

    @Override
    protected long stage(MagicBuffer h, Cost cost, long n, boolean output, TransactionLog tx) {
        return h.type == this ? h.reserve(cost, n, output, tx) : 0;
    }

    @Override
    public void writeStack(ByteBuf buf, Cost c) {
        PacketBufUtil.writeUtf8(buf, c.variant);
        PacketBufUtil.writeVarLong(buf, c.units);
        buf.writeInt(c.min).writeInt(c.max);
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        return new Cost(PacketBufUtil.readUtf8(buf), PacketBufUtil.readVarLong(buf), buf.readInt(), buf.readInt());
    }

    @Override
    public ResourceTopFormatter<MagicBuffer> topFormatter() {
        return (buffer, out) -> {
            String name = loc("jei.mmceu." + id().getPath());
            String capacity = format(buffer.capacity());
            if (buffer.balances().isEmpty()) {
                out.accept(name + " " + (detector ? loc("top.mmceu.magic.inactive") : "0/" + capacity));
            }
            buffer.balances().forEach((key, n) -> {
                String label = key.isEmpty() ? name : name + " (" + variantLabel(key) + ")";
                out.accept(label + " " + (detector ? loc("top.mmceu.magic.active") : format(n) + "/" + capacity));
            });
        };
    }

    private String variantLabel(String key) {
        return spec.variantLabeler.apply(key);
    }
}
