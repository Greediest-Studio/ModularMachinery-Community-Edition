package com.shiver.mmceu.compat.magic;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.*;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.BaseResourceType;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public final class MagicResourceType extends BaseResourceType<String, MagicResourceType.Cost, MagicBuffer> {
    private static final Map<String, MagicResourceType> TYPES = new ConcurrentHashMap<>();

    public static MagicResourceType of(String id) {
        if (!id.matches("starlight|constellation|life_essence|will|mana|aura|impetus")) {
            throw new IllegalArgumentException("Unknown magic resource " + id);
        }
        return TYPES.computeIfAbsent(id, MagicResourceType::new);
    }

    public final boolean detector;
    public final int scale;

    private MagicResourceType(String id) {
        super(id, MagicBuffer.class);
        detector = id.equals("constellation");
        scale = id.equals("starlight") || id.equals("will") ? 1000000 : 1;
    }

    String normalize(String name) {
        String key = name.trim().toLowerCase(Locale.ROOT);
        if (id().getPath().equals("aura") && key.startsWith("naturesaura:")) {
            return key.substring("naturesaura:".length());
        }
        if (id().getPath().equals("constellation")) {
            return key.substring(key.lastIndexOf('.') + 1);
        }
        if (id().getPath().equals("will") && key.equals("raw")) {
            return "default";
        }
        return key;
    }

    public String format(long units) {
        return BigDecimal.valueOf(units)
                .divide(BigDecimal.valueOf(scale))
                .stripTrailingZeros()
                .toPlainString();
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
            return !id().getPath().equals("will") && max != Integer.MAX_VALUE && have - moved > ceiling() ? 0 : moved;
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
        private final boolean detector, threshold;
        private final java.util.Set<Object> sampled = new java.util.HashSet<>();

        Ledger(boolean detector, boolean threshold) {
            this.threshold = threshold;
            this.detector = detector;
        }

        void add(MagicBuffer handler) {
            if (include(handler) && (handler.will == null || sampled.add(handler.will.location()))) {
                handler.balances().forEach((key, n) -> {
                    LongArrayList slots = balances.computeIfAbsent(key, ignored -> new LongArrayList(1));
                    if (handler.live()) {
                        LongArrayList bounds = floors.computeIfAbsent(key, ignored -> new LongArrayList(1));
                        bounds.size(slots.size());
                        bounds.add(handler.minimumBalance());
                    }
                    slots.add(n.longValue());
                });
            }
        }

        @Override
        public void clear() {
            super.clear();
            balances.clear();
            floors.clear();
            sampled.clear();
        }

        @Override
        public boolean isEmpty() {
            return balances.isEmpty();
        }

        @Override
        public long available(String key) {
            LongArrayList slots = balances.get(key);
            long total = 0;
            if (slots != null) {
                for (int i = 0; i < slots.size(); i++) {
                    total = ResourceAmounts.add(total, Math.max(0, slots.getLong(i)));
                }
            }
            return total;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            balances.forEach((key, slots) -> copy.balances.put(key, slots.clone()));
            floors.forEach((key, bounds) -> copy.floors.put(key, bounds.clone()));
        }

        long spend(Cost cost, long requested, boolean apply) {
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
            long n = ResourceAmounts.required(cost.units, parallel);
            if (n < 0 || spend(cost, n, false) != n) {
                return false;
            }
            spend(cost, n, true);
            return true;
        }
    }

    @Override
    public void collectIndexKeys(Cost c, Consumer<String> sink) {
        sink.accept(c.variant);
    }

    @Override
    public ResourceLedgerView<String, Cost> createLedgerView() {
        return new Ledger(detector, id().getPath().equals("starlight"));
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
        return new Cost(
                normalize(PacketBufUtil.readUtf8(buf)), PacketBufUtil.readVarLong(buf), buf.readInt(), buf.readInt());
    }

    @Override
    public ResourceJeiRenderer<Cost> jeiRenderer() {
        return (c, x, y, context) -> context.drawText(c.displayKey(), x, y, 0xffe2c4ff);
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
        if ("constellation".equals(id().getPath())) {
            return loc("astralsorcery.constellation." + key);
        }
        if ("will".equals(id().getPath()) && key.matches("default|corrosive|destructive|vengeful|steadfast")) {
            return loc("top.mmceu.will." + key);
        }
        if ("aura".equals(id().getPath()) && key.matches("overworld|nether|end")) {
            return loc("top.mmceu.aura." + key);
        }
        return key;
    }
}
