package com.shiver.mmceu.compat.magic.thaumcraft;

import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType.NetworkInput;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import thaumcraft.api.aspects.Aspect;

/** One transaction action per contributing ME supply, even across tagged or grouped input buses. */
final class AspectNetworkTransfer implements TransactionLog.Action {
    private final Object key;
    private final List<NetworkInput> participants = new ArrayList<>(1);
    private final Map<Aspect, Long> staged = new LinkedHashMap<>();
    private final Map<Aspect, Long> extracted = new LinkedHashMap<>();
    private NetworkInput source;
    private Aspect rejected;
    private long available;

    private AspectNetworkTransfer(Object key) {
        this.key = key;
    }

    static long reserve(NetworkInput net, Aspect aspect, long requested, TransactionLog tx) {
        if (!net.isNetworkOnline()) return 0L;
        long stock = net.snapshotAmount(aspect);
        if (stock <= 0L) return 0L;
        Object key = Objects.requireNonNull(net.sharedSupplyKey());
        AspectNetworkTransfer action = tx.findShared(key, AspectNetworkTransfer.class);
        long already = action == null ? 0L : action.staged.getOrDefault(aspect, 0L);
        long take = Math.min(requested, stock - already);
        if (take <= 0L) return 0L;
        if (action == null) tx.record(action = new AspectNetworkTransfer(key));
        action.addParticipant(net);
        action.staged.put(aspect, already + take);
        return take;
    }

    private void addParticipant(NetworkInput net) {
        for (NetworkInput existing : participants) if (existing == net) return;
        participants.add(net);
    }

    @Override
    public Object owner() {
        return key;
    }

    private boolean connected(NetworkInput net) {
        return net.isNetworkOnline() && key.equals(net.sharedSupplyKey());
    }

    private NetworkInput live() {
        for (NetworkInput net : participants) if (connected(net)) return net;
        throw new TransactionLog.TransferRejected("ME essentia network offline or detached");
    }

    private void check(Aspect aspect, long required, long actual) {
        if (actual < required) {
            rejected = aspect;
            available = Math.max(0L, actual);
            throw new TransactionLog.TransferRejected(
                    "Insufficient ME " + aspect.getTag() + ", needed " + required + ", available " + actual);
        }
    }

    @Override
    public void validate() {
        NetworkInput net = live();
        staged.forEach((aspect, amount) -> check(aspect, amount, net.simulateExtract(aspect, amount)));
    }

    @Override
    public void commit() {
        source = live();
        for (Map.Entry<Aspect, Long> entry : staged.entrySet()) {
            Aspect aspect = entry.getKey();
            long required = entry.getValue();
            long taken = 0L;
            // Journal each completed ThE-sized slice before attempting the next one.
            while (taken < required) {
                if (!connected(source)) throw new TransactionLog.TransferRejected("ME network changed during debit");
                long slice = Math.min(Integer.MAX_VALUE, required - taken);
                long n = source.modulateExtract(aspect, slice);
                if (n > 0) {
                    taken += n;
                    extracted.put(aspect, taken);
                }
                if (n < slice) break;
            }
            check(aspect, required, taken);
        }
        if (!connected(source)) throw new TransactionLog.TransferRejected("ME network changed during debit");
        source.applyDebits(key, extracted);
    }

    private long restore(NetworkInput net, Aspect aspect, long remaining) {
        while (remaining > 0 && connected(net)) {
            long slice = Math.min(Integer.MAX_VALUE, remaining);
            long accepted;
            try {
                accepted = net.modulateRestore(aspect, slice);
            } catch (RuntimeException failure) {
                Logger.getLogger(AspectNetworkTransfer.class.getName())
                        .log(Level.WARNING, "ME refused essentia refund", failure);
                break;
            }
            remaining -= Math.max(0L, Math.min(slice, accepted));
            if (accepted < slice) break;
        }
        return remaining;
    }

    @Override
    public void rollback() {
        if (extracted.isEmpty() && rejected == null) return;
        for (Map.Entry<Aspect, Long> entry : extracted.entrySet()) {
            Aspect aspect = entry.getKey();
            long left = restore(source, aspect, entry.getValue());
            for (NetworkInput peer : participants) {
                if (left == 0) break;
                if (peer != source) left = restore(peer, aspect, left);
            }
            if (left > 0) source.refunds().credit(aspect, left);
        }
        for (NetworkInput net : participants) {
            if (connected(net)) {
                net.reconcile(key, rejected, available);
                return;
            }
        }
    }
}
