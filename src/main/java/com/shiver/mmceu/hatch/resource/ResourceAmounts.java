package com.shiver.mmceu.hatch.resource;

import com.google.gson.JsonObject;

public final class ResourceAmounts {
    private ResourceAmounts() {}

    public static long nonNegative(long amount) {
        if (amount < 0) throw new IllegalArgumentException("Negative resource amount");
        return amount;
    }

    public static long read(JsonObject json) {
        return nonNegative(json.getAsJsonPrimitive("amount").getAsBigDecimal().longValueExact());
    }

    public static long add(long a, long b) {
        return b > Long.MAX_VALUE - a ? Long.MAX_VALUE : a + b;
    }

    /** An unrepresentable demand must fail, even if the saturated balance is Long.MAX_VALUE. */
    public static long required(long amount, int parallel) {
        if (parallel < 0 || (parallel > 0 && amount > Long.MAX_VALUE / parallel)) return -1;
        return amount * parallel;
    }

    public static int parallel(long available, long cost, int cap) {
        return cap <= 0 ? 0 : cost == 0 ? cap : (int) Math.min(available / cost, cap);
    }

    static int narrow(long amount) { return (int) Math.min(amount, Integer.MAX_VALUE); }
}
