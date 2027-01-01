package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.CompiledRecipe.Bucket;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.hatch.resource.ItemLedger;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemResourceType;
import com.shiver.mmceu.hatch.resource.ResourceAmounts;
import java.util.Arrays;
import java.util.List;
import net.minecraftforge.items.IItemHandler;

final class ItemAllocation {
    private static final ThreadLocal<ItemAllocation> LOCAL = ThreadLocal.withInitial(ItemAllocation::new);

    static ItemAllocation current() {
        return LOCAL.get();
    }

    static boolean required(Bucket b) {
        if (b.size() < 2 || !(b.type instanceof ItemResourceType)) {
            return false;
        }
        int flexible = 0;
        for (int i = 0; i < b.size(); i++) {
            if (!b.get(i).selectorTag.isEmpty()) {
                return true;
            }
            if (b.get(i).specificity() < 2 && ++flexible > 1) {
                return true;
            }
        }
        return false;
    }

    private int[] queue = new int[0], parent = new int[0];
    private long[] remaining = new long[0], flow = new long[0];
    private boolean[] allowed = new boolean[0];
    private int rows, slots;
    private int[] order;

    private int entry(int i) {
        return order == null ? i : order[i];
    }

    private void prepare(Bucket b, ItemLedger ledger, RecipeInventory.Scope scope) {
        slots = ledger.entryCount();
        order = scope == null ? null : scope.itemOrder(b.ordinal, ledger);
        rows = b.size();
        int edges = Math.multiplyExact(rows, slots);
        if (edges > flow.length) {
            allowed = new boolean[edges];
            flow = new long[edges];
        }
        if (slots > remaining.length) {
            remaining = new long[slots];
        }
        if (rows + slots > parent.length) {
            parent = new int[rows + slots];
            queue = new int[parent.length];
        }
        for (int i = 0; i < rows; i++) {
            RecipeRequirement<?, ?, ?> line = b.get(i);
            List<Object> selected = scope == null || line.selectorTag.isEmpty()
                    ? null
                    : scope.handlers(b.ordinal, true, line.selectorTag);
            for (int s = 0; s < slots; s++) {
                allowed[i * slots + s] = ledger.accepts(entry(s), (ItemRequirementStack) line.stack)
                        && (selected == null
                                || contains(
                                        selected,
                                        scope.ledgerHandlers(b.ordinal).get(ledger.sourceAt(entry(s)))));
            }
        }
    }

    private static boolean contains(List<Object> handlers, Object target) {
        for (Object handler : handlers) {
            if (handler == target) {
                return true;
            }
        }
        return false;
    }

    int limit(Bucket b, ItemLedger ledger, RecipeInventory.Scope scope, double multiplier, int cap) {
        prepare(b, ledger, scope);
        if (fitsBoth(b, ledger, multiplier, cap)) {
            return cap;
        }
        int low = 0, high = cap - 1;
        while (low < high) {
            int p = low + ((high - low + 1) >>> 1);
            if (fitsBoth(b, ledger, multiplier, p)) {
                low = p;
            } else {
                high = p - 1;
            }
        }
        return low;
    }

    private boolean fitsBoth(Bucket b, ItemLedger ledger, double multiplier, int parallel) {
        if (!fits(b, ledger, multiplier, parallel, false)) return false;
        for (int i = 0; i < rows; i++) {
            if (b.get(i).perTick) return fits(b, ledger, multiplier, parallel, true);
        }
        return true;
    }

    private boolean fits(Bucket b, ItemLedger ledger, double multiplier, int parallel, boolean ticking) {
        Arrays.fill(flow, 0, slots * rows, 0);
        for (int s = 0; s < slots; s++) {
            remaining[s] = ledger.amountAt(entry(s));
        }
        for (int i = 0; i < rows; i++) {
            RecipeRequirement<?, ?, ?> line = b.get(i);
            if (line.isTriggered() || ticking != line.perTick) {
                continue;
            }
            long unit = ParallelRecipeSolver.amount(line, multiplier, 1);
            if (line.chance == 0) {
                long need = ResourceAmounts.required(unit, line.fixedAmount ? 1 : parallel);
                if (need < 0) return false;
                for (int s = 0; s < slots && need > 0; s++) {
                    if (allowed[i * slots + s]) {
                        need -= ledger.amountAt(entry(s));
                    }
                }
                if (need > 0) {
                    return false;
                }
                continue;
            }
            long demand = ResourceAmounts.required(unit, line.fixedAmount ? 1 : parallel);
            if (demand < 0) {
                return false;
            }
            while (demand > 0) {
                long sent = augment(i, demand);
                if (sent == 0) {
                    return false;
                }
                demand -= sent;
            }
        }
        return true;
    }

    private long augment(int root, long amount) {
        Arrays.fill(parent, 0, rows + slots, -1);
        parent[root] = root;
        queue[0] = root;
        int tail = 1;
        for (int head = 0; head < tail; head++) {
            int node = queue[head];
            if (node >= rows) {
                int s = node - rows;
                for (int i = 0; i < rows; i++) {
                    if (parent[i] >= 0 || flow[i * slots + s] == 0) {
                        continue;
                    }
                    parent[i] = node;
                    queue[tail++] = i;
                }
                continue;
            }
            for (int s = 0; s < slots; s++) {
                if (!allowed[node * slots + s] || parent[rows + s] >= 0) {
                    continue;
                }
                parent[rows + s] = node;
                if (remaining[s] == 0) {
                    queue[tail++] = rows + s;
                    continue;
                }
                long sent = Math.min(amount, remaining[s]);
                for (int i = node; i != root; i = parent[parent[i]]) {
                    sent = Math.min(sent, flow[i * slots + parent[i] - rows]);
                }
                remaining[s] -= sent;
                for (int v = rows + s; ; v = parent[parent[v]]) {
                    int i = parent[v];
                    flow[i * slots + v - rows] += sent;
                    if (i == root) {
                        break;
                    }
                    flow[i * slots + parent[i] - rows] -= sent;
                }
                return sent;
            }
        }
        return 0;
    }

    boolean reserve(
            Bucket b,
            RecipeInventory.Scope scope,
            double factor,
            int p,
            RecipeExecution.Line[] lines,
            int offset,
            boolean tick,
            TransactionLog tx) {
        ItemLedger ledger = (ItemLedger) scope.balances[b.ordinal];
        prepare(b, ledger, scope);
        if (!fits(b, ledger, factor, p, tick)) {
            return false;
        }
        List<Object> handlers = scope.ledgerHandlers(b.ordinal);
        for (int i = 0; i < rows; i++) {
            RecipeExecution.Line line = lines[offset + i];
            if (line.stack == null || line.requirement.isTriggered() || tick != line.requirement.perTick) {
                continue;
            }
            for (int s = 0; s < slots; s++) {
                int count = Math.toIntExact(flow[i * slots + s]);
                if (count == 0) {
                    continue;
                }
                IItemHandler handler = (IItemHandler) handlers.get(ledger.sourceAt(entry(s)));
                if (!((ItemResourceType) b.type)
                        .reserveSlot(handler, ledger.slotAt(entry(s)), (ItemRequirementStack) line.stack, count, tx)) {
                    return false;
                }
            }
        }
        return true;
    }
}
