package com.shiver.mmceu.compat.ae2.pattern;

import java.util.BitSet;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;

public final class PatternBlockingStateMachine {
    public enum Mode {
        DEFAULT,
        BLOCKING_MODE,
        CRAFTING_LOCK,
        SMART_BLOCKING,
        ISOLATED
    }

    private Mode mode;
    private String currentPattern;
    private boolean busy;

    public boolean busy() {
        return busy;
    }

    public boolean completeCraft() {
        boolean wasBusy = busy;
        busy = false;
        return wasBusy;
    }

    private boolean returning;
    private final BitSet running = new BitSet();

    public PatternBlockingStateMachine() {
        this(Mode.DEFAULT);
    }

    public PatternBlockingStateMachine(Mode mode) {
        this.mode = Objects.requireNonNull(mode);
    }

    public Mode mode() {
        return mode;
    }

    @Nullable
    public String currentPattern() {
        return currentPattern;
    }

    public boolean returning() {
        return returning;
    }

    public boolean running(int slot) {
        return running.get(slot);
    }

    public void setMode(Mode value) {
        if (mode != value) {
            mode = Objects.requireNonNull(value);
            onResidualReturned();
        }
    }

    public boolean canAcceptPush(int slot, String patternKey, boolean slotBufferEmpty, boolean anyBufferEmpty) {
        if (slot < 0 || patternKey == null || patternKey.trim().isEmpty()) {
            return false;
        }
        if (anyBufferEmpty && (currentPattern != null || returning)) {
            onBuffersEmpty();
        }
        if (returning) {
            return false;
        }
        switch (mode) {
            case DEFAULT:
                return true;
            case BLOCKING_MODE:
                return anyBufferEmpty;
            case CRAFTING_LOCK:
                return !busy;
            case SMART_BLOCKING:
                return anyBufferEmpty || patternKey.equals(currentPattern);
            case ISOLATED:
                return slotBufferEmpty && !running.get(slot);
            default:
                throw new AssertionError(mode);
        }
    }

    public void onPatternPushed(int slot, String patternKey) {
        if (slot < 0 || patternKey == null || patternKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Invalid pattern");
        }
        if (mode == Mode.CRAFTING_LOCK) busy = true;
        if (mode == Mode.SMART_BLOCKING || mode == Mode.BLOCKING_MODE) {
            currentPattern = patternKey;
        }
    }

    public void onRecipeStarted(int slot) {
        running.set(slot);
    }

    public void onRecipeFinished(int slot) {
        running.clear(slot);
    }

    public void onMachineCompleted() {
        running.clear();
    }

    public void requestReturnResidual() {
        returning = true;
    }

    public void onResidualReturned() {
        busy = false;
        onBuffersEmpty();
    }

    public void onBuffersEmpty() {
        running.clear();
        currentPattern = null;
        returning = false;
    }

    public void writeToNbt(NBTTagCompound tag) {
        tag.setString("Mode", mode.name());
        tag.setBoolean("CraftingBusy", busy);
        if (currentPattern != null) {
            tag.setString("CurrentPattern", currentPattern);
        }
        tag.setBoolean("Returning", returning);
    }

    public void readFromNbt(NBTTagCompound tag) {
        mode = tag.hasKey("Mode") ? Mode.valueOf(tag.getString("Mode")) : Mode.DEFAULT;
        busy = mode == Mode.CRAFTING_LOCK && tag.getBoolean("CraftingBusy");
        currentPattern = tag.hasKey("CurrentPattern") ? tag.getString("CurrentPattern") : null;
        returning = tag.getBoolean("Returning");
        running.clear();
    }
}
