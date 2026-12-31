package com.shiver.mmceu.machine.component;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.IsolatedSlotProvider;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.hatch.RevisionListener;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot.HatchVersions;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelEqualizerBehavior;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class HatchBusIndex {
    private static final int ROLES = HatchRole.values().length;
    private final ResourceTypeRegistry registry;
    private final Runnable wakeup;
    private final Map<Long, Binding> bindings = new LinkedHashMap<>();
    private Binding[] live = new Binding[0];
    private long[] ids = new long[0];
    private HatchVersions versions = new HatchVersions();
    private Bucket[] buckets = new Bucket[0];
    private int[] offsets;
    private boolean mainThread;
    private List<ParallelBehavior> parallelHatches = Collections.emptyList();
    private List<ParallelEqualizerBehavior> equalizerHatches = Collections.emptyList();
    private List<UpgradeBehavior> upgradeBuses = Collections.emptyList();
    private int[] smartGroups = new int[0];
    private List<SmartInterfaceBehavior> smartInterfaces = Collections.emptyList();
    private List<TileHatch> smartInterfaceTiles = Collections.emptyList();
    private List<IsolatedProviderEntry> isolatedProviders = Collections.emptyList();

    public static final class IsolatedProviderEntry {
        public final IsolatedSlotProvider provider;
        public final HatchRole role;
        public final String selector, alias;

        IsolatedProviderEntry(IsolatedSlotProvider provider, HatchRole role, String selector, String alias) {
            this.provider = provider;
            this.role = role;
            this.selector = selector;
            this.alias = alias;
        }
    }

    private final Runnable controlsChanged;

    public HatchBusIndex(ResourceTypeRegistry registry, Runnable wakeup) {
        this(registry, wakeup, null);
    }

    public HatchBusIndex(ResourceTypeRegistry registry, Runnable wakeup, Runnable controlsChanged) {
        this.controlsChanged = controlsChanged;
        this.registry = registry;
        this.wakeup = wakeup;
        offsets = new int[registry.size() * ROLES + 1];
    }

    public boolean compatible(ResourceTypeRegistry types) {
        return offsets.length == types.size() * ROLES + 1 && registry.all().equals(types.all());
    }

    private final class Binding implements RevisionListener {
        final TileHatch tile;
        final String selector, alias;
        final GroupInputBehavior selectedGroup;
        final IsolatedSlotProvider isolatedProvider;
        int group, index;
        long isolatedSig;
        HatchRole role;

        Binding(TileHatch tile, FunctionalSlot slot, String suffix) {
            alias = suffix == null || slot.selectorTag == null ? null : slot.selectorTag + suffix;
            this.tile = tile;
            role = tile.ioRole();
            selector = slot.selectorTag == null ? tile.spec().selectorTag() : slot.selectorTag;
            selectedGroup = slot.groupId == null ? tile.behavior(GroupInputBehavior.class) : null;
            group = selectedGroup != null
                    ? selectedGroup.groupId()
                    : slot.groupId == null ? tile.spec().defaultGroupId() : slot.groupId;
            isolatedProvider = tile.behavior(IsolatedSlotProvider.class);
            isolatedSig = isolatedProvider == null ? 0L : isolatedProvider.isolatedOccupancySignature();
        }

        @Override
        public void onHatchChanged(long revision, int mask) {
            if (index >= live.length || live[index] != this) {
                return;
            }
            int nextGroup = selectedGroup == null ? group : selectedGroup.groupId();
            long nextPhysicalId = tile.physicalHatchId();
            long nextIsolatedSig = isolatedProvider == null ? 0L : isolatedProvider.isolatedOccupancySignature();
            if (role != tile.ioRole() || group != nextGroup || ids[index] != nextPhysicalId) {
                group = nextGroup;
                role = tile.ioRole();
                ids[index] = nextPhysicalId;
                isolatedSig = nextIsolatedSig;
                rebuildBuckets();
            } else if (isolatedSig != nextIsolatedSig || (nextIsolatedSig != 0 && (mask & ResourceMask.CONTROL) != 0)) {
                // Occupied patterns contribute local scopes, never shared routing buckets.
                isolatedSig = nextIsolatedSig;
                isolatedVersion++;
            }
            versions.set(index, revision);
            if ((mask & ResourceMask.UPGRADE) != 0) {
                controlsChanged();
            }
            wakeup.run();
        }
    }

    void controlsChanged() {
        if (controlsChanged != null) {
            controlsChanged.run();
        }
    }

    private static final class Bucket {
        final String selector;
        final int group;
        final Object[] handlers;

        Bucket(String selector, int group, List<Object> values) {
            this.selector = selector;
            this.group = group;
            handlers = values.toArray();
        }
    }

    boolean sameHatch(long position, Object tile) {
        Binding binding = bindings.get(position);
        return binding == null ? !(tile instanceof TileHatch) : binding.tile == tile;
    }

    void bind(long position, FunctionalSlot slot, Object value) {
        bind(position, slot, value, null);
    }

    void bind(long position, FunctionalSlot slot, Object value, String suffix) {
        Binding old = bindings.remove(position);
        if (old != null) {
            old.tile.unsubscribe(old);
        }
        if (value instanceof TileHatch) {
            bindings.put(position, new Binding((TileHatch) value, slot, suffix));
        }
    }

    public void clear() {
        routingVersion++;
        for (Binding binding : live) {
            binding.tile.unsubscribe(binding);
        }
        bindings.clear();
        live = new Binding[0];
        ids = new long[0];
        versions = new HatchVersions();
        buckets = new Bucket[0];
        offsets = new int[registry.size() * ROLES + 1];
        mainThread = false;
        parallelHatches = Collections.emptyList();
        equalizerHatches = Collections.emptyList();
        upgradeBuses = Collections.emptyList();
        smartInterfaces = Collections.emptyList();
        smartInterfaceTiles = Collections.emptyList();
        isolatedProviders = Collections.emptyList();
    }

    private static <H> void collect(TileHatch tile, ResourceType<?, ?, H> type, List<Object> values) {
        List<H> handlers = new ArrayList<>();
        tile.collectResourceHandlers(type, handlers);
        values.addAll(handlers);
    }

    void freeze() {
        live = bindings.values().toArray(new Binding[0]);
        ids = new long[live.length];
        versions = new HatchVersions(new long[live.length]);
        for (int i = 0; i < live.length; i++) {
            Binding binding = live[i];
            binding.index = i;
            ids[i] = binding.tile.physicalHatchId();
            binding.tile.subscribe(binding);
        }
        syncLiveRevisions();
        rebuildBuckets();
    }

    private long routingVersion, isolatedVersion;

    public long isolatedVersion() {
        return isolatedVersion;
    }

    public long routingVersion() {
        return routingVersion;
    }

    private void rebuildBuckets() {
        routingVersion++;
        mainThread = false;
        offsets = new int[registry.size() * ROLES + 1];
        List<Bucket> result = new ArrayList<>();
        int axis = 0;
        for (ResourceType<?, ?, ?> type : registry.all()) {
            for (HatchRole role : HatchRole.values()) {
                Map<String, Map<Integer, List<Object>>> selectors = new LinkedHashMap<>();
                for (Binding binding : live) {
                    if (binding.role != role) {
                        continue;
                    }
                    List<Object> values = selectors
                            .computeIfAbsent(binding.selector, k -> new LinkedHashMap<>())
                            .computeIfAbsent(binding.group, k -> new ArrayList<>());
                    int start = values.size();
                    collect(binding.tile, type, values);
                    if (binding.alias != null && values.size() > start) {
                        selectors
                                .computeIfAbsent(binding.alias, k -> new LinkedHashMap<>())
                                .computeIfAbsent(binding.group, k -> new ArrayList<>())
                                .addAll(values.subList(start, values.size()));
                    }
                }
                for (Map.Entry<String, Map<Integer, List<Object>>> selector : selectors.entrySet()) {
                    for (Map.Entry<Integer, List<Object>> group :
                            selector.getValue().entrySet()) {
                        if (group.getValue().isEmpty()) {
                            continue;
                        }
                        for (Object value : group.getValue()) {
                            if (!(value instanceof ResourceHandler)
                                    || !((ResourceHandler) value).isNativeThreadSafe()) {
                                mainThread = true;
                            }
                        }
                        result.add(new Bucket(selector.getKey(), group.getKey(), group.getValue()));
                    }
                }
                offsets[++axis] = result.size();
            }
        }
        buckets = result.toArray(new Bucket[0]);
        List<ParallelBehavior> parallels = new ArrayList<>();
        List<ParallelEqualizerBehavior> equalizers = new ArrayList<>();
        List<UpgradeBehavior> upgrades = new ArrayList<>();
        List<SmartInterfaceBehavior> smarts = new ArrayList<>();
        smartGroups = new int[live.length];
        List<TileHatch> smartTiles = new ArrayList<>();
        List<IsolatedProviderEntry> isolated = new ArrayList<>();
        for (Binding binding : live) {
            ParallelBehavior p = binding.tile.behavior(ParallelBehavior.class);
            if (p != null) {
                parallels.add(p);
            }
            ParallelEqualizerBehavior eq = binding.tile.behavior(ParallelEqualizerBehavior.class);
            if (eq != null) {
                equalizers.add(eq);
            }
            UpgradeBehavior u = binding.tile.behavior(UpgradeBehavior.class);
            if (u != null && binding.tile.spec().role() == HatchRole.CONTROL) {
                upgrades.add(u);
            }
            SmartInterfaceBehavior s = binding.tile.behavior(SmartInterfaceBehavior.class);
            if (s != null) {
                smartGroups[smarts.size()] = binding.group;
                smarts.add(s);
                smartTiles.add(binding.tile);
            }
            if (binding.isolatedProvider != null) {
                binding.isolatedSig = binding.isolatedProvider.isolatedOccupancySignature();
                isolated.add(new IsolatedProviderEntry(
                        binding.isolatedProvider, binding.role, binding.selector, binding.alias));
            }
        }
        parallelHatches = parallels.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(parallels);
        equalizerHatches = equalizers.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(equalizers);
        upgradeBuses = upgrades.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(upgrades);
        smartInterfaces = smarts.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(smarts);
        smartInterfaceTiles = smartTiles.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(smartTiles);
        isolatedProviders = isolated.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(isolated);
    }

    public int effectiveParallelLimit(MachineBehaviorSpec spec) {
        if (!spec.parallelizable) {
            return 1;
        }
        long total = spec.internalParallelism;
        for (int i = 0; i < parallelHatches.size() && total < spec.maxParallelism; i++) {
            total += parallelHatches.get(i).parallel();
        }
        return (int) Math.min(spec.maxParallelism, total);
    }

    public List<ParallelBehavior> parallelHatches() {
        return parallelHatches;
    }

    public boolean hasParallelEqualizer() {
        for (int i = 0; i < equalizerHatches.size(); i++) {
            if (equalizerHatches.get(i).enabled()) {
                return true;
            }
        }
        return false;
    }

    public List<UpgradeBehavior> upgradeBuses() {
        return upgradeBuses;
    }

    public int smartGroup(int index) {
        return smartGroups[index];
    }

    public List<SmartInterfaceBehavior> smartInterfaces() {
        return smartInterfaces;
    }

    public List<TileHatch> smartInterfaceTiles() {
        return smartInterfaceTiles;
    }

    public List<IsolatedProviderEntry> isolatedProviders() {
        return isolatedProviders;
    }

    public int first(int ordinal, HatchRole role) {
        return offsets[ordinal * ROLES + role.ordinal()];
    }

    public int end(int ordinal, HatchRole role) {
        return offsets[ordinal * ROLES + role.ordinal() + 1];
    }

    public int bucket(int ordinal, HatchRole role, String selector, int group) {
        for (int i = first(ordinal, role); i < end(ordinal, role); i++) {
            if (buckets[i].group == group && buckets[i].selector.equals(selector)) {
                return i;
            }
        }
        return -1;
    }

    public int size(int bucket) {
        return buckets[bucket].handlers.length;
    }

    public String selector(int bucket) {
        return buckets[bucket].selector;
    }

    public int group(int bucket) {
        return buckets[bucket].group;
    }

    public Object handler(int bucket, int index) {
        return buckets[bucket].handlers[index];
    }

    public int ordinal(ResourceType<?, ?, ?> type) {
        return registry.ordinalOf(type);
    }

    public boolean mainThreadSnapshotRequired() {
        return mainThread;
    }

    public long[] sharedHatchIds() {
        return ids;
    }

    public HatchVersions versions() {
        return versions;
    }

    public void syncLiveRevisions() {
        for (int i = 0; i < live.length; i++) {
            versions.set(i, live[i].tile.getRevision());
        }
    }
}
