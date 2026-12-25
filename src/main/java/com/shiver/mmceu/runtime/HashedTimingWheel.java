package com.shiver.mmceu.runtime;

import java.util.function.Consumer;

public final class HashedTimingWheel {
    private static final int MASK = 511;
    private final TimerEntry[] buckets = new TimerEntry[MASK + 1];
    private final TimerEntry due = new TimerEntry();
    private long tick;
    private int size;

    public HashedTimingWheel() {
        this(0);
    }

    public HashedTimingWheel(long initialTick) {
        tick = initialTick;
        for (int i = 0; i < buckets.length; i++) {
            buckets[i] = new TimerEntry();
        }
    }

    public static class TimerEntry {
        private TimerEntry prev = this, next = this;
        private HashedTimingWheel owner;
        private int remainingRounds;
        private long targetTick;

        public boolean scheduled() {
            return owner != null;
        }

        public long targetTick() {
            return targetTick;
        }

        private void unlink() {
            prev.next = next;
            next.prev = prev;
            prev = next = this;
        }

        private void append(TimerEntry entry) {
            entry.prev = prev;
            entry.next = this;
            prev.next = entry;
            prev = entry;
        }
    }

    public long currentTick() {
        return tick;
    }

    public int size() {
        return size;
    }

    public void schedule(long targetTick, TimerEntry entry) {
        if (targetTick <= tick) {
            throw new IllegalArgumentException("Timer must be in the future");
        }
        if (entry.scheduled()) {
            throw new IllegalStateException("Timer already scheduled");
        }
        long distance = Math.subtractExact(targetTick, tick);
        entry.remainingRounds = rounds(distance);
        entry.targetTick = targetTick;
        entry.owner = this;
        buckets[(int) targetTick & MASK].append(entry);
        size++;
    }

    static int rounds(long duration) {
        return Math.toIntExact((duration - 1) >>> 9);
    }

    public boolean cancel(TimerEntry entry) {
        if (entry.owner != this) {
            return false;
        }
        entry.unlink();
        entry.owner = null;
        size--;
        return true;
    }

    public void advanceTo(long currentTick, Consumer<TimerEntry> consumer) {
        if (currentTick < tick) {
            throw new IllegalArgumentException("Time moved backwards");
        }
        while (tick < currentTick) {
            if (size == 0) {
                tick = currentTick;
                return;
            }
            TimerEntry bucket = buckets[(int) ++tick & MASK];
            for (TimerEntry entry = bucket.next, next; entry != bucket; entry = next) {
                next = entry.next;
                if (entry.remainingRounds > 0) {
                    entry.remainingRounds--;
                } else {
                    entry.unlink();
                    due.append(entry);
                }
            }
            while (due.next != due) {
                TimerEntry entry = due.next;
                cancel(entry);
                consumer.accept(entry);
            }
        }
    }
}
