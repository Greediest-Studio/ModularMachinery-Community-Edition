package com.shiver.mmceu.runtime;

import com.shiver.mmceu.api.machine.ScheduledMachine;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;

public final class SharedHatchGroupResolver {
    private final Long2ObjectLinkedOpenHashMap<ScheduledMachine> machines = new Long2ObjectLinkedOpenHashMap<>();
    private final Long2IntOpenHashMap groups = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap pending = new Long2IntOpenHashMap();
    private int[] previousJobs = new int[0];
    private AsyncWorkerPool.SerialQueue[] queues = new AsyncWorkerPool.SerialQueue[0];
    private int groupCount;
    private boolean dirty;

    public void register(ScheduledMachine machine) {
        if (machines.containsKey(machine.schedulerId())) {
            throw new IllegalStateException("Duplicate scheduler ID");
        }
        machines.put(machine.schedulerId(), machine);
        dirty = true;
    }

    public void unregister(ScheduledMachine machine) {
        if (machines.get(machine.schedulerId()) == machine) {
            machines.remove(machine.schedulerId());
            pending.remove(machine.schedulerId());
            dirty = true;
        }
    }

    public void topologyChanged() {
        dirty = true;
    }

    public int groupCount() {
        rebuild();
        return groupCount;
    }

    public int groupOf(long id) {
        rebuild();
        if (!groups.containsKey(id)) {
            throw new IllegalArgumentException("Unknown machine " + id);
        }
        return groups.get(id);
    }

    AsyncWorkerPool.SerialQueue serialQueue(long id) {
        int index = groupOf(id);
        return queues[index];
    }

    boolean ready(ScheduledMachine machine) {
        int group = groupOf(machine.schedulerId());
        return previousJobs[group] == 0;
    }

    void submitted(ScheduledMachine machine) {
        pending.addTo(machine.schedulerId(), 1);
    }

    void finished(ScheduledMachine machine) {
        long id = machine.schedulerId();
        if (machines.get(id) != machine) {
            return;
        }
        if (pending.addTo(id, -1) == 1) {
            pending.remove(id);
        }
        if (!dirty && previousJobs[groups.get(id)] > 0) {
            previousJobs[groups.get(id)]--;
        }
    }

    private void rebuild() {
        if (!dirty) {
            return;
        }
        ScheduledMachine[] list = machines.values().toArray(new ScheduledMachine[machines.size()]);
        int[] parent = new int[list.length];
        byte[] rank = new byte[list.length];
        Long2IntOpenHashMap firstOwner = new Long2IntOpenHashMap();
        firstOwner.defaultReturnValue(-1);
        for (int i = 0; i < list.length; i++) {
            parent[i] = i;
            for (long hatch : list[i].sharedHatchIds()) {
                int first = firstOwner.get(hatch);
                if (first < 0) {
                    firstOwner.put(hatch, i);
                } else {
                    union(parent, rank, first, i);
                }
            }
        }

        int[] sizes = new int[list.length];
        int[] previousQueue = new int[list.length];
        AsyncWorkerPool.SerialQueue[] oldQueues = queues;
        int[] oldBarriers = previousJobs;
        previousJobs = new int[list.length];
        groupCount = 0;
        queues = new AsyncWorkerPool.SerialQueue[list.length];
        for (int i = 0; i < list.length; i++) {
            int root = parent[i] = find(parent, i);
            sizes[root]++;
            long id = list[i].schedulerId();
            int jobs = pending.get(id);
            if (jobs == 0) {
                continue;
            }
            previousJobs[root] += jobs;
            int old = groups.get(id);
            if (oldQueues[old] == null
                    || oldBarriers[old] > 0
                    || (previousQueue[root] != 0 && previousQueue[root] != old + 1)) {
                previousQueue[root] = -1;
            } else {
                previousQueue[root] = old + 1;
            }
        }
        boolean[] reused = new boolean[oldQueues.length];
        for (int i = 0; i < list.length; i++) {
            if (sizes[i] == 0) {
                continue;
            }
            groupCount++;
            if (sizes[i] == 1) {
                previousJobs[i] = 0;
                continue;
            }
            int old = previousQueue[i] - 1;
            if (old >= 0 && !reused[old]) {
                queues[i] = oldQueues[old];
                reused[old] = true;
                previousJobs[i] = 0;
            } else {
                queues[i] = new AsyncWorkerPool.SerialQueue();
            }
        }
        groups.clear();
        for (int i = 0; i < list.length; i++) {
            groups.put(list[i].schedulerId(), parent[i]);
        }
        dirty = false;
    }

    private static int find(int[] parent, int i) {
        while (i != parent[i]) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private static void union(int[] parent, byte[] rank, int a, int b) {
        a = find(parent, a);
        b = find(parent, b);
        if (a == b) {
            return;
        }
        if (rank[a] < rank[b]) {
            parent[a] = b;
        } else {
            parent[b] = a;
            if (rank[a] == rank[b]) {
                rank[a]++;
            }
        }
    }
}
