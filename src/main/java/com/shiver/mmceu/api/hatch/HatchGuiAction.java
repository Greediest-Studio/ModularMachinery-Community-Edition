package com.shiver.mmceu.api.hatch;

import java.util.Objects;
import javax.annotation.Nullable;

public final class HatchGuiAction {
    public enum Type {
        TANK_SCROLL,
        TANK_INTERACT,
        SET_PARALLEL,
        SET_GROUP_ID,
        SET_GROUP_ISOLATED,
        SET_SMART_VALUE,
        SET_TEXT,
        CONTROL_STEP,
        CONTROL_EXACT
    }

    private final Type type;
    private final int index;
    private final int amount;
    private final String text;

    private HatchGuiAction(Type type, int index, int amount, @Nullable String text) {
        this.type = Objects.requireNonNull(type);
        this.index = index;
        this.amount = amount;
        this.text = text == null ? "" : text;
    }

    public static HatchGuiAction tankScroll(int slot, int steps) {
        return new HatchGuiAction(Type.TANK_SCROLL, slot, steps, "");
    }

    public static HatchGuiAction tankInteract() {
        return tankInteract(0);
    }

    public static HatchGuiAction tankInteract(int index) {
        return new HatchGuiAction(Type.TANK_INTERACT, index, 0, "");
    }

    public static HatchGuiAction setParallel(int value) {
        return new HatchGuiAction(Type.SET_PARALLEL, 0, value, "");
    }

    public static HatchGuiAction setGroupId(int groupId) {
        return new HatchGuiAction(Type.SET_GROUP_ID, 0, groupId, "");
    }

    public static HatchGuiAction setGroupIsolated(boolean isolated) {
        return new HatchGuiAction(Type.SET_GROUP_ISOLATED, 0, isolated ? 1 : 0, "");
    }

    public static HatchGuiAction setSmartValueBits(int rawFloatBits) {
        return new HatchGuiAction(Type.SET_SMART_VALUE, 0, rawFloatBits, "");
    }

    public static HatchGuiAction setSmartValue(float value) {
        return setSmartValueBits(Float.floatToRawIntBits(value));
    }

    public static HatchGuiAction setText(int fieldIndex, String text) {
        return new HatchGuiAction(Type.SET_TEXT, fieldIndex, 0, text);
    }

    public static HatchGuiAction controlStep(int delta) {
        return new HatchGuiAction(Type.CONTROL_STEP, 0, Integer.signum(delta), "");
    }

    public static HatchGuiAction controlExact(int value) {
        return new HatchGuiAction(Type.CONTROL_EXACT, 1, value, "");
    }

    public Type type() {
        return type;
    }

    public int index() {
        return index;
    }

    public int amount() {
        return amount;
    }

    public boolean flag() {
        return amount != 0;
    }

    public float floatValue() {
        return Float.intBitsToFloat(amount);
    }

    public String text() {
        return text;
    }

    public static int adjustMillibuckets(int current, int delta, boolean shift) {
        if (current <= 0 || delta == 0) {
            return current;
        }
        long next = current + Integer.signum(delta) * (shift ? 10000L : 1000L);
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1000L, next));
    }
}
