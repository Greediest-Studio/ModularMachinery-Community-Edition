package com.shiver.mmceu.compat.multichunk;

import com.github.bsideup.jabel.Desugar;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType.Cost;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType.DistributionMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Allocation rules shared by frozen input search, transaction projections and live transfers. */
final class ChunkAllocation {
    private ChunkAllocation() {}

    @FunctionalInterface
    interface Source {
        /** Unloaded or unavailable chunks return NaN and are skipped. */
        double read(int x, int z);
    }

    @FunctionalInterface
    interface Transfer {
        /** Returns the actual amount accepted, in the range [0, requested]. */
        double move(int x, int z, double requested);
    }

    static double tol(double value) {
        return Math.min(1.0E-6D, Math.abs(value) * 1.0E-9D);
    }

    static double outputRoom(int cx, int cz, Cost cost, double hardCap, double target, Source source) {
        double cap = Math.min(hardCap, cost.maxPerChunk);
        double total = 0.0D;
        int r = cost.chunkRange;
        for (int x = cx - r; x <= cx + r; x++) {
            for (int z = cz - r; z <= cz + r; z++) {
                double room = cap - source.read(x, z);
                // Radiation has a Double.MAX_VALUE cap. Stop before the sum overflows.
                if (room >= target - total) return target;
                if (room > 0.0D) total += room;
            }
        }
        return total;
    }

    static double drain(int cx, int cz, Cost cost, double amount, Source source, Transfer transfer) {
        int r = cost.chunkRange;
        double remaining = amount;
        double eps = tol(amount);
        for (int x = cx - r; x <= cx + r && remaining > eps; x++) {
            for (int z = cz - r; z <= cz + r && remaining > eps; z++) {
                double available = source.read(x, z) - cost.minPerChunk;
                if (available > 0.0D) remaining -= transfer.move(x, z, Math.min(available, remaining));
            }
        }
        return remaining;
    }

    private static final class Chunk {
        final int x;
        final int z;
        double value;

        Chunk(int x, int z, double value) {
            this.x = x;
            this.z = z;
            this.value = value;
        }
    }

    static double fill(
            int cx,
            int cz,
            Cost cost,
            double amount,
            double cap,
            DistributionMode mode,
            Source source,
            Transfer transfer) {
        int r = cost.chunkRange;
        List<Chunk> chunks = new ArrayList<>(ChunkRangeReader.chunkCount(r));
        for (int x = cx - r; x <= cx + r; x++) {
            for (int z = cz - r; z <= cz + r; z++) {
                double value = source.read(x, z);
                if (value < cap) chunks.add(new Chunk(x, z, value));
            }
        }
        chunks.sort(Comparator.comparingDouble(c -> c.value));
        double remaining = amount;
        double eps = tol(amount);
        while (!chunks.isEmpty() && remaining > eps) {
            Target target = mode == DistributionMode.EQUALIZE
                    ? fillTarget(chunks, cap, remaining)
                    : new Target(chunks.size(), cap, 0.0D);
            boolean rejected = false;
            for (int i = 0; i < target.count && remaining > eps; i++) {
                Chunk chunk = chunks.get(i);
                double requested =
                        Math.min(remaining, Math.min(cap - chunk.value, target.base - chunk.value + target.rise));
                if (requested <= 0.0D) continue;
                double moved = transfer.move(chunk.x, chunk.z, requested);
                remaining -= moved;
                if (moved + tol(requested) < requested) {
                    // Exclude a rejecting destination from subsequent rounds.
                    chunk.value = cap;
                    rejected = true;
                } else {
                    chunk.value = target.base + target.rise;
                }
            }
            // All accepting chunks in the prefix are now level, so the survivors stay sorted.
            if (!rejected || mode == DistributionMode.LOWEST_FIRST) break;
            chunks.removeIf(chunk -> chunk.value >= cap);
        }
        return remaining;
    }

    // Keep the last rise separate so subtracting two large balances does not lose the requested delta.
    @Desugar
    private record Target(int count, double base, double rise) {}

    /** Raise the lowest prefix to each next level until the budget runs out, without any intermediate writes. */
    private static Target fillTarget(List<Chunk> chunks, double cap, double budget) {
        double level = chunks.get(0).value;
        for (int count = 1; count < chunks.size(); count++) {
            double next = chunks.get(count).value;
            double step = (next - level) * count;
            if (step >= budget) return new Target(count, level, budget / count);
            budget -= step;
            level = next;
        }
        return new Target(chunks.size(), level, Math.min(cap - level, budget / chunks.size()));
    }
}
