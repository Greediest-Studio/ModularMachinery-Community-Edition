package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.IsolatedSlotProvider;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.ItemLedger;
import com.shiver.mmceu.hatch.resource.ItemResourceType;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.component.HatchBusIndex;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import net.minecraft.util.math.BlockPos;

@SuppressWarnings({"rawtypes", "unchecked"})
public final class RecipeInventory {
    static final class Source {
        final int ordinal, group;
        final HatchRole role;
        final String tag;
        final Object handler;
        final boolean shared;
        BlockPos cyclePosition;

        Source(int ordinal, HatchRole role, String tag, int group, boolean shared, Object handler) {
            this.ordinal = ordinal;
            this.role = role;
            this.tag = tag == null ? "" : tag;
            this.group = group;
            this.shared = shared;
            this.handler = handler;
        }
    }

    public static final class Builder {
        private final ResourceTypeRegistry registry;
        private final List<Source> sources = new ArrayList<>();

        public Builder(ResourceTypeRegistry registry) {
            this.registry = registry;
        }

        public <H> Builder add(ResourceType<?, ?, H> type, HatchRole role, String tag, int group, H handler) {
            return add(type, role, tag, group, group == 0, handler);
        }

        public <H> Builder add(
                ResourceType<?, ?, H> type, HatchRole role, String tag, int group, boolean shared, H handler) {
            int ordinal = registry.ordinalOf(type);
            if (ordinal < 0 || !type.handlerClass().isInstance(handler)) {
                throw new IllegalArgumentException("Invalid handler");
            }
            if (type instanceof ItemResourceType && handler instanceof FlatItemStorage.Composite composite) {
                for (FlatItemStorage storage : composite.storages()) {
                    sources.add(new Source(ordinal, role, tag, group, shared, storage));
                }
            } else {
                sources.add(new Source(ordinal, role, tag, group, shared, handler));
            }
            return this;
        }

        public RecipeInventory build() {
            return new RecipeInventory(registry, sources, null);
        }
    }

    static final class IsolatedSlotRef {
        final IsolatedSlotProvider provider;
        final int slot;

        IsolatedSlotRef(IsolatedSlotProvider provider, int slot) {
            this.provider = provider;
            this.slot = slot;
        }
    }

    public static RecipeInventory from(ResourceTypeRegistry registry, HatchBusIndex bus) {
        Builder builder = new Builder(registry);
        for (int i = 0; i < registry.size(); i++) {
            for (HatchRole role : HatchRole.values()) {
                if (role == HatchRole.CONTROL) {
                    continue;
                }
                for (int b = bus.first(i, role); b < bus.end(i, role); b++) {
                    for (int h = 0; h < bus.size(b); h++) {
                        builder.add(
                                (ResourceType) registry.getByOrdinal(i),
                                role,
                                bus.selector(b),
                                bus.group(b),
                                bus.handler(b, h));
                    }
                }
            }
        }
        for (Source source : builder.sources) source.cyclePosition = bus.cyclePosition(source.handler);
        return new RecipeInventory(registry, builder.sources, bus);
    }

    static final class Scope {
        final ResourceTypeRegistry registry;
        final int group, localInputTypes;
        final List<Source> cycles;
        private final IdentityHashMap<Object, Boolean> cycleHandlers;
        final ResourceLedgerView[] balances;
        final List<Source> sources;
        private final List<Object>[] inputs, outputs, orderedInputs;
        private final Map<String, List<Object>>[] tagged;
        private final long[][] inputRevisions;
        private final ResourceLedgerView[] frozen;
        private final Scope shared;
        private final boolean sharedOwner;
        private final int[] localCounts;
        private final ResourceLedgerView[] frozenShared;
        private boolean initialized;

        Scope(ResourceTypeRegistry registry, int group, List<Source> sources) {
            this(registry, group, sources, null, false);
        }

        Scope(ResourceTypeRegistry registry, int group, List<Source> sources, Scope shared) {
            this(registry, group, sources, shared, false);
        }

        Scope(ResourceTypeRegistry registry, int group, List<Source> sources, Scope shared, boolean sharedOwner) {
            this.registry = registry;
            this.shared = shared;
            this.sharedOwner = sharedOwner;
            localCounts = shared == null ? null : new int[registry.size()];
            frozenShared = shared == null ? null : new ResourceLedgerView[registry.size()];
            this.group = group;
            List<Source> ports = new ArrayList<>();
            IdentityHashMap<Object, Boolean> distinct = null;
            for (Source source : sources) {
                if (source.cyclePosition == null || source.role != HatchRole.INPUT) {
                    continue;
                }
                if (distinct == null) {
                    distinct = new IdentityHashMap<>();
                }
                if (distinct.put(source.handler, Boolean.TRUE) == null) {
                    ports.add(source);
                }
            }
            cycleHandlers = distinct;
            cycles = ports.isEmpty() ? Collections.emptyList() : ports;
            // Keep ledger sources local-first so frozen shared suffixes remain reusable.
            // Only the list used for physical withdrawals is sorted by cycle priority.
            this.sources = sources;
            int mask = 0;
            boolean hasTags = false;
            for (Source source : sources) {
                hasTags |= !source.tag.isEmpty();
                if (!source.shared && (source.role == HatchRole.INPUT || source.role == HatchRole.HYBRID)) {
                    mask |= 1 << source.ordinal;
                }
            }
            localInputTypes = mask;
            inputs = new List[registry.size()];
            orderedInputs = cycles.isEmpty() ? inputs : new List[inputs.length];
            outputs = new List[inputs.length];
            tagged = hasTags ? new Map[inputs.length * 2] : null;
            balances = new ResourceLedgerView[inputs.length];
            frozen = new ResourceLedgerView[balances.length];
            inputRevisions = new long[balances.length][];
            for (int i = 0; i < inputs.length; i++) {
                inputs[i] = indexHandlers(i, true);
                outputs[i] = indexHandlers(i, false);
                if (orderedInputs != inputs) orderedInputs[i] = prioritize(inputs[i]);
                ResourceType type = registry.getByOrdinal(i);
                int count = inputs[i].size();
                if (shared != null) {
                    int local = localCounts[i] = localPrefix(i);
                    if (local == 0) {
                        balances[i] = shared.balances[i];
                        continue;
                    }
                    if (local > 0) count = local;
                }
                balances[i] = type.createLedgerView();
                if (sharedOwner && balances[i] instanceof BaseLedger base) {
                    base.markSharedSource();
                }
                if (count > 0 && tracksInputs(type, inputs[i], count)) {
                    inputRevisions[i] = new long[count];
                }
            }
        }

        // Scopes are replaced when routing changes. Build the tag views before publishing a scope
        // so reads during parallel search never mutate a cache or retain unknown recipe tags.
        private List<Object> indexHandlers(int ordinal, boolean input) {
            List<Object> all = null;
            Map<String, List<Object>> byTag = null;
            HatchRole role = input ? HatchRole.INPUT : HatchRole.OUTPUT;
            for (Source source : sources) {
                if (source.ordinal != ordinal || (source.role != HatchRole.HYBRID && source.role != role)) {
                    continue;
                }
                if (all == null) all = new ArrayList<>();
                addUnique(all, source.handler);
                if (!source.tag.isEmpty()) {
                    if (byTag == null) byTag = new HashMap<>(4);
                    addUnique(byTag.computeIfAbsent(source.tag, ignored -> new ArrayList<>()), source.handler);
                }
            }
            if (byTag != null) {
                byTag.replaceAll((tag, handlers) -> input
                        ? prioritize(Collections.unmodifiableList(handlers))
                        : Collections.unmodifiableList(handlers));
                tagged[ordinal * 2 + (input ? 0 : 1)] = byTag;
            }
            return all == null ? Collections.emptyList() : Collections.unmodifiableList(all);
        }

        private boolean isCycle(Object handler) {
            return cycleHandlers != null && cycleHandlers.containsKey(handler);
        }

        private List<Object> prioritize(List<Object> handlers) {
            if (cycles.isEmpty() || handlers.size() < 2) {
                return handlers;
            }
            boolean ordinary = false;
            for (Object handler : handlers) {
                if (!isCycle(handler)) {
                    ordinary = true;
                } else if (ordinary) {
                    List<Object> sorted = new ArrayList<>(handlers);
                    sorted.sort(Comparator.comparing(h -> !isCycle(h)));
                    return Collections.unmodifiableList(sorted);
                }
            }
            return handlers;
        }

        List<Object> ledgerHandlers(int ordinal) {
            return inputs[ordinal];
        }

        // Allocation and advanced item matching use ledger indices, not the withdrawal list indices.
        int[] itemOrder(int ordinal, ItemLedger ledger) {
            if (orderedInputs[ordinal] == inputs[ordinal]) {
                return null;
            }
            int[] order = new int[ledger.entryCount()];
            int cursor = 0;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < order.length; i++) {
                    if (isCycle(inputs[ordinal].get(ledger.sourceAt(i))) == (pass == 0)) {
                        order[cursor++] = i;
                    }
                }
            }
            return order;
        }

        private static void addUnique(List<Object> handlers, Object handler) {
            for (int i = 0; i < handlers.size(); i++) {
                if (handlers.get(i) == handler) return;
            }
            handlers.add(handler);
        }

        List<Object> handlers(int ordinal, boolean input, String tag) {
            if (tag.isEmpty()) return (input ? orderedInputs : outputs)[ordinal];
            Map<String, List<Object>> byTag = tagged == null ? null : tagged[ordinal * 2 + (input ? 0 : 1)];
            return byTag == null ? Collections.emptyList() : byTag.getOrDefault(tag, Collections.emptyList());
        }

        private static boolean tracksInputs(ResourceType type, List<Object> handlers, int count) {
            for (int j = 0; j < count; j++) {
                Object handler = handlers.get(j);
                if (!(handler instanceof ResourceHandler) || !type.tracksInputRevision(handler)) return false;
            }
            return true;
        }

        // Shared handlers form a suffix unless a local alias names the same physical handler.
        // Keep the ordinary, identity-deduplicated path for overlaps and non-composable ledgers.
        private int localPrefix(int i) {
            List<Object> common = shared.inputs[i];
            int prefix = inputs[i].size() - common.size();
            if (prefix < 0) return -1;
            if (common.isEmpty()) return prefix == 0 ? 0 : -1;
            if (prefix > 0 && !(shared.balances[i] instanceof BaseLedger base && base.supportsSharedInputs())) {
                return -1;
            }
            for (int j = 0; j < common.size(); j++) {
                if (inputs[i].get(prefix + j) != common.get(j)) return -1;
            }
            return prefix;
        }

        void refresh() {
            if (shared != null) shared.refresh(false);
            refresh(true);
        }

        // A shared output change or an energy debit must not rebuild every isolated item ledger.
        void refresh(boolean force) {
            refresh(force, null);
        }

        private void refresh(boolean force, Scope combined) {
            for (int i = 0; i < balances.length; i++) {
                List<Object> list = inputs[i];
                int local = shared == null ? -1 : localCounts[i];
                if (list.isEmpty() || local == 0) continue;
                long[] versions = inputRevisions[i];
                if (versions != null) {
                    boolean dirty = force || !initialized;
                    for (int j = 0; j < versions.length; j++) {
                        long revision = ((ResourceHandler) list.get(j)).getRevision();
                        dirty |= versions[j] != revision;
                        versions[j] = revision;
                    }
                    if (!dirty) continue;
                }
                frozen[i] = null;
                ResourceLedgerView ledger = balances[i];
                if (combined != null && combined.copyLocalTo(i, list.size(), ledger)) continue;
                ledger.clear();
                ResourceType type = registry.getByOrdinal(i);
                int count = local < 0 ? list.size() : local;
                for (int j = 0; j < count; j++) {
                    type.accumulateIntoLedger(list.get(j), ledger);
                }
                if (local > 0) attach(ledger, shared.balances[i]);
            }
            initialized = true;
        }

        // Local handlers precede shared ones. Only reuse a complete prefix, since an alias
        // can cause a local handler to be included in the deduplicated shared suffix.
        private boolean copyLocalTo(int i, int count, ResourceLedgerView target) {
            int prefix = localCounts == null ? -1 : localCounts[i];
            if (count != (prefix > 0 ? prefix : inputs[i].size())) return false;
            if (balances[i] instanceof BaseLedger base && base.supportsSharedInputs()) {
                base.copyLocalTo((BaseLedger) target);
                return true;
            }
            return false;
        }

        private static void attach(ResourceLedgerView ledger, ResourceLedgerView suffix) {
            ((BaseLedger) ledger).shareInputs((BaseLedger) suffix);
        }

        private ResourceLedgerView freeze(int i) {
            int local = shared == null ? -1 : localCounts[i];
            ResourceLedgerView suffix = local < 0 ? null : shared.freeze(i);
            if (local == 0) return suffix;
            ResourceLedgerView copy = frozen[i];
            if (copy != null && (local < 0 || frozenShared[i] == suffix)) {
                return copy;
            }
            ResourceType type = registry.getByOrdinal(i);
            copy = type.createLedgerView();
            if (local > 0) {
                ((BaseLedger) balances[i]).copyLocalTo((BaseLedger) copy);
                attach(copy, suffix);
                frozenShared[i] = suffix;
            } else if (balances[i] instanceof BaseLedger base && base.localKeyCount() >= 0) {
                base.copyLocalTo((BaseLedger) copy);
            } else {
                balances[i].copyResidualsTo(copy);
            }
            if (copy instanceof BaseLedger ledger) {
                ledger.detachSources();
                if (sharedOwner) ledger.markSharedSource();
            }
            if (type.reusableInputSnapshots()) frozen[i] = copy;
            return copy;
        }

        ResourceLedgerView[] snapshot(int used) {
            ResourceLedgerView[] result = new ResourceLedgerView[balances.length];
            for (int i = 0; i < balances.length; i++) {
                if ((used & (1 << i)) != 0) result[i] = freeze(i);
            }
            return result;
        }
    }

    // Opaque identity for detached results. A rebuilt inventory can start at the same revision.
    final Object identity = new Object();
    Scope[] scopes;
    private final ResourceTypeRegistry registry;
    private final Scope sharedScope;
    private final List<Source> sharedOutputs = new ArrayList<>();
    private final TreeMap<Integer, Group> groups = new TreeMap<>();
    private final int sharedInputTypes;
    private final HatchBusIndex controls;
    private final Revisions base;

    // Track ordinary handlers once. Adding a pattern must not reset any existing revision or frozen ledger.
    private static final class Revisions {
        final ResourceHandler[] tracked;
        final long[] revisions;
        final boolean untracked;

        Revisions(List<Source> sources) {
            IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
            List<ResourceHandler> handlers = new ArrayList<>();
            for (Source source : sources) {
                if (seen.put(source.handler, Boolean.TRUE) == null
                        && source.handler instanceof ResourceHandler handler) {
                    handlers.add(handler);
                }
            }
            tracked = handlers.toArray(new ResourceHandler[0]);
            revisions = new long[tracked.length];
            untracked = tracked.length != seen.size();
        }

        boolean changed() {
            if (untracked) return true;
            boolean dirty = false;
            for (int i = 0; i < tracked.length; i++) {
                long rev = tracked[i].getRevision();
                if (revisions[i] != rev) {
                    dirty = true;
                    revisions[i] = rev;
                }
            }
            return dirty;
        }
    }

    private final class Group {
        final List<Source> sources;
        final Scope combined;
        final Revisions revisions;
        private Scope local;
        private long localVersion;

        Group(int id, List<Source> sources, boolean pattern) {
            this.sources = sources;
            revisions = pattern ? new Revisions(sources) : null;
            combined = scope(id, sharedScope.sources, sharedInputTypes != 0 ? sharedScope : null);
        }

        private Scope scope(int id, List<Source> extra, Scope shared) {
            List<Source> all = new ArrayList<>(sources.size() + extra.size());
            all.addAll(sources);
            all.addAll(extra);
            return new Scope(registry, id, all, shared);
        }

        // Only a shortlisted, non-scripted recipe needs a local-only attempt.
        Scope local() {
            if (local == null) local = scope(combined.group, sharedOutputs, null);
            if (localVersion != version) {
                local.refresh(false, combined);
                localVersion = version;
            }
            return local;
        }

        boolean sameSources(List<Source> other) {
            if (sources.size() != other.size()) return false;
            for (int i = 0; i < sources.size(); i++) {
                Source a = sources.get(i), b = other.get(i);
                if (a.handler != b.handler || a.ordinal != b.ordinal || a.role != b.role || !a.tag.equals(b.tag)) {
                    return false;
                }
            }
            return true;
        }
    }

    boolean accepts(int group, com.shiver.mmceu.api.recipe.SmartInterfaceRequirement requirement) {
        if (controls == null) {
            return false;
        }
        for (int i = 0; i < controls.smartInterfaces().size(); i++) {
            int owner = controls.smartGroup(i);
            if (owner != 0 && owner != group) {
                continue;
            }
            var smart = controls.smartInterfaces().get(i);
            if (requirement.type.equals(smart.typeKey()) && requirement.accepts(smart.value())) {
                return true;
            }
        }
        return false;
    }

    private final Map<Integer, IsolatedSlotRef> isolatedGroups = new HashMap<>();
    private final List<IsolatedSlotProvider> isolatedProviders = new ArrayList<>();
    private long version, isolatedVersion = -1;

    private RecipeInventory(ResourceTypeRegistry registry, List<Source> all, HatchBusIndex controls) {
        this.registry = registry;
        this.controls = controls;
        base = new Revisions(all);
        List<Source> shared = new ArrayList<>();
        int sharedMask = 0;
        Map<Integer, List<Source>> fixed = new HashMap<>();
        for (Source source : all) {
            if (!source.shared) {
                fixed.computeIfAbsent(source.group, ignored -> new ArrayList<>())
                        .add(source);
                continue;
            }
            shared.add(source);
            if (source.role == HatchRole.INPUT || source.role == HatchRole.HYBRID) sharedMask |= 1 << source.ordinal;
            if (source.role == HatchRole.OUTPUT) {
                sharedOutputs.add(source);
            } else if (source.role == HatchRole.HYBRID) {
                sharedOutputs.add(new Source(source.ordinal, HatchRole.OUTPUT, source.tag, 0, true, source.handler));
            }
        }
        if (controls != null) {
            for (int i = 0; i < controls.smartInterfaces().size(); i++) {
                int id = controls.smartGroup(i);
                if (id != 0) fixed.computeIfAbsent(id, ignored -> new ArrayList<>());
            }
            for (var entry : controls.isolatedProviders()) isolatedProviders.add(entry.provider);
        }
        sharedScope = new Scope(registry, 0, shared, null, true);
        sharedInputTypes = sharedMask;
        fixed.forEach((id, sources) -> groups.put(id, new Group(id, sources, false)));
        refresh();
    }

    private void orderScopes() {
        if (groups.isEmpty()) {
            scopes = new Scope[] {sharedScope};
            return;
        }
        scopes = new Scope[groups.size()];
        int i = 0;
        for (Group group : groups.values()) scopes[i++] = group.combined;
    }

    int sharedInputTypes() {
        return groups.isEmpty() ? 0 : sharedInputTypes;
    }

    Scope localScope(int index) {
        return groups.get(scopes[index].group).local();
    }

    // The same physical provider can be reachable through multiple mirrors and selector aliases.
    private int isolatedId(IsolatedSlotProvider provider, int p, int slot) {
        var pos = provider.providerPosition();
        int id = pos == null
                ? -(p * 1024 + slot + 1)
                : Objects.hash(pos.getX(), pos.getY(), pos.getZ(), slot) | Integer.MIN_VALUE;
        while (true) {
            IsolatedSlotRef ref = isolatedGroups.get(id);
            if (ref == null && !groups.containsKey(id)) return id;
            if (ref != null
                    && ref.slot == slot
                    && (ref.provider == provider || pos != null && pos.equals(ref.provider.providerPosition()))) {
                return id;
            }
            id = (id + 1) | Integer.MIN_VALUE;
        }
    }

    private boolean syncIsolated() {
        if (isolatedProviders.isEmpty() || isolatedVersion == controls.isolatedVersion()) return false;
        isolatedVersion = controls.isolatedVersion();
        Map<Integer, List<Source>> active = new HashMap<>();
        List<Object> tmp = new ArrayList<>(4);
        for (int p = 0; p < isolatedProviders.size(); p++) {
            var entry = controls.isolatedProviders().get(p);
            var provider = entry.provider;
            if (!provider.isIsolatedMode() || entry.role == HatchRole.CONTROL) continue;
            int slots = provider.isolatedSlotCount();
            for (int slot = 0; slot < slots; slot++) {
                if (!provider.hasIsolatedSlotContent(slot)) continue;
                int id = isolatedId(provider, p, slot);
                for (int i = 0; i < registry.size(); i++) {
                    tmp.clear();
                    ResourceType type = registry.getByOrdinal(i);
                    provider.collectIsolatedSlotHandlers(slot, type, tmp);
                    for (Object handler : tmp) {
                        if (!type.handlerClass().isInstance(handler))
                            throw new IllegalArgumentException("Invalid handler");
                        List<Source> sources = active.computeIfAbsent(id, ignored -> new ArrayList<>());
                        sources.add(new Source(i, entry.role, entry.selector, id, false, handler));
                        if (entry.alias != null)
                            sources.add(new Source(i, entry.role, entry.alias, id, false, handler));
                        isolatedGroups.putIfAbsent(id, new IsolatedSlotRef(provider, slot));
                    }
                }
            }
        }
        boolean changed = isolatedGroups.keySet().removeIf(id -> {
            if (active.containsKey(id)) return false;
            groups.remove(id);
            return true;
        });
        for (var entry : active.entrySet()) {
            int id = entry.getKey();
            Group previous = groups.get(id);
            if (previous == null || !previous.sameSources(entry.getValue())) {
                groups.put(id, new Group(id, entry.getValue(), true));
                changed = true;
            }
        }
        if (changed) orderScopes();
        return changed;
    }

    public long refresh() {
        boolean baseChanged = base.changed() || version == 0;
        if (!baseChanged && isolatedProviders.isEmpty()) return version;
        return refreshGroups(baseChanged);
    }

    private long refreshGroups(boolean baseChanged) {
        boolean layoutChanged = syncIsolated();
        if (scopes == null) orderScopes();
        boolean dirty = layoutChanged || baseChanged;
        if (baseChanged) {
            sharedScope.refresh(false);
            if (!groups.isEmpty()) {
                for (Scope scope : scopes) scope.refresh(false);
            }
        }
        for (Integer id : isolatedGroups.keySet()) {
            Group group = groups.get(id);
            boolean changed = group.revisions.changed();
            if (!baseChanged && (changed || !group.combined.initialized)) {
                group.combined.refresh(false);
                dirty = true;
            }
        }
        if (dirty) version++;
        return version;
    }

    public long revision() {
        return version;
    }

    ResourceLedgerView[][] snapshot() {
        return snapshot(~0);
    }

    ResourceLedgerView[][] snapshot(int used) {
        ResourceLedgerView[][] result = new ResourceLedgerView[scopes.length][];
        for (int g = 0; g < scopes.length; g++) {
            result[g] = scopes[g].snapshot(used);
        }
        return result;
    }

    IsolatedSlotRef ref(int group) {
        return isolatedGroups.get(group);
    }

    private IsolatedSlotRef ref(BlockPos position, int slot) {
        for (IsolatedSlotProvider p : isolatedProviders) {
            if (p.isIsolatedMode()
                    && position.equals(p.providerPosition())
                    && slot >= 0
                    && slot < p.isolatedSlotCount()) {
                return new IsolatedSlotRef(p, slot);
            }
        }
        return null;
    }

    void refreshIsolatedIfNeeded() {
        if (!isolatedProviders.isEmpty() && isolatedVersion != controls.isolatedVersion()) {
            refresh();
        }
    }

    Scope resume(int group, BlockPos position, int slot) {
        refreshIsolatedIfNeeded();
        if (position == null) {
            return group(group);
        }
        for (var entry : isolatedGroups.entrySet()) {
            IsolatedSlotRef ref = entry.getValue();
            if (slot == ref.slot && position.equals(ref.provider.providerPosition())) {
                return group(entry.getKey());
            }
        }
        // An empty pattern disappears from the search index after its ingredients are paid.
        IsolatedSlotRef existing = ref(position, slot);
        return existing != null && !existing.provider.hasIsolatedSlotContent(slot) ? sharedScope : null;
    }

    Scope group(int id) {
        for (int i = scopes.length - 1; i >= 0; i--) {
            if (scopes[i].group == id) {
                return scopes[i];
            }
        }
        return id < 0 ? sharedScope : null;
    }

    void completedCraft() {
        for (var provider : isolatedProviders) provider.onCraftCompleted();
    }

    boolean resumeLock(RecipeExecution work) {
        IsolatedSlotRef ref = ref(work.providerPos, work.providerSlot);
        if (ref == null) return false;
        ref.provider.onControllerRecipeStarted(ref.slot);
        return true;
    }

    void notifyRecipeStarted(int groupId) {
        if (isolatedProviders.isEmpty()) {
            return;
        }
        IsolatedSlotRef ref = isolatedGroups.get(groupId);
        if (ref != null) {
            ref.provider.onControllerRecipeStarted(ref.slot);
        } else {
            for (int i = 0; i < isolatedProviders.size(); i++) {
                isolatedProviders.get(i).onControllerRecipeStarted(-1);
            }
        }
    }

    void notifyRecipeFinished(RecipeExecution work, boolean controllerIdle) {
        if (isolatedProviders.isEmpty()) {
            return;
        }
        IsolatedSlotRef ref =
                work.providerPos == null ? isolatedGroups.get(work.group) : ref(work.providerPos, work.providerSlot);
        if (ref != null) {
            ref.provider.onControllerRecipeFinished(ref.slot);
        } else if (work.providerPos == null) {
            for (int i = 0; i < isolatedProviders.size(); i++) {
                isolatedProviders.get(i).onControllerRecipeFinished(-1);
            }
        }
        if (controllerIdle) {
            for (int i = 0; i < isolatedProviders.size(); i++) {
                isolatedProviders.get(i).onControllerIdle();
            }
        }
    }
}
