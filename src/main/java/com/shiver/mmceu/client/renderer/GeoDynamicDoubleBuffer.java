package com.shiver.mmceu.client.renderer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Single render consumer. A writer owns back from IDLE -> WRITING -> READY.
 * Only the consumer can swap slots and release the old front back to IDLE.
 * A slow reader therefore never races a second publication, even across many draws.
 */
public final class GeoDynamicDoubleBuffer {
    private static final int IDLE = 0, WRITING = 1, READY = 2;
    private final AtomicInteger state = new AtomicInteger(IDLE);
    private final ByteBuffer[] slots;
    private final ByteBuffer[] views;
    private int front;
    private long sequence;

    public GeoDynamicDoubleBuffer(int bytes) {
        if (bytes <= 0) throw new IllegalArgumentException("Empty frame");
        slots = new ByteBuffer[] { allocate(bytes), allocate(bytes) };
        views = new ByteBuffer[] { readOnly(slots[0]), readOnly(slots[1]) };
        views[0].limit(0);
    }

    private static ByteBuffer readOnly(ByteBuffer slot) {
        return slot.asReadOnlyBuffer().order(slot.order());
    }

    private static ByteBuffer allocate(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    /** Reserve before scheduling to bound queued work to one job per controller. */
    public boolean reserve() { return state.compareAndSet(IDLE, WRITING); }

    public interface Writer {
        void fill(ByteBuffer target);
    }

    /** Called by the worker owning a successful reservation. */
    public void publish(Writer writer) {
        if (state.get() != WRITING) throw new IllegalStateException("No reservation");
        ByteBuffer back = slots[front ^ 1];
        boolean complete = false;
        try {
            back.clear();
            writer.fill(back);
            back.flip();
            complete = true;
        } finally {
            state.set(complete ? READY : IDLE);
        }
    }

    public void cancelReservation() {
        state.compareAndSet(WRITING, IDLE);
    }

    /** Render thread only, at frame boundaries after all previous draws have returned. */
    public boolean consume() {
        if (state.get() != READY) return false;
        front ^= 1;
        views[front].position(0);
        views[front].limit(slots[front].limit());
        sequence++;
        state.set(IDLE);
        return true;
    }

    /** Borrowed until the next consume. The caller must not retain or modify the contents. */
    public ByteBuffer front() { return views[front]; }
    public long sequence() { return sequence; }
}
