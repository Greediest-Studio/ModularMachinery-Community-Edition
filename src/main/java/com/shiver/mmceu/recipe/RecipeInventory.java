package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.IsolatedSlotProvider;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.EnergyLedger;
import com.shiver.mmceu.hatch.resource.FluidLedger;
import com.shiver.mmceu.hatch.resource.ItemLedger;
import com.shiver.mmceu.hatch.resource.ItemResourceType;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import com.shiver.mmceu.machine.component.HatchBusIndex;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

@SuppressWarnings({"rawtypes", "unchecked"})
public final class RecipeInventory {
    static final class Source {
        final int ordinal, group;
        final HatchRole role;
        final String tag;
        final Object handler;
        final boolean shared;

        Source(int ordinal, HatchRole role, String tag, int group, boolean shared, Object handler) {
            this.ordinal = ordinal;
            this.role = role;
            this.tag = tag;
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
            String selector = tag == null ? "" : tag;
            if (type instanceof ItemResourceType && handler instanceof FlatItemStorage.Composite composite) {
                for (FlatItemStorage storage : composite.storages()) {
                    sources.add(new Source(ordinal, role, selector, group, shared, storage));
                }
            } else {
                sources.add(new Source(ordinal, role, selector, group, shared, handler));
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
        return new RecipeInventory(registry, builder.sources, bus);
    }

    static final class Scope {
        final ResourceTypeRegistry registry;
        final int group;
        final ResourceLedgerView[] balances;
        final List<Source> sources;
        private final List<Object>[] inputs, outputs;
        private final long[][] inputRevisions;
        private final ResourceLedgerView[] frozen;
        private boolean initialized;

        Scope(ResourceTypeRegistry registry, int group, List<Source> sources) {
            this.registry = registry;
            this.group = group;
            this.sources = sources;
            inputs = new List[registry.size()];
            outputs = new List[inputs.length];
            balances = new ResourceLedgerView[inputs.length];
            frozen = new ResourceLedgerView[balances.length];
            inputRevisions = new long[balances.length][];
            for (int i = 0; i < inputs.length; i++) {
                inputs[i] = select(i, true, "");
                outputs[i] = select(i, false, "");
                balances[i] = registry.getByOrdinal(i).createLedgerView();
                if (!inputs[i].isEmpty() && nativeInputs(inputs[i])) {
                    inputRevisions[i] = new long[inputs[i].size()];
                }
            }
        }

        private List<Object> select(int ordinal, boolean input, String tag) {
            List<Object> result = new ArrayList<>();
            next:
            for (Source source : sources) {
                if (source.ordinal != ordinal || (!tag.isEmpty() && !tag.equals(source.tag))) {
                    continue;
                }
                if (source.role != HatchRole.HYBRID && source.role != (input ? HatchRole.INPUT : HatchRole.OUTPUT)) {
                    continue;
                }
                for (Object handler : result) {
                    if (handler == source.handler) {
                        continue next;
                    }
                }
                result.add(source.handler);
            }
            return Collections.unmodifiableList(result);
        }

        List<Object> handlers(int ordinal, boolean input, String tag) {
            return tag.isEmpty() ? (input ? inputs : outputs)[ordinal] : select(ordinal, input, tag);
        }

        private static boolean nativeInputs(List<Object> handlers) {
            for (Object handler : handlers) {
                if (!(handler instanceof FlatItemStorage
                        || handler instanceof FlatFluidStorage
                        || handler instanceof LongEnergyStorage)) return false;
            }
            return true;
        }

        void refresh() {
            refresh(true);
        }

        // A shared output change or an energy debit must not rebuild every isolated item ledger.
        void refresh(boolean force) {
            for (int i = 0; i < balances.length; i++) {
                List<Object> list = inputs[i];
                if (list.isEmpty()) continue;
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
                ledger.clear();
                ResourceType type = registry.getByOrdinal(i);
                for (int j = 0; j < list.size(); j++) {
                    type.accumulateIntoLedger(list.get(j), ledger);
                }
            }
            initialized = true;
        }

        ResourceLedgerView[] snapshot(int used, boolean fuel) {
            // Publish a new reference array. Previously published copies may still be in flight.
            ResourceLedgerView[] result = new ResourceLedgerView[balances.length];
            for (int i = 0; i < balances.length; i++) {
                if ((used & (1 << i)) == 0) continue;
                ResourceLedgerView copy = frozen[i];
                if (copy == null || fuel && copy instanceof ItemLedger items && !items.hasFuelCache()) {
                    if (fuel && balances[i] instanceof ItemLedger items) {
                        items.freezeFuelCache();
                    }
                    copy = registry.getByOrdinal(i).createLedgerView();
                    balances[i].copyResidualsTo(copy);
                    if (copy instanceof BaseLedger) ((BaseLedger) copy).detachSources();
                    if (copy instanceof ItemLedger || copy instanceof FluidLedger || copy instanceof EnergyLedger) {
                        frozen[i] = copy;
                    }
                }
                result[i] = copy;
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
    private int localOnlyScopes;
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
            boolean dirty = untracked;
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
        final Scope local, combined;
        final Revisions revisions;

        Group(int id, List<Source> sources, boolean pattern) {
            revisions = pattern ? new Revisions(sources) : null;
            local = scope(id, sources, sharedOutputs);
            combined = sharedScope.sources.isEmpty() ? local : scope(id, sources, sharedScope.sources);
        }

        private Scope scope(int id, List<Source> sources, List<Source> extra) {
            List<Source> all = new ArrayList<>(sources.size() + extra.size());
            all.addAll(sources);
            all.addAll(extra);
            return new Scope(registry, id, all);
        }

        boolean sameSources(List<Source> sources) {
            if (local.sources.size() != sources.size() + sharedOutputs.size()) return false;
            for (int i = 0; i < sources.size(); i++) {
                Source a = local.sources.get(i), b = sources.get(i);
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
        Map<Integer, List<Source>> fixed = new HashMap<>();
        for (Source source : all) {
            if (!source.shared) {
                fixed.computeIfAbsent(source.group, ignored -> new ArrayList<>())
                        .add(source);
                continue;
            }
            shared.add(source);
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
        sharedScope = new Scope(registry, 0, shared);
        fixed.forEach((id, sources) -> groups.put(id, new Group(id, sources, false)));
        refresh();
    }

    private void orderScopes() {
        if (groups.isEmpty()) {
            localOnlyScopes = 0;
            scopes = new Scope[] {sharedScope};
            return;
        }
        localOnlyScopes = sharedScope.sources.isEmpty() ? 0 : groups.size();
        scopes = new Scope[groups.size() + localOnlyScopes];
        int i = 0;
        for (Group group : groups.values()) {
            if (localOnlyScopes != 0) scopes[i] = group.local;
            scopes[localOnlyScopes + i++] = group.combined;
        }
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
        boolean layoutChanged = syncIsolated();
        if (scopes == null) orderScopes();
        boolean baseChanged = base.changed() || version == 0;
        boolean dirty = layoutChanged || baseChanged;
        if (baseChanged) {
            for (Scope scope : scopes) scope.refresh(false);
        } else if (layoutChanged && groups.isEmpty()) {
            // Shared inputs may have changed while the shared-only scope was absent.
            sharedScope.refresh(false);
        }
        for (Integer id : isolatedGroups.keySet()) {
            Group group = groups.get(id);
            boolean changed = group.revisions.changed();
            if (!baseChanged && (changed || !group.local.initialized)) {
                group.local.refresh(false);
                if (group.combined != group.local) group.combined.refresh(false);
                dirty = true;
            }
        }
        if (dirty) version++;
        return version;
    }

    public long revision() {
        return version;
    }

    int firstScope(boolean precheck) {
        return precheck ? localOnlyScopes : 0;
    }

    ResourceLedgerView[][] snapshot() {
        return snapshot(~0);
    }

    ResourceLedgerView[][] snapshot(int used) {
        return snapshot(used, true);
    }

    ResourceLedgerView[][] snapshot(int used, boolean fuel) {
        ResourceLedgerView[][] result = new ResourceLedgerView[scopes.length][];
        for (int g = 0; g < scopes.length; g++) {
            result[g] = scopes[g].snapshot(used, fuel);
        }
        return result;
    }

    IsolatedSlotRef ref(int group) {
        return isolatedGroups.get(group);
    }

    private IsolatedSlotRef ref(net.minecraft.util.math.BlockPos position, int slot) {
        for (IsolatedSlotProvider p : isolatedProviders) {
            if (p.isIsolatedMode()
                    && position.equals(p.providerPosition())
                    && slot >= 0
                    && slot < p.isolatedSlotCount()) return new IsolatedSlotRef(p, slot);
        }
        return null;
    }

    void refreshIsolatedIfNeeded() {
        if (!isolatedProviders.isEmpty() && isolatedVersion != controls.isolatedVersion()) {
            refresh();
        }
    }

    Scope resume(int group, net.minecraft.util.math.BlockPos position, int slot) {
        refreshIsolatedIfNeeded();
        if (position == null) return group(group);
        for (var entry : isolatedGroups.entrySet()) {
            IsolatedSlotRef ref = entry.getValue();
            if (slot == ref.slot && position.equals(ref.provider.providerPosition())) return group(entry.getKey());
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
