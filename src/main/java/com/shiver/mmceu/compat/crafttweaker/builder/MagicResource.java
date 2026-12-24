package com.shiver.mmceu.compat.crafttweaker.builder;

import com.google.gson.JsonObject;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.*;
import com.shiver.mmceu.hatch.resource.BaseResourceType;
import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import java.util.*;
import java.util.function.Consumer;

/** A provider supplies only the balances and reservations it supports. Missing providers cannot grant free magic. */
public final class MagicResource extends BaseResourceType<String, MagicResource.Cost, MagicResource.Provider> {
    public static final MagicResource INSTANCE = new MagicResource();
    private MagicResource() { super("magic", Provider.class); }

    public interface Provider {
        void collect(Map<String, Long> balances);
        long stage(Cost cost, long units, boolean output, TransactionLog log);
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final String kind, variant;
        public final double value;
        public final int min, max;
        private final long units;

        public Cost(String kind, String variant, double value, int min, int max) {
            this(kind, variant, value, min, max, 1);
        }
        private Cost(String kind, String variant, double value, int min, int max, long units) {
            if (!Double.isFinite(value) || value < 0 || max < min || units < 0)
                throw new IllegalArgumentException("Invalid magic cost");
            this.kind = kind;
            this.variant = variant;
            this.value = value;
            this.min = min;
            this.max = max;
            this.units = units;
        }
        @Override public String displayKey() { return kind + " " + variant + " " + value; }
        public String key() { return kind + "/" + variant + "/" + value + "/" + min + "/" + max; }
        @Override public long amount() { return units; }
        @Override public Cost withAmount(long count) { return new Cost(kind, variant, value, min, max, count); }
        @Override public boolean sameKey(Cost other) { return key().equals(other.key()); }
    }

    private static final class Ledger implements ResourceLedgerView<String, Cost> {
        final Map<String, Long> balances = new HashMap<>();
        @Override public void clear() { balances.clear(); }
        @Override public boolean isEmpty() { return balances.isEmpty(); }
        @Override public long available(String key) { return balances.getOrDefault(key, 0L); }
        @Override public void copyResidualsTo(ResourceLedgerView<String, Cost> other) {
            other.clear();
            ((Ledger) other).balances.putAll(balances);
        }
        @Override public boolean tryDeduct(Cost cost, int count) {
            long available = available(cost.key());
            if (cost.units > 0 && available / cost.units < count) return false;
            balances.put(cost.key(), available - cost.units * count);
            return true;
        }
    }

    @Override public void collectIndexKeys(Cost cost, Consumer<String> sink) { sink.accept(cost.key()); }
    @Override public ResourceLedgerView<String, Cost> createLedgerView() { return new Ledger(); }
    @Override public void accumulateIntoLedger(Provider handler, ResourceLedgerView<String, Cost> ledger) {
        handler.collect(((Ledger) ledger).balances);
    }
    @Override public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<String, Cost> ledger) {
        return cost.units == 0 ? cap : (int) Math.min(cap, ledger.available(cost.key()) / cost.units);
    }
    @Override protected long amount(Cost cost) { return cost.units; }
    @Override protected long stage(Provider handler, Cost cost, long units, boolean output, TransactionLog log) {
        return handler.stage(cost, units, output, log);
    }
    @Override public Cost deserializeFromJson(JsonObject json) {
        return new Cost(json.get("kind").getAsString(), json.has("variant") ? json.get("variant").getAsString() : "",
                json.get("amount").getAsDouble(), json.has("min") ? json.get("min").getAsInt() : Integer.MIN_VALUE,
                json.has("max") ? json.get("max").getAsInt() : Integer.MAX_VALUE);
    }
    @Override public void writeStack(ByteBuf buf, Cost cost) {
        ByteBufUtils.writeUTF8String(buf, cost.kind);
        ByteBufUtils.writeUTF8String(buf, cost.variant);
        buf.writeDouble(cost.value).writeInt(cost.min).writeInt(cost.max).writeLong(cost.units);
    }
    @Override public Cost readStack(ByteBuf buf) {
        return new Cost(ByteBufUtils.readUTF8String(buf), ByteBufUtils.readUTF8String(buf),
                buf.readDouble(), buf.readInt(), buf.readInt(), buf.readLong());
    }
}
