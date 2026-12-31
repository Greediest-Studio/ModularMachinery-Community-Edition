package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemLedger;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.resource.OreMembership;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers;
import com.shiver.mmceu.recipe.ParallelRecipeSolver.Match;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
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

    private final boolean[] reusableInputs;

    int inputTypes() {
        return inputTypes;
    }

    // Third-party ledgers may be stateful.
    private static boolean canReuseInputs(CompiledRecipe recipe) {
        if (recipe.hasAdvancedInputs || recipe.hasPreCheckMutator) return false;
        for (int i = 0; i < recipe.inputCount(); i++) {
            if (!recipe.input(i).type.reusableInputSnapshots()) return false;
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
        static final class ItemTable {
            final Int2ObjectOpenHashMap<long[]> byItem;
            final boolean hasWildcards;

            ItemTable(Int2ObjectOpenHashMap<long[]> byItem, boolean hasWildcards) {
                this.byItem = byItem;
                this.hasWildcards = hasWildcards;
            }
        }

        final Int2ObjectOpenHashMap<long[]> fixed = new Int2ObjectOpenHashMap<>();
        final Map<OreMembership, long[]> ores = new HashMap<>(), tools = new HashMap<>();
        final Map<Object, long[]> keys = new HashMap<>();
        private volatile ItemTable table;
        private volatile long generation = -1;
        boolean fixedHasWildcards;
        boolean used;

        ItemTable itemTable() {
            if ((!ores.isEmpty() || !tools.isEmpty()) && generation != OreMembership.generation()) {
                refreshOres();
            }
            ItemTable current = table;
            if (current == null) {
                table = current = new ItemTable(fixed, fixedHasWildcards);
            }
            return current;
        }

        // Read only published membership arrays. In-flight searches keep the old, immutable map.
        private synchronized void refreshOres() {
            long current = OreMembership.generation();
            if (generation == current) return;
            if (table == null || changed(ores) || changed(tools)) {
                Int2ObjectOpenHashMap<long[]> next = fixed.clone();
                IntOpenHashSet owned = new IntOpenHashSet();
                boolean[] wildcards = {fixedHasWildcards || !tools.isEmpty()};
                ores.forEach((ore, mask) -> ore.forEachKey(key -> {
                    wildcards[0] |= key == wildcard(key);
                    merge(next, owned, key, mask);
                }));
                tools.forEach((ore, mask) -> ore.forEachKey(key -> merge(next, owned, wildcard(key), mask)));
                table = new ItemTable(next, wildcards[0]);
            }
            generation = current;
        }

        private boolean changed(Map<OreMembership, long[]> masks) {
            for (OreMembership ore : masks.keySet()) {
                if (ore.lastChange() > generation) return true;
            }
            return false;
        }

        private static void merge(Int2ObjectOpenHashMap<long[]> index, IntOpenHashSet owned, int key, long[] mask) {
            long[] existing = index.get(key);
            if (existing == null) {
                index.put(key, mask);
            } else if (existing != mask) {
                if (owned.add(key)) {
                    existing = existing.clone();
                    index.put(key, existing);
                }
                union(existing, mask);
            }
        }
    }

    private static final class Scratch {
        final long[] hit;
        final long[][] sharedHits;
        final ResourceLedgerView[] sharedLedgers;
        boolean hasShared;
        long[][] candidates = new long[0][];

        Scratch(int words, int types) {
            hit = new long[words];
            sharedHits = new long[types][];
            sharedLedgers = new ResourceLedgerView[types];
        }

        void clearShared() {
            Arrays.fill(sharedLedgers, null);
            hasShared = false;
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
        Int2IntOpenHashMap frequencies = new Int2IntOpenHashMap();
        Object2IntOpenHashMap<String> oreFrequencies = new Object2IntOpenHashMap<>();
        collectFrequencies(frequencies, oreFrequencies);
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
            for (int i = 0; i < r.inputCount(); i++) {
                CompiledRecipe.Bucket b = r.input(i);
                checkType(b);
                inputTypes |= 1 << b.ordinal;
                Index idx = indices[b.ordinal];
                int anchor = rarestInput(b, frequencies, oreFrequencies);
                for (int j = 0; j < b.size(); j++) {
                    RecipeRequirement line = b.get(j);
                    if (line.stack instanceof ItemRequirementStack stack) {
                        stack.prepareOreMembership();
                    }
                    if (line.optional() || line.isTriggered() || !line.indexable || line.zeroable) continue;
                    if (anchor < 0 || anchor == j) {
                        index(idx, b.ordinal, line, rank);
                    }
                }
            }
            for (int i = 0; i < r.outputCount(); i++) {
                checkType(r.output(i));
            }
            if (r.hasPreCheckMutator) set(alwaysEvaluateMask, rank);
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
            index.itemTable();
        }
        buffers = ThreadLocal.withInitial(() -> new Scratch(words, indices.length));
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

    private static boolean oreAnchorable(RecipeRequirement line) {
        return line.stack instanceof ItemRequirementStack item
                && item.oreName() != null
                && required(line)
                && (item.spec == null || item.spec.consumeDurability <= 0);
    }

    private static int itemKey(RecipeRequirement line) {
        ItemRequirementStack item = (ItemRequirementStack) line.stack;
        return FlatItemStorage.key(item.item(), item.meta());
    }

    private void collectFrequencies(Int2IntOpenHashMap itemCounts, Object2IntOpenHashMap<String> oreCounts) {
        Int2IntOpenHashMap lastItem = new Int2IntOpenHashMap();
        Object2IntOpenHashMap<String> lastOre = new Object2IntOpenHashMap<>();
        for (int rank = 0; rank < recipes.length; rank++) {
            CompiledRecipe recipe = recipes[rank];
            for (int i = 0; i < recipe.inputCount(); i++) {
                CompiledRecipe.Bucket bucket = recipe.input(i);
                for (int j = 0; j < bucket.size(); j++) {
                    RecipeRequirement line = bucket.get(j);
                    if (anchorable(line)) {
                        int key = itemKey(line);
                        if (lastItem.put(key, rank + 1) != rank + 1) itemCounts.addTo(key, 1);
                    } else if (oreAnchorable(line)) {
                        String ore = ((ItemRequirementStack) line.stack).oreName();
                        if (lastOre.put(ore, rank + 1) != rank + 1) oreCounts.addTo(ore, 1);
                    }
                }
            }
        }
    }

    // One mandatory ingredient is sufficient for a conservative candidate mask.
    // Prefer the rarest exact item; if none exists, pick the rarest ore-dictionary ingredient.
    private static int rarestInput(
            CompiledRecipe.Bucket bucket,
            Int2IntOpenHashMap itemFrequencies,
            Object2IntOpenHashMap<String> oreFrequencies) {
        int bestExact = -1, minExact = Integer.MAX_VALUE;
        int bestOre = -1, minOre = Integer.MAX_VALUE;
        for (int j = 0; j < bucket.size(); j++) {
            RecipeRequirement line = bucket.get(j);
            if (anchorable(line)) {
                int frequency = itemFrequencies.get(itemKey(line));
                if (frequency < minExact) {
                    bestExact = j;
                    minExact = frequency;
                }
            } else if (bestExact < 0 && oreAnchorable(line)) {
                int frequency = oreFrequencies.getInt(((ItemRequirementStack) line.stack).oreName());
                if (frequency < minOre) {
                    bestOre = j;
                    minOre = frequency;
                }
            }
        }
        return bestExact >= 0 ? bestExact : bestOre;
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
            int indexKey = tool ? wildcard(key) : key;
            if (indexKey == wildcard(indexKey)) idx.fixedHasWildcards = true;
            set(itemBits(idx.fixed, indexKey), rank);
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
        set(resourceRequiredMask[ordinal], rank);
        idx.used = true;
    }

    private static void collectItems(ItemLedger items, Index.ItemTable table, long[] hit) {
        Int2ObjectOpenHashMap<long[]> byItem = table.byItem;
        int n = items.localKeyCount();
        if (table.hasWildcards) {
            for (int k = 0; k < n; k++) {
                int key = items.localKeyAt(k);
                union(hit, byItem.get(key));
                int wild = wildcard(key);
                if (key != wild) union(hit, byItem.get(wild));
            }
        } else {
            for (int k = 0; k < n; k++) {
                union(hit, byItem.get(items.localKeyAt(k)));
            }
        }
    }

    private static void collect(Index index, ResourceLedgerView ledger, long[] hit) {
        if (ledger instanceof ItemLedger items) {
            collectItems(items, index.itemTable(), hit);
        } else if (ledger instanceof BaseLedger base) {
            int n = base.localKeyCount();
            if (n >= 0) {
                Map<Object, long[]> keys = index.keys;
                for (int k = 0; k < n; k++) {
                    union(hit, keys.get(base.localKey(k)));
                }
                return;
            }
            if (!base.isEmpty()) {
                collectFallback(index, base, hit);
            }
        } else if (!ledger.isEmpty()) {
            collectFallback(index, ledger, hit);
        }
    }

    private static void collectFallback(Index index, ResourceLedgerView ledger, long[] hit) {
        for (Map.Entry<Object, long[]> e : index.keys.entrySet()) {
            if (ledger.available(e.getKey()) > 0) {
                union(hit, e.getValue());
            }
        }
    }

    // Keep the shared key masks for this search only. Callers must clear sharedLedgers before returning.
    private void filter(
            ResourceLedgerView[] ledgers, int mode, int zero, long[] target, Scratch scratch, boolean cacheShared) {
        long[] hit = scratch.hit;
        System.arraycopy(modes[mode], 0, target, 0, words);
        for (int i = 0; i < indices.length; i++) {
            if (!indices[i].used || (zero & (1 << i)) != 0) {
                continue;
            }
            ResourceLedgerView ledger = ledgers[i];
            BaseLedger base = ledger instanceof BaseLedger ? (BaseLedger) ledger : null;
            BaseLedger shared = base == null ? null : base.sharedInputs();
            long[] mask;
            if (shared != null) {
                long[] cached = scratch.sharedHits[i];
                if (scratch.sharedLedgers[i] != shared) {
                    if (cached == null) {
                        scratch.sharedHits[i] = cached = new long[words];
                    } else {
                        Arrays.fill(cached, 0);
                    }
                    collect(indices[i], shared, cached);
                    scratch.sharedLedgers[i] = shared;
                    scratch.hasShared = true;
                }
                System.arraycopy(cached, 0, hit, 0, words);
                collect(indices[i], ledger, hit);
                mask = hit;
            } else if (base != null && base.isSharedSource()) {
                if (scratch.sharedLedgers[i] == base) {
                    mask = scratch.sharedHits[i];
                } else if (cacheShared) {
                    long[] cached = scratch.sharedHits[i];
                    if (cached == null) {
                        scratch.sharedHits[i] = cached = new long[words];
                    } else {
                        Arrays.fill(cached, 0);
                    }
                    collect(indices[i], base, cached);
                    scratch.sharedLedgers[i] = base;
                    scratch.hasShared = true;
                    mask = cached;
                } else {
                    Arrays.fill(hit, 0);
                    collect(indices[i], base, hit);
                    mask = hit;
                }
            } else {
                Arrays.fill(hit, 0);
                collect(indices[i], ledger, hit);
                mask = hit;
            }
            long[] required = resourceRequiredMask[i];
            for (int w = 0; w < words; w++) {
                target[w] &= ~required[w] | mask[w] | alwaysEvaluateMask[w];
            }
        }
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
        boolean cacheShared = candidates.length > 1;
        try {
            for (int g = 0; g < candidates.length; g++) {
                filter(
                        q.inventory.scopes[g].balances,
                        q.mode,
                        q.modifiers.potentiallyFreeInputMask,
                        candidates[g],
                        scratch,
                        cacheShared);
                union(candidates[g], extra);
                intersectModes(candidates[g], q.selections);
            }
        } finally {
            if (scratch.hasShared) scratch.clearShared();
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
        boolean cacheShared = groups.length > 1;
        try {
            for (int g = 0; g < groups.length; g++) {
                long[] bits = result[g];
                filter(groups[g], mode, modifiers.potentiallyFreeInputMask, bits, scratch, cacheShared);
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
        } finally {
            if (scratch.hasShared) scratch.clearShared();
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
