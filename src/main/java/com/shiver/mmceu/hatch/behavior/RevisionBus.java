package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.hatch.RevisionListener;
import java.util.Arrays;
import java.util.Objects;

public final class RevisionBus {
    private static final RevisionListener[] EMPTY = new RevisionListener[0];
    private RevisionListener[] subscribers = EMPTY;
    private long revision, lastTick;
    private int sent;

    public long getRevision() {
        return revision;
    }

    public void subscribe(RevisionListener listener) {
        Objects.requireNonNull(listener);
        for (RevisionListener existing : subscribers) {
            if (existing == listener) {
                return;
            }
        }
        subscribers = Arrays.copyOf(subscribers, subscribers.length + 1);
        subscribers[subscribers.length - 1] = listener;
    }

    public void unsubscribe(RevisionListener listener) {
        for (int i = 0; i < subscribers.length; i++) {
            if (subscribers[i] != listener) {
                continue;
            }
            RevisionListener[] next = Arrays.copyOf(subscribers, subscribers.length - 1);
            System.arraycopy(subscribers, i + 1, next, i, next.length - i);
            subscribers = next;
            return;
        }
    }

    public void resetCoalescingWindow() {
        sent = 0;
    }

    public void clearSubscribers() {
        subscribers = EMPTY;
        resetCoalescingWindow();
    }

    public void restore(long value) {
        revision = Math.max(revision, value);
        resetCoalescingWindow();
    }

    public void changed(long tick, int mask) {
        if (mask == 0) {
            return;
        }
        long current = ++revision;
        if (subscribers.length == 0) {
            return;
        }
        if (tick != lastTick) {
            lastTick = tick;
            sent = 0;
        }
        int fresh = mask & (~sent | ResourceMask.UPGRADE | ResourceMask.SERVICE);
        if (fresh == 0) {
            return;
        }
        sent |= fresh;
        for (RevisionListener listener : subscribers) {
            listener.onHatchChanged(current, fresh);
        }
    }
}
