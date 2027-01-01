package com.shiver.mmceu.machine.component;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.IsolatedSlotProvider;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.hatch.RevisionListener;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot.HatchVersions;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.MaintenanceBehavior;
import com.shiver.mmceu.hatch.behavior.MufflerBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.behavior.ParallelEqualizerBehavior;
import com.shiver.mmceu.hatch.behavior.ProcessingBehavior;
import com.shiver.mmceu.hatch.behavior.SelfCycleBehavior;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.math.BlockPos;

public final class HatchBusIndex {
    private final int[] threads = new int[6];

    public int capacity(int normal, int custom) {
        var p = MMCEUConfig.current.processing;
        return ProcessingBehavior.capacity(
                normal, custom, ProcessingBehavior.threadMultiplier(threads, p.threads, p.stackThreads));
    }

    public void applyOverclocks(ModifierLedger ledger) {
        var p = MMCEUConfig.current.processing;
        Map<Long, ModifierLedger.Factor> selected = new LinkedHashMap<>();
        int highest = -1;
        for (var entry : bindings.entrySet()) {
            ProcessingBehavior processing = entry.getValue().tile.behavior(ProcessingBehavior.class);
            if (processing == null || !processing.overclock) continue;
            int tier = processing.tier;
            if (!p.stackOverclocks) {
                if (tier <= highest) continue;
                selected.clear();
                highest = tier;
            }
            selected.put(entry.getKey(), ModifierLedger.Factor.overclock(p.duration[tier], p.energy[tier]));
        }
        ledger.replaceOverclocks(selected);
    }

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
    private MaintenanceBehavior maintenance;
    private int maintenanceCount;
    private final List<MufflerBehavior> mufflers = new ArrayList<>();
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

    private boolean exhaustRunning;
    private final Runnable serviceChanged;
    private final Runnable controlsChanged;

    public HatchBusIndex(ResourceTypeRegistry registry, Runnable wakeup, Runnable controlsChanged) {
        this(registry, wakeup, controlsChanged, () -> {});
    }

    public HatchBusIndex(
            ResourceTypeRegistry registry, Runnable wakeup, Runnable controlsChanged, Runnable serviceChanged) {
        this.serviceChanged = serviceChanged;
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
        long isolatedSig, isolatedLayout;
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
        }

        void captureIsolatedLayout() {
            isolatedSig = isolatedProvider.isolatedOccupancySignature();
            isolatedLayout = isolatedSig == 0 ? 0 : isolatedProvider.isolatedLayoutVersion();
        }

        @Override
        public void onHatchChanged(long revision, int mask) {
            if (index >= live.length || live[index] != this) {
                return;
            }
            int nextGroup = selectedGroup == null ? group : selectedGroup.groupId();
            long nextPhysicalId = tile.physicalHatchId();
            if (role != tile.ioRole() || group != nextGroup || ids[index] != nextPhysicalId) {
                group = nextGroup;
                role = tile.ioRole();
                ids[index] = nextPhysicalId;
                rebuildBuckets();
            } else if (isolatedProvider != null) {
                long previousSig = isolatedSig, previousLayout = isolatedLayout;
                captureIsolatedLayout();
                if (previousSig != isolatedSig || previousLayout != isolatedLayout) isolatedVersion++;
            }
            versions.set(index, revision);
            if ((mask & ResourceMask.SERVICE) != 0) {
                serviceChanged.run();
            }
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
        cyclePositions.clear();
        routingVersion++;
        for (Binding binding : live) {
            binding.tile.unsubscribe(binding);
        }
        bindings.clear();
        Arrays.fill(threads, 0);
        maintenance = null;
        maintenanceCount = 0;
        setExhaustRunning(false);
        mufflers.clear();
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

    private final Map<Object, BlockPos> cyclePositions = new IdentityHashMap<>();

    public BlockPos cyclePosition(Object handler) {
        return cyclePositions.get(handler);
    }

    private <H> void collect(TileHatch tile, ResourceType<?, ?, H> type, List<Object> values) {
        List<H> handlers = new ArrayList<>();
        tile.collectResourceHandlers(type, handlers);
        if (tile.behavior(SelfCycleBehavior.class) != null) {
            for (H handler : handlers) {
                cyclePositions.put(handler, tile.getPos());
            }
        }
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
        cyclePositions.clear();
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
        boolean wasRunning = exhaustRunning;
        Arrays.fill(threads, 0);
        maintenance = null;
        maintenanceCount = 0;
        setExhaustRunning(false);
        mufflers.clear();
        List<ParallelBehavior> parallels = new ArrayList<>();
        List<ParallelEqualizerBehavior> equalizers = new ArrayList<>();
        List<UpgradeBehavior> upgrades = new ArrayList<>();
        List<SmartInterfaceBehavior> smarts = new ArrayList<>();
        smartGroups = new int[live.length];
        List<TileHatch> smartTiles = new ArrayList<>();
        List<IsolatedProviderEntry> isolated = new ArrayList<>();
        for (Binding binding : live) {
            ProcessingBehavior processing = binding.tile.behavior(ProcessingBehavior.class);
            if (processing != null && !processing.overclock) {
                threads[processing.tier]++;
            }
            var service = binding.tile.behavior(MaintenanceBehavior.class);
            if (service != null && service != maintenance) {
                maintenance = service;
                maintenanceCount++;
            }
            var muffler = binding.tile.behavior(MufflerBehavior.class);
            if (muffler != null && !mufflers.contains(muffler)) {
                mufflers.add(muffler);
            }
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
                binding.captureIsolatedLayout();
                isolated.add(new IsolatedProviderEntry(
                        binding.isolatedProvider, binding.role, binding.selector, binding.alias));
            }
        }
        parallelHatches = parallels.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(parallels);
        equalizerHatches = equalizers.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(equalizers);
        upgradeBuses = upgrades.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(upgrades);
        smartInterfaces = smarts.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(smarts);
        smartInterfaceTiles = smartTiles.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(smartTiles);
        setExhaustRunning(wasRunning);
        isolatedProviders = isolated.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(isolated);
    }

    public String missingHatch(MachineBehaviorSpec spec) {
        if (spec.maintenance && maintenanceCount == 0) {
            return "error.mmceu.maintenance.no_hatch";
        }
        if (spec.muffler && mufflers.isEmpty()) {
            return "error.mmceu.muffler.no_hatch";
        }
        return null;
    }

    public String failure(MachineBehaviorSpec spec) {
        String missing = missingHatch(spec);
        if (missing != null) {
            return missing;
        }
        if (spec.maintenance) {
            if (maintenanceCount > 1) {
                return "error.mmceu.maintenance.too_many";
            }
            if (maintenance.needsMaintenance()) {
                return "error.mmceu.maintenance.needs_repair";
            }
        }
        if (spec.muffler) {
            for (int i = 0; i < mufflers.size(); i++) {
                String failure = mufflers.get(i).failure();
                if (failure != null) {
                    return failure;
                }
            }
        }
        return null;
    }

    public void setExhaustRunning(boolean running) {
        if (exhaustRunning == running) {
            return;
        }
        exhaustRunning = running;
        for (int i = 0; i < mufflers.size(); i++) {
            mufflers.get(i).setMachineRunning(running);
        }
    }

    public void completed(MachineBehaviorSpec spec, float multiplier) {
        if (spec.maintenance && maintenance != null) {
            maintenance.completed(multiplier);
        }
        if (spec.muffler) {
            for (int i = 0; i < mufflers.size(); i++) {
                mufflers.get(i).completed();
            }
        }
    }

    public int effectiveParallelLimit(MachineBehaviorSpec spec) {
        if (!spec.parallelizable) {
            return 1;
        }
        long total = spec.internalParallelism;
        for (int i = 0; i < parallelHatches.size() && total < spec.maxParallelism; i++) {
            total += parallelHatches.get(i).parallel();
        }
        return (int) Math.max(1, Math.min(spec.maxParallelism, total));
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
