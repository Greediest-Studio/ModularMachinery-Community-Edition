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
import java.util.TreeSet;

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
            sources.add(new Source(ordinal, role, tag == null ? "" : tag, group, shared, handler));
            return this;
        }

        public RecipeInventory build() {
            return new RecipeInventory(registry, sources);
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
        List<HatchBusIndex.IsolatedProviderEntry> entries = bus.isolatedProviders();
        Map<Integer, IsolatedSlotRef> isolatedMap = entries.isEmpty() ? Collections.emptyMap() : new HashMap<>();
        List<IsolatedSlotProvider> providers =
                entries.isEmpty() ? Collections.emptyList() : new ArrayList<>(entries.size());
        List<Object> tmp = entries.isEmpty() ? null : new ArrayList<>(4);
        for (int p = 0; p < entries.size(); p++) {
            HatchBusIndex.IsolatedProviderEntry entry = entries.get(p);
            providers.add(entry.provider);
            if (!entry.provider.isIsolatedMode() || entry.role == HatchRole.CONTROL) {
                continue;
            }
            int slotCount = entry.provider.isolatedSlotCount();
            for (int slot = 0; slot < slotCount; slot++) {
                if (!entry.provider.hasIsolatedSlotContent(slot)) {
                    continue;
                }
                var pos = entry.provider.providerPosition();
                int isolatedGroupId = pos == null
                        ? -(p * 1024 + slot + 1)
                        : (java.util.Objects.hash(pos.getX(), pos.getY(), pos.getZ(), slot) | Integer.MIN_VALUE);
                while (isolatedMap.containsKey(isolatedGroupId)
                        && (isolatedMap.get(isolatedGroupId).slot != slot
                                || !java.util.Objects.equals(
                                        pos,
                                        isolatedMap
                                                .get(isolatedGroupId)
                                                .provider
                                                .providerPosition()))) {
                    isolatedGroupId = (isolatedGroupId + 1) | Integer.MIN_VALUE;
                }
                boolean addedAny = false;
                for (int i = 0; i < registry.size(); i++) {
                    tmp.clear();
                    ResourceType type = registry.getByOrdinal(i);
                    entry.provider.collectIsolatedSlotHandlers(slot, type, tmp);
                    for (int k = 0; k < tmp.size(); k++) {
                        builder.add(type, entry.role, entry.selector, isolatedGroupId, false, tmp.get(k));
                        if (entry.alias != null) {
                            builder.add(type, entry.role, entry.alias, isolatedGroupId, false, tmp.get(k));
                        }
                        addedAny = true;
                    }
                }
                if (addedAny) {
                    isolatedMap.put(isolatedGroupId, new IsolatedSlotRef(entry.provider, slot));
                }
            }
        }
        return new RecipeInventory(registry, builder.sources, isolatedMap, providers, bus);
    }

    static final class Scope {
        final ResourceTypeRegistry registry;
        final int group;
        final ResourceLedgerView[] balances;
        final List<Source> sources;
        private final List<Object>[] inputs, outputs;
        private final long[][] inputRevisions;
        private final ResourceLedgerView[] frozen;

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
                    boolean dirty = force;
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
        }

        ResourceLedgerView[] snapshot(int used) {
            // Publish a new reference array. Previously published copies may still be in flight.
            ResourceLedgerView[] result = new ResourceLedgerView[balances.length];
            for (int i = 0; i < balances.length; i++) {
                if ((used & (1 << i)) == 0) continue;
                ResourceLedgerView copy = frozen[i];
                if (copy == null) {
                    copy = registry.getByOrdinal(i).createLedgerView();
                    balances[i].copyResidualsTo(copy);
                    if (copy instanceof BaseLedger) ((BaseLedger) copy).detachSources();
                    if (copy instanceof ItemLedger items) items.freezeFuelCache();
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
    final Scope[] scopes;
    private final Scope sharedScope;
    private final int localOnlyScopes;
    private final ResourceHandler[] tracked;
    private final boolean untracked;
    private final long[] revisions;
    private final HatchBusIndex controls;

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

    private final Map<Integer, IsolatedSlotRef> isolatedGroups;
    private final List<IsolatedSlotProvider> isolatedProviders;
    private long version;

    private RecipeInventory(ResourceTypeRegistry registry, List<Source> all) {
        this(registry, all, Collections.emptyMap(), Collections.emptyList(), null);
    }

    private RecipeInventory(
            ResourceTypeRegistry registry,
            List<Source> all,
            Map<Integer, IsolatedSlotRef> isolatedGroups,
            List<IsolatedSlotProvider> isolatedProviders,
            HatchBusIndex controls) {
        this.controls = controls;
        this.isolatedGroups = isolatedGroups;
        this.isolatedProviders = isolatedProviders;
        Source[] sources = all.toArray(new Source[0]);
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        List<ResourceHandler> handlers = new ArrayList<>();
        for (Source source : sources) {
            if (seen.put(source.handler, Boolean.TRUE) == null && source.handler instanceof ResourceHandler handler) {
                handlers.add(handler);
            }
        }
        tracked = handlers.toArray(new ResourceHandler[0]);
        revisions = new long[tracked.length];
        untracked = tracked.length != seen.size();
        TreeSet<Integer> ids = new TreeSet<>();
        boolean shared = false;
        for (Source s : sources) {
            if (!s.shared) {
                ids.add(s.group);
            } else {
                shared = true;
            }
        }
        if (controls != null) {
            for (int i = 0; i < controls.smartInterfaces().size(); i++) {
                if (controls.smartGroup(i) != 0) {
                    ids.add(controls.smartGroup(i));
                }
            }
        }
        boolean isolated = !ids.isEmpty();
        localOnlyScopes = isolated && shared ? ids.size() : 0;
        if (!isolated) {
            ids.add(0);
        }
        List<Scope> built = new ArrayList<>();
        for (int pass = 0; pass < (isolated && shared ? 2 : 1); pass++) {
            for (int id : ids) {
                List<Source> scope = new ArrayList<>();
                for (Source s : sources) {
                    if (!s.shared && s.group == id) {
                        scope.add(s);
                    }
                }
                for (Source s : sources) {
                    if (!s.shared) {
                        continue;
                    }
                    if (pass == 1 || !isolated || s.role == HatchRole.OUTPUT) {
                        scope.add(s);
                    } else if (s.role == HatchRole.HYBRID) {
                        scope.add(new Source(s.ordinal, HatchRole.OUTPUT, s.tag, id, true, s.handler));
                    }
                }
                built.add(new Scope(registry, id, scope));
            }
        }
        scopes = built.toArray(new Scope[0]);
        List<Source> sharedOnly = new ArrayList<>();
        for (Source s : sources) {
            if (s.shared) {
                sharedOnly.add(s);
            }
        }
        sharedScope = new Scope(registry, 0, sharedOnly);
        refresh();
    }

    public long refresh() {
        boolean dirty = version == 0 || untracked;
        for (int i = 0; i < tracked.length; i++) {
            long rev = tracked[i].getRevision();
            if (revisions[i] != rev) {
                dirty = true;
                revisions[i] = rev;
            }
        }
        if (dirty) {
            for (Scope scope : scopes) {
                scope.refresh(version == 0);
            }
            version++;
        }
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
        ResourceLedgerView[][] result = new ResourceLedgerView[scopes.length][];
        for (int g = 0; g < scopes.length; g++) {
            result[g] = scopes[g].snapshot(used);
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

    Scope resume(int group, net.minecraft.util.math.BlockPos position, int slot) {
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
