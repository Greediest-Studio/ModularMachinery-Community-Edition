package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidLedger;
import com.shiver.mmceu.hatch.resource.ItemLedger;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemResourceType;
import com.shiver.mmceu.hatch.resource.OreMembership;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers;
import com.shiver.mmceu.recipe.ParallelRecipeSolver.Match;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.oredict.OreDictionary;

@SuppressWarnings({"rawtypes", "unchecked"})
public final class CompiledRecipeBook {
    private final CompiledRecipe[] recipes;
    private final Map<ResourceLocation, CompiledRecipe> byId = new HashMap<>();
    private final java.util.Set<String> boundThreads = new java.util.HashSet<>();
    private boolean hasUnboundThreadRecipe;
    private final ParallelRecipeSolver solver = new ParallelRecipeSolver();
    private final long[] alwaysEvaluateMask;
    private final long[][] resourceRequiredMask, modes;
    private final Index[] indices;
    private final int words;
    private int dynamicModes;
    private int inputTypes;
    private boolean fuelInputs;

    private final boolean[] reusableInputs;

    boolean hasFuelInputs() {
        return fuelInputs;
    }

    int inputTypes() {
        return inputTypes;
    }

    // Third-party ledgers may be stateful. Fuel checks can invoke mod hooks.
    private static boolean canReuseInputs(CompiledRecipe recipe) {
        if (recipe.hasAdvancedInputs || recipe.hasPreCheckMutator) return false;
        for (int i = 0; i < recipe.inputCount(); i++) {
            var bucket = recipe.input(i);
            if (!bucket.type.reusableInputSnapshots()) return false;
            if (bucket.type instanceof ItemResourceType) {
                for (int j = 0; j < bucket.size(); j++) {
                    ItemRequirementStack item = (ItemRequirementStack) bucket.get(j).stack;
                    if (item.isFuel() && !bucket.get(j).isTriggered()) return false;
                }
            }
        }
        return true;
    }

    private final Map<String, Map<Integer, Integer>> groupValues = new java.util.LinkedHashMap<>();
    private final long[][][] compatibleModes;

    private long[][][] compileModes() {
        for (CompiledRecipe recipe : recipes) {
            recipe.modeSelections.forEach((group, value) -> {
                Map<Integer, Integer> values = groupValues.computeIfAbsent(group, ignored -> new HashMap<>());
                values.putIfAbsent(value, values.size() + 1);
            });
        }
        long[][][] result = new long[groupValues.size()][][];
        int group = 0;
        for (Map.Entry<String, Map<Integer, Integer>> entry : groupValues.entrySet()) {
            long[][] masks = result[group++] = new long[entry.getValue().size() + 1][words];
            for (int rank = 0; rank < recipes.length; rank++) {
                Integer value = recipes[rank].modeSelections.get(entry.getKey());
                if (value == null) {
                    set(masks[0], rank);
                } else {
                    set(masks[entry.getValue().get(value)], rank);
                }
            }
            for (int j = 1; j < masks.length; j++) {
                for (int w = 0; w < words; w++) {
                    masks[j][w] |= masks[0][w];
                }
            }
        }
        return result;
    }

    private void intersectModes(long[] target, Map<String, Integer> selected) {
        if (compatibleModes.length == 0) {
            return;
        }
        int g = 0;
        for (Map.Entry<String, Map<Integer, Integer>> entry : groupValues.entrySet()) {
            Integer index = entry.getValue().get(selected.get(entry.getKey()));
            long[] mask = compatibleModes[g++][index == null ? 0 : index];
            for (int w = 0; w < words; w++) {
                target[w] &= mask[w];
            }
        }
    }

    private final ThreadLocal<Scratch> buffers;
    public final ResourceLocation machineId;
    final ResourceTypeRegistry registry;

    private static final class Index {
        final Int2ObjectOpenHashMap<long[]> fixed = new Int2ObjectOpenHashMap<>();
        final Map<OreMembership, long[]> ores = new HashMap<>(), tools = new HashMap<>();
        final Map<Object, long[]> keys = new HashMap<>();
        private volatile Int2ObjectOpenHashMap<long[]> items = fixed;
        private volatile long generation = -1;
        boolean used;

        Int2ObjectOpenHashMap<long[]> itemIndex() {
            if ((!ores.isEmpty() || !tools.isEmpty()) && generation != OreMembership.generation()) {
                refreshOres();
            }
            return items;
        }

        // Read only published membership arrays. In-flight searches keep the old, immutable map.
        private synchronized void refreshOres() {
            long current = OreMembership.generation();
            if (generation == current) return;
            if (changed(ores) || changed(tools)) {
                Int2ObjectOpenHashMap<long[]> next = fixed.clone();
                ores.forEach((ore, mask) -> ore.forEachKey(key -> merge(next, key, mask)));
                tools.forEach((ore, mask) -> ore.forEachKey(key -> merge(next, wildcard(key), mask)));
                items = next;
            }
            generation = current;
        }

        private boolean changed(Map<OreMembership, long[]> masks) {
            for (OreMembership ore : masks.keySet()) {
                if (ore.lastChange() > generation) return true;
            }
            return false;
        }

        private static void merge(Int2ObjectOpenHashMap<long[]> index, int key, long[] mask) {
            long[] existing = index.get(key);
            if (existing == null) {
                index.put(key, mask);
            } else if (existing != mask) {
                long[] merged = existing.clone();
                union(merged, mask);
                index.put(key, merged);
            }
        }
    }

    private static final class Scratch {
        final long[] hit;
        long[] sharedHit;
        long[][] candidates = new long[0][];

        Scratch(int words) {
            hit = new long[words];
        }

        long[][] acquire(int groups) {
            if (candidates.length != groups) {
                candidates = new long[groups][hit.length];
            }
            return candidates;
        }
    }

    public CompiledRecipeBook(ResourceTypeRegistry registry, ResourceLocation machine, Collection<CompiledRecipe> all) {
        this.registry = registry;
        machineId = machine;
        recipes = all.toArray(new CompiledRecipe[0]);
        Arrays.sort(
                recipes,
                Comparator.comparingInt((CompiledRecipe r) -> r.priority).thenComparing(r -> r.id.toString()));
        words = (recipes.length + 63) >>> 6;
        alwaysEvaluateMask = new long[words];
        reusableInputs = new boolean[recipes.length];
        modes = new long[32][words];
        compatibleModes = compileModes();
        resourceRequiredMask = new long[registry.size()][words];
        indices = new Index[registry.size()];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = new Index();
        }
        Int2IntOpenHashMap frequencies = itemFrequencies();
        for (int rank = 0; rank < recipes.length; rank++) {
            CompiledRecipe r = recipes[rank];
            reusableInputs[rank] = canReuseInputs(r);
            if (!machine.equals(r.machineId) || byId.put(r.id, r) != null) {
                throw new IllegalArgumentException("Invalid recipe " + r.id);
            }
            if (r.threadName.isEmpty()) {
                hasUnboundThreadRecipe = true;
            } else {
                boundThreads.add(r.threadName);
            }
            for (int m = 0; m < 32; m++) {
                if (!r.modeSelections.isEmpty() || (r.requiredModeMask & (1 << m)) != 0) {
                    set(modes[m], rank);
                }
            }
            boolean alwaysEvaluate = r.hasPreCheckMutator;
            for (int i = 0; i < r.inputCount(); i++) {
                CompiledRecipe.Bucket b = r.input(i);
                checkType(b);
                inputTypes |= 1 << b.ordinal;
                Index idx = indices[b.ordinal];
                int anchor = rarestInput(b, frequencies);
                for (int j = 0; j < b.size(); j++) {
                    RecipeRequirement line = b.get(j);
                    if (line.stack instanceof ItemRequirementStack stack) {
                        stack.prepareOreMembership();
                        if (stack.isFuel()) {
                            // Fuel has no item key. Only a worker that will actually probe
                            // it needs burn times frozen on the server thread.
                            if (!line.optional()
                                    && !line.isTriggered()
                                    && !r.hasAdvancedInputs
                                    && !r.hasPreCheckMutator) {
                                fuelInputs = true;
                            }
                            continue;
                        }
                    }
                    if (line.optional() || line.isTriggered()) continue;
                    if (!line.indexable || line.zeroable) {
                        alwaysEvaluate = true;
                    } else if (anchor < 0 || anchor == j) {
                        index(idx, b.ordinal, line, rank);
                    }
                }
            }
            for (int i = 0; i < r.outputCount(); i++) {
                checkType(r.output(i));
            }
            if (alwaysEvaluate) set(alwaysEvaluateMask, rank);
            if ((r.hasZeroableInput || r.hasPreCheckMutator) && !r.hasAdvancedInputs) {
                dynamicModes |= r.requiredModeMask;
            }
            if (r.conditional()
                    || r.maxThreads != Integer.MAX_VALUE
                    || !r.smartInterfaces.isEmpty()
                    || r.hasPreCheckMutator) {
                dynamicModes |= r.modeSelections.isEmpty() ? r.requiredModeMask : ~0;
            }
        }
        for (Index index : indices) {
            index.itemIndex();
        }
        buffers = ThreadLocal.withInitial(() -> new Scratch(words));
    }

    private void checkType(CompiledRecipe.Bucket bucket) {
        if (registry.getByOrdinal(bucket.ordinal) != bucket.type) {
            throw new IllegalArgumentException("Incompatible ordinals");
        }
    }

    private static void set(long[] bits, int rank) {
        bits[rank >>> 6] |= 1L << (rank & 63);
    }

    private static void union(long[] to, long[] from) {
        if (from != null) {
            for (int i = 0; i < to.length; i++) {
                to[i] |= from[i];
            }
        }
    }

    private long[] itemBits(Int2ObjectOpenHashMap<long[]> map, int key) {
        long[] bits = map.get(key);
        if (bits == null) {
            map.put(key, bits = new long[words]);
        }
        return bits;
    }

    private static boolean required(RecipeRequirement line) {
        return line.indexable && !line.zeroable && !line.optional() && !line.isTriggered();
    }

    private static boolean anchorable(RecipeRequirement line) {
        return line.stack instanceof ItemRequirementStack item
                && item.isExact()
                && required(line)
                && (item.spec == null || item.spec.consumeDurability <= 0);
    }

    private static int itemKey(RecipeRequirement line) {
        ItemRequirementStack item = (ItemRequirementStack) line.stack;
        return FlatItemStorage.key(item.item(), item.meta());
    }

    private Int2IntOpenHashMap itemFrequencies() {
        Int2IntOpenHashMap counts = new Int2IntOpenHashMap();
        Int2IntOpenHashMap last = new Int2IntOpenHashMap();
        for (int rank = 0; rank < recipes.length; rank++) {
            CompiledRecipe recipe = recipes[rank];
            for (int i = 0; i < recipe.inputCount(); i++) {
                CompiledRecipe.Bucket bucket = recipe.input(i);
                for (int j = 0; j < bucket.size(); j++) {
                    RecipeRequirement line = bucket.get(j);
                    if (!anchorable(line)) continue;
                    int key = itemKey(line);
                    if (last.put(key, rank + 1) != rank + 1) counts.addTo(key, 1);
                }
            }
        }
        return counts;
    }

    // An exact mandatory ingredient is sufficient for a conservative candidate mask.
    // Keep the first one on ties. The solver still validates every line.
    private static int rarestInput(CompiledRecipe.Bucket bucket, Int2IntOpenHashMap frequencies) {
        int best = -1, minimum = Integer.MAX_VALUE;
        for (int j = 0; j < bucket.size(); j++) {
            RecipeRequirement line = bucket.get(j);
            if (!anchorable(line)) continue;
            int frequency = frequencies.get(itemKey(line));
            if (frequency < minimum) {
                best = j;
                minimum = frequency;
            }
        }
        return best;
    }

    private static int wildcard(int key) {
        return (key & 0xffff0000) | OreDictionary.WILDCARD_VALUE;
    }

    private void indexItem(Index idx, ItemRequirementStack item, int rank, boolean tool) {
        if (!item.alternatives().isEmpty()) {
            for (ItemRequirementStack choice : item.alternatives()) indexItem(idx, choice, rank, tool);
        } else if (item.oreName() != null) {
            var masks = tool ? idx.tools : idx.ores;
            set(masks.computeIfAbsent(item.oreMembership(), ignored -> new long[words]), rank);
        } else {
            int key = FlatItemStorage.key(item.item(), item.meta());
            set(itemBits(idx.fixed, tool ? wildcard(key) : key), rank);
        }
    }

    private void index(Index idx, int ordinal, RecipeRequirement line, int rank) {
        if (line.stack instanceof EnergyRequirementStack) return;
        if (line.stack instanceof ItemRequirementStack item) {
            indexItem(idx, item, rank, item.spec != null && item.spec.consumeDurability > 0);
        } else {
            ResourceType type = line.type;
            boolean[] indexed = {false};
            type.collectIndexKeys(line.stack, key -> {
                set(idx.keys.computeIfAbsent(key, ignored -> new long[words]), rank);
                indexed[0] = true;
            });
            if (!indexed[0]) return;
        }
        // A fuel-only bucket has no searchable key. Other buckets (and other
        // mandatory items in the same bucket) must still pass their own index.
        set(resourceRequiredMask[ordinal], rank);
        idx.used = true;
    }

    private static void collectItems(ItemLedger items, Int2ObjectOpenHashMap<long[]> byItem, long[] hit) {
        for (var keys = items.localKeys(); keys.hasNext(); ) {
            int key = keys.nextInt();
            union(hit, byItem.get(key));
            if (key != wildcard(key)) union(hit, byItem.get(wildcard(key)));
        }
    }

    private static void collect(Index index, ResourceLedgerView ledger, long[] hit) {
        if (ledger instanceof ItemLedger items) {
            Int2ObjectOpenHashMap<long[]> byItem = index.itemIndex();
            collectItems(items, byItem, hit);
        } else if (ledger instanceof FluidLedger) {
            FluidLedger fluids = (FluidLedger) ledger;
            for (int k = 0; k < fluids.entryCount(); k++) {
                union(hit, index.keys.get(fluids.keyAt(k)));
            }
        } else if (!ledger.isEmpty()) {
            for (Map.Entry<Object, long[]> e : index.keys.entrySet()) {
                if (ledger.available(e.getKey()) > 0) {
                    union(hit, e.getValue());
                }
            }
        }
    }

    // Keep the shared key mask for this search only. Never retain the input ledger in a worker ThreadLocal.
    private ItemLedger filter(
            ResourceLedgerView[] ledgers,
            int mode,
            int zero,
            long[] target,
            Scratch scratch,
            ItemLedger previousShared) {
        long[] hit = scratch.hit;
        System.arraycopy(modes[mode], 0, target, 0, words);
        for (int i = 0; i < indices.length; i++) {
            if (!indices[i].used || (zero & (1 << i)) != 0) {
                continue;
            }
            ItemLedger shared = ledgers[i] instanceof ItemLedger items ? items.sharedInputs() : null;
            if (shared == null) {
                Arrays.fill(hit, 0);
            } else {
                if (shared != previousShared) {
                    if (scratch.sharedHit == null) scratch.sharedHit = new long[words];
                    else Arrays.fill(scratch.sharedHit, 0);
                    collectItems(shared, indices[i].itemIndex(), scratch.sharedHit);
                    previousShared = shared;
                }
                System.arraycopy(scratch.sharedHit, 0, hit, 0, words);
            }
            collect(indices[i], ledgers[i], hit);
            long[] required = resourceRequiredMask[i];
            for (int w = 0; w < words; w++) {
                target[w] &= ~required[w] | hit[w] | alwaysEvaluateMask[w];
            }
        }
        return previousShared;
    }

    public int size() {
        return recipes.length;
    }

    public ResourceTypeRegistry resources() {
        return registry.frozenCopy();
    }

    public CompiledRecipe get(ResourceLocation id) {
        return byId.get(id);
    }

    public CompiledRecipe at(int rank) {
        return recipes[rank];
    }

    public boolean hasRecipeForThread(String threadName) {
        return hasUnboundThreadRecipe
                || (threadName != null && !threadName.isEmpty() && boundThreads.contains(threadName));
    }

    boolean dynamic(int mode) {
        return (dynamicModes & (1 << mode)) != 0;
    }

    public static final class Cache {
        private CompiledRecipeBook owner;
        private RecipeInventory inventory;
        private long modeVersion, revision, oreVersion;
        private int mode, cap;
        private Map<String, Integer> selections;
        private ResolvedModifiers modifiers;
        private boolean ignoreOverflow, durationMultiplier;
        private String threadName = "";
        private CompiledRecipe last;
        private long l1, l2;

        public long l1Hits() {
            return l1;
        }

        public long l2Hits() {
            return l2;
        }

        boolean valid(CompiledRecipeBook book, RecipeQuery q) {
            return owner == book
                    && inventory == q.inventory
                    && revision == inventory.revision()
                    && oreVersion == OreMembership.generation()
                    && modeVersion == q.modeVersion
                    && mode == q.mode
                    && (selections == q.selections || selections.equals(q.selections))
                    && modifiers == q.modifiers // Immutable snapshot includes its final modifierVersion.
                    && cap == q.cap
                    && ignoreOverflow == q.ignoreOverflow
                    && durationMultiplier == MMCEUConfig.current.server.enableDurationMultiplier
                    && threadName.equals(q.threadName == null ? "" : q.threadName);
        }

        void record(CompiledRecipeBook book, RecipeQuery q, Match result) {
            if (q.checkedScriptInput) {
                owner = null;
                return;
            }
            owner = book;
            inventory = q.inventory;
            revision = inventory.revision();
            oreVersion = OreMembership.generation();
            modeVersion = q.modeVersion;
            selections = q.selections;
            mode = q.mode;
            modifiers = q.modifiers;
            cap = q.cap;
            ignoreOverflow = q.ignoreOverflow;
            durationMultiplier = MMCEUConfig.current.server.enableDurationMultiplier;
            threadName = q.threadName == null ? "" : q.threadName;
            last = result == null ? null : book.get(result.recipe.id);
        }
    }

    CompiledRecipe cached(RecipeQuery q, Cache cache) {
        return !dynamic(q.mode) && cache.valid(this, q) ? cache.last : null;
    }

    public Match find(RecipeQuery q, Cache cache) {
        return find(q, cache, null);
    }

    Match find(RecipeQuery q, Cache cache, long[] extra) {
        q.failure = null;
        q.inventory.refresh();
        boolean cacheable = cache != null && !dynamic(q.mode);
        if (cacheable && cache.valid(this, q)) {
            if (cache.last == null) {
                cache.l2++;
                return null;
            }
            Match match = solver.best(cache.last, q, null, 0, 0);
            if (match != null) {
                cache.l1++;
                return match;
            }
        }
        return search(q, cacheable ? cache : null, extra);
    }

    private Match search(RecipeQuery q, Cache cache, long[] extra) {
        Scratch scratch = buffers.get();
        long[][] candidates = scratch.acquire(q.inventory.scopes.length);
        ItemLedger shared = null;
        for (int g = 0; g < candidates.length; g++) {
            shared = filter(
                    q.inventory.scopes[g].balances,
                    q.mode,
                    q.modifiers.potentiallyFreeInputMask,
                    candidates[g],
                    scratch,
                    shared);
            union(candidates[g], extra);
            intersectModes(candidates[g], q.selections);
        }
        Match result = choose(q, candidates);
        if (cache != null) {
            cache.record(this, q, result);
        }
        return result;
    }

    long[][] shortlist(ResourceLedgerView[][] groups, int mode, ResolvedModifiers modifiers, int cap) {
        return shortlist(groups, mode, modifiers, cap, "");
    }

    long[][] shortlist(
            ResourceLedgerView[][] groups, int mode, ResolvedModifiers modifiers, int cap, String threadName) {
        return shortlist(groups, mode, modifiers, cap, threadName, java.util.Collections.emptyMap(), null);
    }

    long[][] shortlist(
            ResourceLedgerView[][] groups,
            int mode,
            ResolvedModifiers modifiers,
            int cap,
            String threadName,
            Map<String, Integer> selections,
            long[] extra) {
        return shortlist(groups, mode, modifiers, cap, threadName, selections, extra, null);
    }

    long[][] shortlist(
            ResourceLedgerView[][] groups,
            int mode,
            ResolvedModifiers modifiers,
            int cap,
            String threadName,
            Map<String, Integer> selections,
            long[] extra,
            InputLimits limits) {
        String thread = threadName == null ? "" : threadName;
        long[][] result = new long[groups.length][words];
        Scratch scratch = buffers.get();
        ItemLedger shared = null;
        for (int g = 0; g < groups.length; g++) {
            long[] bits = result[g];
            shared = filter(groups[g], mode, modifiers.potentiallyFreeInputMask, bits, scratch, shared);
            if (extra != null) {
                for (int w = 0; w < words; w++) {
                    bits[w] |= extra[w];
                }
            }
            intersectModes(bits, selections);
            for (int w = 0; w < words; w++) {
                for (long mask = bits[w]; mask != 0; mask &= mask - 1) {
                    int bit = Long.numberOfTrailingZeros(mask);
                    int rank = (w << 6) + bit;
                    CompiledRecipe r = recipes[rank];
                    long flag = 1L << bit;
                    if (!r.threadName.isEmpty() && !r.threadName.equals(thread)) {
                        bits[w] &= ~flag;
                        continue;
                    }
                    if (r.hasAdvancedInputs || r.hasPreCheckMutator || !modifiers.adjustments.isEmpty()) continue;
                    boolean scripted = extra != null && (extra[w] & flag) != 0;
                    if (limits != null && reusableInputs[rank]) {
                        int available = solver.inputs(r, modifiers, null, groups[g], cap, 1, limits.ceiling);
                        // Even a zero estimate must run the original PreCheck, which can change the cost.
                        if (available != 0 || scripted) limits.put(g, w, bit, available);
                        else bits[w] &= ~flag;
                    } else if (!scripted && solver.inputs(r, modifiers, null, groups[g], cap) == 0) {
                        bits[w] &= ~flag;
                    }
                }
            }
        }
        return result;
    }

    Match choose(RecipeQuery q, long[][] candidates) {
        q.checkedScriptInput = false;
        for (int w = 0; w < words; w++) {
            long combined = 0;
            for (long[] group : candidates) {
                combined |= group[w];
            }
            for (; combined != 0; combined &= combined - 1) {
                int bit = Long.numberOfTrailingZeros(combined);
                CompiledRecipe recipe = recipes[(w << 6) + bit];
                if (recipe.hasAdvancedInputs) {
                    q.checkedScriptInput = true;
                }
                Match match = solver.best(recipe, q, candidates, w, 1L << bit);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }
}
