package com.shiver.mmceu.machine;

import static com.shiver.mmceu.machine.component.DeltaSyncTracker.*;

import com.shiver.mmceu.api.machine.*;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.machine.component.*;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.SlotState;
import com.shiver.mmceu.machine.mode.ModeState;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.util.List;
import java.util.concurrent.Callable;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

public final class TileController extends ControllerBinding
        implements ScheduledMachine, MachineHandle, StructureHandle.Listener, ReloadListener {
    private final DiagnosticMetrics metrics = new DiagnosticMetrics();
    private final DeltaSyncTracker sync = new DeltaSyncTracker();
    private StructureHandle structure;
    private HatchBusIndex hatches;
    private ModifierLedger modifiers;
    private ExecutionSlotPool pool;
    private ModeState modes;
    private RecipeDriver driver;
    private ReloadPolicy policy = com.shiver.mmceu.core.config.MMCEUConfig.current.runtime.reloadPolicy;
    private long generation;
    private int color = 0xffffff;
    // Unconfigured controllers keep MMCEU's original strong-power check.
    private int shutdownThreshold = 1;
    private boolean disabled, processing, loading, serviceBlocked;

    public TileController() {}

    public TileController(
            MachineDefinition definition, EnumFacing facing, ResourceTypeRegistry types, RecipeDriver driver) {
        bind(definition, facing, types, driver);
    }

    private NBTTagCompound modeMemory = new NBTTagCompound();

    private void rememberModes() {
        if (modes != null && structure != null) {
            NBTTagCompound saved = new NBTTagCompound();
            modes.write(saved);
            modeMemory.setTag(machineId().toString(), saved);
        }
    }

    private ModeState modesFor(MachineDefinition definition) {
        ModeState state = new ModeState(definition.meta.modes, () -> changed(MODE));
        state.read(modeMemory.getCompoundTag(definition.meta.id.toString()));
        return state;
    }

    private int capacity(MachineDefinition definition) {
        return (int) Math.min(
                Integer.MAX_VALUE, (long) definition.meta.maxExecutionSlots + definition.meta.coreThreads.size());
    }

    void bind(MachineDefinition definition, EnumFacing facing, ResourceTypeRegistry types, RecipeDriver driver) {
        serviceBlocked = false;
        this.driver = driver;
        color = definition.visual.displayColor;
        modes = modesFor(definition);
        hatches = new HatchBusIndex(types, this::hatchChanged, () -> driver.controlsChanged(this), this::checkHatches);
        modifiers = new ModifierLedger(types.size(), () -> changed(MODIFIERS));
        structure = new StructureHandle(definition, facing, hatches, modifiers, this);
        pool = new ExecutionSlotPool(this, driver, capacity(definition));
        driver.bound(this);
    }

    public RecipeDriver driver() {
        return driver;
    }

    public void refreshEvents() {
        pool.refreshEvents(scheduler);
        slotsChanged();
        requestSearch();
    }

    public StructureHandle structure() {
        return structure;
    }

    public HatchBusIndex hatches() {
        return hatches;
    }

    public ModifierLedger modifiers() {
        return modifiers;
    }

    public DiagnosticMetrics metrics() {
        return metrics;
    }

    public DeltaSyncTracker sync() {
        return sync;
    }

    public int color() {
        return color;
    }

    void releaseMachine() {
        if (structure != null) {
            structure.resetCasingColorsIfFormed();
        }
        clearPendingNbt();
        clearPendingListener(this, registry);
        detachMachine();
        clearBinding();
        syncFormedState();
    }

    void clearBinding() {
        rememberModes();
        structure = null;
        driver = null;
        hatches = null;
        modifiers = null;
        pool = null;
        modes = null;
        color = 0xffffff;
    }

    void readPower() {
        updateRedstone(world.getRedstonePowerFromNeighbors(pos));
    }

    public void updateRedstone(int signal) {
        setDisabled(shutdownThreshold > 0 && signal >= shutdownThreshold);
    }

    public int shutdownThreshold() {
        return shutdownThreshold;
    }

    public void configureRedstone(boolean reset) {
        setShutdownThreshold(reset ? 1 : (shutdownThreshold + 1) % 16);
    }

    public void setShutdownThreshold(int level) {
        if (level < 0 || level > 15 || level == shutdownThreshold) return;
        shutdownThreshold = level;
        if (world != null && !world.isRemote) {
            readPower();
            syncVisual();
        }
    }

    @Override
    protected void writeMetaNbt(NBTTagCompound tag) {
        super.writeMetaNbt(tag);
        tag.setInteger("ShutdownThreshold", shutdownThreshold);
    }

    @Override
    protected void readMetaNbt(NBTTagCompound tag) {
        super.readMetaNbt(tag);
        if (tag.hasKey("ShutdownThreshold"))
            shutdownThreshold = Math.max(0, Math.min(15, tag.getInteger("ShutdownThreshold")));
    }

    public long currentTick() {
        return scheduler == null ? 0 : scheduler.currentTick();
    }

    @Override
    public ResourceLocation machineId() {
        return structure.machineId;
    }

    @Override
    public EnumFacing facing() {
        return structure.facing;
    }

    @Override
    public MachineState state() {
        return structure == null ? MachineState.UNFORMED : metrics.state();
    }

    public ModeState modes() {
        return modes;
    }

    @Override
    public int mode() {
        return Math.min(31, modes.current().bitIndex);
    }

    @Override
    public long modeVersion() {
        return modes.version();
    }

    @Override
    public List<ExecutionSlotPool.Slot> slots() {
        return pool.view();
    }

    public int baseExecutionSlots() {
        return pool == null ? 0 : pool.baseCapacity();
    }

    public int executionCapacity() {
        return pool == null ? 0 : pool.capacity();
    }

    public int ordinaryExecutionSlots() {
        return pool == null ? 0 : Math.max(0, pool.capacity() - structure.definition.meta.coreThreads.size());
    }

    public int nextVisibleSlot(int from) {
        if (pool == null) return -1;
        if (from < structure.definition.meta.coreThreads.size() && from < slots().size()) return from;
        return pool.nextActive(from);
    }

    public int extraExecutionSlots() {
        return pool == null ? 0 : pool.extraCapacity();
    }

    public boolean ensureExecutionSlot(int index) {
        return pool != null && pool.ensureSlot(index);
    }

    public int nextActiveSlot(int from) {
        return pool == null ? -1 : pool.nextActive(from);
    }

    public int activeSlotCount() {
        return pool == null ? 0 : pool.activeCount();
    }

    public int availableParallelism(int total, int slot, boolean even) {
        return pool.availableParallelism(total, slot, even);
    }

    public void setExtraThreadCount(int extra) {
        if (pool != null) {
            pool.setExtraCapacity(extra, scheduler);
        }
    }

    @Override
    public long schedulerId() {
        return pos.toLong();
    }

    @Override
    public long[] sharedHatchIds() {
        return hatches.sharedHatchIds();
    }

    @Override
    public boolean hasMachineTickEvent() {
        return driver.machineTickEvent();
    }

    @Override
    public boolean canRun() {
        return !disabled && structure != null && structure.structureState() == StructureState.FORMED;
    }

    @Override
    public long controllerModeVersion() {
        return modeVersion();
    }

    @Override
    public long structureVersion() {
        return structure.version();
    }

    @Override
    public long modifierVersion() {
        return modifiers.resolved().modifierVersion;
    }

    @Override
    public long registrySnapshotVersion() {
        return Math.max(generation, driver.registryVersion());
    }

    @Override
    public SearchVersionSnapshot.HatchVersions hatchVersions() {
        return hatches.versions();
    }

    @Override
    public boolean matches(SearchVersionSnapshot snapshot) {
        hatches.syncLiveRevisions();
        return ScheduledMachine.super.matches(snapshot);
    }

    public void reloadPolicy(ReloadPolicy value) {
        policy = java.util.Objects.requireNonNull(value);
    }

    @Override
    public void onRegistryReloaded(RegistrySnapshot next) {
        onRegistryReloaded(next, policy);
    }

    public void onRegistryReloaded(RegistrySnapshot next, ReloadPolicy requested) {
        if (!next.report.valid()) {
            throw new IllegalArgumentException("Invalid registry");
        }
        if (structure == null) {
            retryBinding(next);
            return;
        }
        if (next.snapshotVersion <= generation) {
            return;
        }
        MachineDefinition replacement = next.machines.get(machineId());
        ResourceTypeRegistry types =
                replacement == null ? null : next.books.get(machineId()).resources();
        boolean resize = types != null && !hatches.compatible(types);
        boolean keep = !resize && requested == ReloadPolicy.MIGRATE_IF_COMPATIBLE && structure.compatible(replacement);
        keep = driver.onRegistryReloaded(next, keep ? requested : ReloadPolicy.SAFE_CANCEL) && keep;
        generation = next.snapshotVersion;
        if (!keep) {
            pool.cancelAll(scheduler);
        }
        if (resize) {
            hatches.clear();
            hatches = new HatchBusIndex(
                    types, this::hatchChanged, () -> driver.controlsChanged(this), this::checkHatches);
            modifiers = new ModifierLedger(types.size(), () -> changed(MODIFIERS));
            structure.replaceResources(hatches, modifiers);
        }
        rememberModes();
        structure.onRegistryReloaded(next, keep ? requested : ReloadPolicy.SAFE_CANCEL, index);
        if (replacement != null) {
            if (!keep) {
                pool = new ExecutionSlotPool(this, driver, capacity(replacement));
                modes = modesFor(replacement);
            }
            color = replacement.visual.displayColor;
        }
        topologyChanged(false);
        dirty(ALL);
    }

    void attachMachine(StructureAccess access) {
        structure.attach(pos, access, index.visuals());
        updateState();
        scheduler.register(this);
        if (structure.definition != null) {
            index.register(structure);
        }
        RegistrySnapshot current = registry.current();
        generation = 0;
        if (current != null
                && current.machines.get(machineId()) == structure.definition
                && structure.definition != null
                && driver.usesBook(current.books.get(machineId()))) {
            driver.onRegistryReloaded(current, ReloadPolicy.MIGRATE_IF_COMPATIBLE);
            generation = current.snapshotVersion;
        } else if (current != null) {
            onRegistryReloaded(current);
        }
    }

    void detachMachine() {
        if (scheduler == null || structure == null) {
            return;
        }
        pool.unbind();
        index.unregister(structure);
        scheduler.unregister(this);
        structure.detach();
        driver.invalidateInventory();
    }

    public boolean selectMode(int mode) {
        return modes.select(mode);
    }

    public void setColor(int value) {
        if ((value & 0xff000000) != 0) {
            throw new IllegalArgumentException("Invalid RGB");
        }
        if (value != color) {
            color = value;
            dirty(COLOR);
        }
    }

    public void setDisabled(boolean next) {
        if (disabled == next) {
            return;
        }
        disabled = next;
        if (pool == null) return;
        pool.pause(!canRun() || serviceBlocked);
        slotsChanged();
        changed(STATE);
    }

    private void dirty(int mask) {
        if (mask != 0 && !loading) {
            sync.mark(mask);
            markDirty();
        }
    }

    private void changed(int mask) {
        if (!loading && mask == MODIFIERS && pool != null) {
            pool.onModifiersChanged(modifiers.resolved(), scheduler);
        }
        dirty(mask);
        requestSearch();
    }

    private void hatchChanged() {
        if (!processing) {
            requestSearch();
        }
    }

    public void requestSearch() {
        if (pool != null) {
            pool.resetSearchCursor();
        }
        if (scheduler != null) {
            scheduler.notifyWakeup(this);
        }
    }

    public void continueThreadSearch(int nextSlot) {
        if (pool != null) {
            pool.advanceSearchCursor(nextSlot);
        }
        if (scheduler != null) {
            scheduler.notifyWakeup(this);
        }
    }

    @Override
    public void topologyChanged(boolean broken) {
        if (structure.definition != null && (broken || structure.structureState() == StructureState.FORMED)) {
            var meta = structure.definition.meta;
            pool.setBaseCapacity(hatches.capacity(meta.maxExecutionSlots, meta.coreThreads.size()), scheduler);
            hatches.applyOverclocks(modifiers);
        }
        checkHatches();
        if (scheduler == null) {
            return;
        }
        driver.invalidateInventory();
        pool.pause(!canRun() || serviceBlocked);
        if (broken) {
            pool.cancelAll(scheduler);
        } else if (structure.structureState() == StructureState.FORMED) {
            pool.rebind(scheduler);
        } else {
            pool.unbind();
        }
        updateExhaust();
        scheduler.notifyTopologyChanged(this);
        updateState();
        structure.syncComponents(pool, disabled);
        dirty(STRUCTURE | SLOTS);
        if (!loading) {
            syncVisual();
        }
        driver.structureChanged(structure.structureState() == StructureState.FORMED);
    }

    @Override
    public void modifiersChanged() {
        driver.structureChanged(true);
    }

    @Override
    public void diagnosticChanged() {
        dirty(DIAGNOSTIC);
    }

    @Override
    public ModifierLedger.Factor modifier(FunctionalSlot slot, Object tile) {
        return driver.modifier(slot, tile);
    }

    public boolean monitorsHatches() {
        if (structure == null || structure.definition == null) {
            return false;
        }
        var spec = structure.definition.behavior;
        return spec.maintenance || spec.muffler;
    }

    public String hatchFailure() {
        return monitorsHatches() && structure.structureState() == StructureState.FORMED
                ? hatches.failure(structure.definition.behavior)
                : null;
    }

    // 缺失仓室阻止启动，已安装仓室的故障仅暂停配方进度。
    public boolean checkHatchPresence() {
        if (!monitorsHatches()) {
            return true;
        }
        String failure = hatches.missingHatch(structure.definition.behavior);
        if (failure != null) {
            metrics.hatchFailure(failure);
        }
        return failure == null;
    }

    @Override
    public boolean progressPaused() {
        return serviceBlocked;
    }

    public boolean checkHatches() {
        String failure = hatchFailure();
        metrics.hatchFailure(failure);
        boolean blocked = failure != null;
        if (blocked != serviceBlocked) {
            serviceBlocked = blocked;
            pool.pause(!canRun() || blocked);
            dirty(SLOTS | DIAGNOSTIC);
            if (scheduler != null) {
                scheduler.notifyWakeup(this);
            }
        }
        return !blocked;
    }

    private void updateExhaust() {
        hatches.setExhaustRunning(canRun()
                && structure.definition.behavior.muffler
                && (pool.has(SlotState.ACTIVE_TICK) || pool.has(SlotState.TIMED_WAIT)));
    }

    public void slotsChanged() {
        updateExhaust();
        updateState();
        if (!loading) {
            structure.syncComponents(pool, disabled);
        }
        dirty(SLOTS);
    }

    private void updateState() {
        int delta = metrics.evaluate(structure.structureState(), disabled, pool, hasMachineTickEvent());
        dirty(delta);
        if (!loading && (delta & STATE) != 0 && scheduler != null) {
            syncVisual();
        }
    }

    @Override
    public boolean needsRecipeSearch() {
        return canRun() && (pool.freeSlot() >= 0 || pool.has(SlotState.OUTPUT_BLOCKED));
    }

    @Override
    public SearchProposal prepareSearch(long tick) {
        if (!checkHatchPresence()) {
            return null;
        }
        processing = true;
        try {
            pool.retryOutputs();
        } finally {
            processing = false;
        }
        if (pool.freeSlot() < 0) {
            return null;
        }
        hatches.syncLiveRevisions();
        return pool.prepare(captureVersions(), tick);
    }

    @Override
    public Callable<CommitProposal> buildAsyncSearch(SearchProposal input) {
        return driver.search(input);
    }

    @Override
    public CommitProposal resolveProposal(CommitProposal proposal) {
        if (!checkHatchPresence()) {
            return null;
        }
        return proposal.versions.registrySnapshotVersion == registrySnapshotVersion()
                ? driver.resolve(this, proposal)
                : null;
    }

    @Override
    public boolean commitProposal(CommitProposal result, long tick) {
        processing = true;
        try {
            return result.versions.registrySnapshotVersion == registrySnapshotVersion()
                    && canRun()
                    && result instanceof RecipeDriver.Start
                    && pool.start((RecipeDriver.Start) result, tick);
        } finally {
            processing = false;
        }
    }

    @Override
    public boolean tickActive(long tick) {
        long start = System.nanoTime();
        if (hasMachineTickEvent()) {
            driver.machineTick(this, tick);
        }
        if (canRun()) {
            processing = true;
            try {
                pool.tickActiveSlots(tick);
            } finally {
                processing = false;
            }
        }
        updateState();
        metrics.recordActive(System.nanoTime() - start);
        return pool.has(SlotState.ACTIVE_TICK);
    }

    @Override
    public void onTimedSlotComplete(int slot, long tick) {
        if (canRun() && !serviceBlocked && slots().get(slot).timedWait()) {
            pool.completeSlot(slot);
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        writeBaseNbt(tag);
        rememberModes();
        tag.setTag("MachineModes", modeMemory.copy());
        if (structure == null) {
            writePendingNbt(tag);
            return tag;
        }
        tag.setString("Machine", machineId().toString());
        tag.setInteger("Facing", facing().getHorizontalIndex());
        tag.setInteger("Color", color);
        tag.setBoolean("Disabled", disabled);
        writeVisual(tag);
        modes.write(tag);
        structure.write(tag);
        modifiers.write(tag);
        driver.saveController(tag);
        pool.write(tag);
        return tag;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        if (scheduler != null) {
            throw new IllegalStateException("Detach before loading a controller");
        }
        super.readFromNBT(tag);
        readMetaNbt(tag);
        modeMemory = tag.getCompoundTag("MachineModes").copy();
        clearPendingNbt();
        if (!tag.hasKey("Machine")) {
            return;
        }
        ResourceLocation id = NamespaceAliases.parse(tag.getString("Machine"));
        EnumFacing direction = EnumFacing.byHorizontalIndex(tag.getInteger("Facing"));
        if (structure == null) {
            if (!BlockController.bind(this, id, direction)) {
                storePendingNbt(tag);
                if (tag.hasKey("Color")) {
                    color = tag.getInteger("Color") & 0xffffff;
                }
                disabled = tag.getBoolean("Disabled");
                readVisual(tag);
                return;
            }
        } else if (!machineId().equals(id) || direction != facing()) {
            throw new IllegalArgumentException("Wrong controller");
        }
        if (!tag.getBoolean("DedicatedFresh")) restoreBoundState(tag);
    }

    void restoreBoundState(NBTTagCompound tag) {
        loading = true;
        try {
            color = tag.getInteger("Color") & 0xffffff;
            disabled = tag.getBoolean("Disabled");
            readVisual(tag);
            modes.read(tag);
            structure.read(tag);
            modifiers.read(tag);
            pool.setBaseCapacity(tag.getInteger("BaseSlots"), scheduler);
            driver.restoreController(tag);
            pool.read(tag);
            driver.restored();
            updateState();
        } finally {
            loading = false;
        }
    }
}
