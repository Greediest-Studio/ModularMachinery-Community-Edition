package com.shiver.mmceu.machine.component;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.core.network.SyncRateLimiter;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.validation.StructureDiagnosticCodec;
import io.netty.buffer.ByteBuf;
import javax.annotation.Nullable;
import net.minecraft.util.ResourceLocation;

public final class DeltaSyncTracker {
    public static final int STATE = 1, STRUCTURE = 2, MODE = 4, SLOTS = 8, MODIFIERS = 16, DIAGNOSTIC = 32, COLOR = 64;
    public static final int ALL = 127;
    private final SyncRateLimiter limiter = new SyncRateLimiter();
    private int dirty;

    public void mark(int mask) {
        if (mask != 0) {
            dirty |= mask;
        }
    }

    @Nullable
    public Snapshot poll(TileController tile, long tick, int interval, boolean gui) {
        if (!gui && (dirty == 0 || !limiter.tryAcquire(tile.schedulerId(), tick, interval))) {
            return null;
        }
        Snapshot delta = new Snapshot(tile, tick, gui ? ALL : dirty);
        if (!gui) {
            dirty = 0;
        }
        return delta;
    }

    public static final class Progress {
        public final ResourceLocation recipe;
        public final int slotIndex, parallelism;
        public final long start, duration, elapsed;
        public final ExecutionSlotPool.SlotState state;

        Progress(ExecutionSlotPool.Slot slot) {
            slotIndex = slot.slotIndex();
            state = slot.state();
            recipe = slot.recipeId();
            parallelism = slot.parallelism();
            start = slot.startTick();
            duration = slot.durationTicks();
            elapsed = slot.elapsedTicks();
        }

        Progress(ByteBuf buf) {
            slotIndex = Math.toIntExact(PacketBufUtil.readVarLong(buf));
            state = value(ExecutionSlotPool.SlotState.values(), buf.readUnsignedByte());
            if (state == ExecutionSlotPool.SlotState.IDLE) {
                recipe = null;
                parallelism = 0;
                start = duration = elapsed = 0;
                return;
            }
            recipe = PacketBufUtil.readResourceLocation(buf);
            parallelism = Math.toIntExact(PacketBufUtil.readVarLong(buf));
            start = PacketBufUtil.readVarLong(buf);
            duration = PacketBufUtil.readVarLong(buf);
            elapsed = PacketBufUtil.readVarLong(buf);
            if (parallelism <= 0 || duration <= 0 || elapsed < 0 || elapsed > duration) {
                throw new IllegalArgumentException();
            }
        }

        public long interpolate(long ticksSinceSnapshot, boolean running) {
            return running ? elapsed + Math.min(duration - elapsed, Math.max(0, ticksSinceSnapshot)) : elapsed;
        }

        void write(ByteBuf buf) {
            PacketBufUtil.writeVarLong(buf, slotIndex);
            buf.writeByte(state.ordinal());
            if (recipe == null) {
                return;
            }
            PacketBufUtil.writeResourceLocation(buf, recipe);
            PacketBufUtil.writeVarLong(buf, parallelism);
            PacketBufUtil.writeVarLong(buf, start);
            PacketBufUtil.writeVarLong(buf, duration);
            PacketBufUtil.writeVarLong(buf, elapsed);
        }
    }

    private static <T> T value(T[] values, int index) {
        if (index >= values.length) {
            throw new IllegalArgumentException("Invalid enum index");
        }
        return values[index];
    }

    public static final class Snapshot {
        public final int mask;
        public final long tick;
        public MachineState state;
        public DiagnosticMetrics.BlockingReason reason;
        public StructureDiagnostic diagnostic;
        public int mode, color, zeroCostMask;
        public int[] modeIndices;
        public long modeVersion, structureVersion, modifierVersion;
        public Progress[] slots;

        private Snapshot(TileController tile, long tick, int mask) {
            this.mask = mask;
            this.tick = tick;
            if (has(STATE)) {
                state = tile.state();
            }
            if (has(STRUCTURE)) {
                structureVersion = tile.structureVersion();
            }
            if (has(MODE)) {
                mode = tile.mode();
                modeIndices = tile.modes().indices();
                modeVersion = tile.modeVersion();
            }
            if (has(MODIFIERS)) {
                modifierVersion = tile.modifierVersion();
                zeroCostMask = tile.modifiers().resolved().zeroCostInputResourceMask;
            }
            if (has(COLOR)) {
                color = tile.color();
            }
            if (has(DIAGNOSTIC)) {
                diagnostic = tile.structure().diagnostic();
                reason = tile.metrics().reason();
            }
            if (has(SLOTS)) {
                slots = new Progress[tile.activeSlotCount()];
                int cursor = 0;
                for (int i = tile.nextActiveSlot(0); i >= 0; i = tile.nextActiveSlot(i + 1)) {
                    slots[cursor++] = new Progress(tile.slots().get(i));
                }
            }
        }

        public boolean has(int flag) {
            return (mask & flag) != 0;
        }

        public void write(ByteBuf buf) {
            buf.writeByte(mask);
            PacketBufUtil.writeVarLong(buf, tick);
            if (has(STATE)) {
                buf.writeByte(state.ordinal());
            }
            if (has(STRUCTURE)) {
                PacketBufUtil.writeVarLong(buf, structureVersion);
            }
            if (has(MODE)) {
                PacketBufUtil.writeVarLong(buf, modeIndices.length);
                for (int selected : modeIndices) {
                    PacketBufUtil.writeVarLong(buf, selected);
                }
                PacketBufUtil.writeVarLong(buf, modeVersion);
            }
            if (has(MODIFIERS)) {
                PacketBufUtil.writeVarLong(buf, modifierVersion);
                buf.writeInt(zeroCostMask);
            }
            if (has(COLOR)) {
                buf.writeMedium(color);
            }
            if (has(DIAGNOSTIC)) {
                buf.writeByte(reason.ordinal());
                StructureDiagnosticCodec.write(buf, diagnostic);
            }
            if (has(SLOTS)) {
                PacketBufUtil.writeVarLong(buf, slots.length);
                for (Progress slot : slots) {
                    slot.write(buf);
                }
            }
        }

        public Snapshot(ByteBuf buf) {
            mask = buf.readUnsignedByte();
            if ((mask & ~ALL) != 0) {
                throw new IllegalArgumentException("Invalid delta mask");
            }
            tick = PacketBufUtil.readVarLong(buf);
            if (has(STATE)) {
                state = value(MachineState.values(), buf.readUnsignedByte());
            }
            if (has(STRUCTURE)) {
                structureVersion = PacketBufUtil.readVarLong(buf);
            }
            if (has(MODE)) {
                int count = Math.toIntExact(PacketBufUtil.readVarLong(buf));
                if (count < 1 || count > buf.readableBytes()) {
                    throw new IllegalArgumentException("Invalid mode groups");
                }
                modeIndices = new int[count];
                for (int i = 0; i < count; i++) {
                    modeIndices[i] = Math.toIntExact(PacketBufUtil.readVarLong(buf));
                }
                mode = modeIndices[0];
                modeVersion = PacketBufUtil.readVarLong(buf);
            }
            if (has(MODIFIERS)) {
                modifierVersion = PacketBufUtil.readVarLong(buf);
                zeroCostMask = buf.readInt();
            }
            if (has(COLOR)) {
                color = buf.readUnsignedMedium();
            }
            if (has(DIAGNOSTIC)) {
                reason = value(DiagnosticMetrics.BlockingReason.values(), buf.readUnsignedByte());
                diagnostic = StructureDiagnosticCodec.read(buf);
            }
            if (has(SLOTS)) {
                int size = Math.toIntExact(PacketBufUtil.readVarLong(buf));
                if (size < 0 || size > buf.readableBytes()) {
                    throw new IllegalArgumentException("Invalid slot count");
                }
                slots = new Progress[size];
                for (int i = 0; i < size; i++) {
                    slots[i] = new Progress(buf);
                }
            }
        }
    }
}
