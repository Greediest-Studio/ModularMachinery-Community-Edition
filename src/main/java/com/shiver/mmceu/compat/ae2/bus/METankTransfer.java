package com.shiver.mmceu.compat.ae2.bus;

import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import javax.annotation.Nullable;

/** Both channels have one filter per tank. Their storage, filter table and stack types stay local to the channel. */
abstract class METankTransfer<T, F, S> {
    private final String channel;

    METankTransfer(String channel) {
        this.channel = channel;
    }

    abstract int size(T tanks);

    @Nullable
    abstract S content(T tanks, int slot);

    @Nullable
    abstract S filter(F filters, int slot);

    abstract int amount(S stack);

    abstract boolean same(S a, S b);

    abstract long stored(T tanks, S stack);

    abstract int fill(T tanks, S stack, int amount, boolean execute);

    abstract void drain(T tanks, S stack, int amount);

    @Nullable
    abstract S request(MENetworkTransferEndpoint endpoint, S filter, int amount);

    abstract int offer(MENetworkTransferEndpoint endpoint, S stack, int amount);

    private long target(F filters, S stack, int size) {
        long total = 0;
        for (int i = 0; i < size; i++) {
            S entry = filter(filters, i);
            if (entry != null && same(stack, entry)) total += amount(entry);
        }
        return total;
    }

    private int send(MENetworkTransferEndpoint endpoint, T tanks, S stack, int count) {
        int moved = offer(endpoint, stack, count);
        if (moved < 0 || moved > count) throw new IllegalStateException("Invalid " + channel + " transfer amount");
        if (moved > 0) drain(tanks, stack, moved);
        return moved;
    }

    // Return excess first so a replacement resource can reuse the released space in this tick.
    final boolean pull(MENetworkTransferEndpoint endpoint, T tanks, F filters) {
        boolean retry = false;
        int size = size(tanks);
        for (int i = 0; i < size; i++) {
            S stack = content(tanks, i);
            if (stack == null) continue;
            long excess = stored(tanks, stack) - target(filters, stack, size);
            if (excess <= 0) continue;
            int count = (int) Math.min(amount(stack), excess);
            int sent = send(endpoint, tanks, stack, count);
            retry |= sent > 0 && sent < count;
        }

        // A repeated filter contributes to the target but must not issue a second request.
        nextFilter:
        for (int i = 0; i < size; i++) {
            S entry = filter(filters, i);
            if (entry == null) continue;
            for (int j = 0; j < i; j++) {
                S earlier = filter(filters, j);
                if (earlier != null && same(entry, earlier)) continue nextFilter;
            }
            long needed = target(filters, entry, size) - stored(tanks, entry);
            if (needed <= 0) continue;
            int space = fill(tanks, entry, (int) Math.min(Integer.MAX_VALUE, needed), false);
            if (space <= 0) continue;
            S received = request(endpoint, entry, space);
            if (received == null || amount(received) <= 0) continue;
            int accepted = same(received, entry) ? fill(tanks, received, amount(received), true) : 0;
            retry |= accepted == Integer.MAX_VALUE && needed > accepted;
            int rest = amount(received) - accepted;
            if (rest > 0 && offer(endpoint, received, rest) != rest) {
                throw new IllegalStateException("Network refused " + channel + " transfer remainder");
            }
        }
        return retry;
    }

    final void push(MENetworkTransferEndpoint endpoint, T tanks, @Nullable F filters) {
        int size = size(tanks);
        for (int i = 0; i < size; i++) {
            S stack = content(tanks, i);
            if (stack == null || (filters != null && target(filters, stack, size) == 0)) continue;
            send(endpoint, tanks, stack, amount(stack));
        }
    }
}
