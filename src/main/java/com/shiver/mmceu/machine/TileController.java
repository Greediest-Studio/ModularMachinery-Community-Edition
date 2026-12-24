package com.shiver.mmceu.machine;

import com.shiver.mmceu.api.machine.*;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.machine.component.*;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.SlotState;
import com.shiver.mmceu.machine.mode.ModeState;
import com.shiver.mmceu.runtime.MachineRuntimeScheduler;
import com.shiver.mmceu.structure.MachineDefinition;
import com.shiver.mmceu.structure.StructureEventHook;
import com.shiver.mmceu.structure.WorldStructureAccess;
import com.shiver.mmceu.structure.WorldStructureIndex;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

import java.util.List;
import java.util.concurrent.Callable;

import static com.shiver.mmceu.machine.component.DeltaSyncTracker.*;

public final class TileController extends ControllerSync implements ScheduledMachine, MachineHandle, StructureHandle.Listener, ReloadListener {
    private final DiagnosticMetrics metrics = new DiagnosticMetrics();
    private final DeltaSyncTracker sync = new DeltaSyncTracker();
    private StructureHandle structure;
    private HatchBusIndex hatches;
    private ModifierLedger modifiers;
    private ExecutionSlotPool pool;
    private ModeState modes;
    private MachineRuntimeScheduler scheduler;
    private WorldStructureIndex index;
    private RecipeDriver driver;
    private RegistryHolder registry = RegistryHolder.GLOBAL;
    private ReloadPolicy policy = com.shiver.mmceu.core.config.MMCEUConfig.current.runtime.reloadPolicy;
    private long generation;
    private int color;
    private boolean disabled, processing, loading;
    public TileController() {}
    public TileController(MachineDefinition definition, EnumFacing facing, ResourceTypeRegistry types, RecipeDriver driver) {
        bind(definition, facing, types, driver);
    }

    void bind(MachineDefinition definition, EnumFacing facing, ResourceTypeRegistry types, RecipeDriver driver) {
        this.driver = driver;
        color = definition.visual.displayColor;
        modes = new ModeState(definition.meta.modes, () -> changed(MODE));
        hatches = new HatchBusIndex(types, this::hatchChanged);
        modifiers = new ModifierLedger(types.size(), () -> changed(MODIFIERS));
        structure = new StructureHandle(definition, facing, hatches, modifiers, this);
        pool = new ExecutionSlotPool(this, driver, definition.meta.maxExecutionSlots);
        driver.bound(this);
    }
    public RecipeDriver driver() { return driver; }
    public void refreshEvents() { pool.refreshEvents(scheduler); slotsChanged(); requestSearch(); }
    public StructureHandle structure() { return structure; }
    public HatchBusIndex hatches() { return hatches; }
    public ModifierLedger modifiers() { return modifiers; }
    public DiagnosticMetrics metrics() { return metrics; }
    public DeltaSyncTracker sync() { return sync; }
    public int color() { return color; }
    public long currentTick() { return scheduler == null ? 0 : scheduler.currentTick(); }
    @Override public ResourceLocation machineId() { return structure.machineId; }
    @Override public EnumFacing facing() { return structure.facing; }
    @Override public MachineState state() { return metrics.state(); }
    @Override public int mode() { return modes.current().bitIndex; }
    @Override public long modeVersion() { return modes.version(); }
    @Override public List<ExecutionSlotPool.Slot> slots() { return pool.view(); }
    @Override public long schedulerId() { return pos.toLong(); }
    @Override public long[] sharedHatchIds() { return hatches.sharedHatchIds(); }
    @Override public boolean hasMachineTickEvent() { return driver.machineTickEvent(); }
    @Override public boolean canRun() { return !disabled && structure.structureState() == StructureState.FORMED; }
    @Override public long controllerModeVersion() { return modeVersion(); }
    @Override public long structureVersion() { return structure.version(); }
    @Override public long modifierVersion() { return modifiers.resolved().modifierVersion; }
    @Override public long registrySnapshotVersion() { return Math.max(generation, driver.registryVersion()); }
    @Override public SearchVersionSnapshot.HatchVersions hatchVersions() { return hatches.versions(); }
    @Override public boolean matches(SearchVersionSnapshot snapshot) {
        hatches.syncLiveRevisions();
        return ScheduledMachine.super.matches(snapshot);
    }
    public void reloadPolicy(ReloadPolicy value) { policy = java.util.Objects.requireNonNull(value); }
    @Override public void onRegistryReloaded(RegistrySnapshot next) { onRegistryReloaded(next, policy); }
    public void onRegistryReloaded(RegistrySnapshot next, ReloadPolicy requested) {
        if (!next.report.valid()) throw new IllegalArgumentException("Invalid registry");
        if (next.snapshotVersion <= generation) return;
        MachineDefinition replacement = next.machines.get(machineId());
        ResourceTypeRegistry types = replacement == null ? null : next.books.get(machineId()).resources();
        boolean resize = types != null && !hatches.compatible(types);
        boolean keep = !resize && requested == ReloadPolicy.MIGRATE_IF_COMPATIBLE && structure.compatible(replacement);
        keep = driver.onRegistryReloaded(next, keep ? requested : ReloadPolicy.SAFE_CANCEL) && keep;
        generation = next.snapshotVersion;
        if (!keep) pool.cancelAll(scheduler);
        if (resize) {
            hatches.clear();
            hatches = new HatchBusIndex(types, this::hatchChanged);
            modifiers = new ModifierLedger(types.size(), () -> changed(MODIFIERS));
            structure.replaceResources(hatches, modifiers);
        }
        structure.onRegistryReloaded(next, keep ? requested : ReloadPolicy.SAFE_CANCEL, index);
        if (replacement != null) {
            if (slots().size() != replacement.meta.maxExecutionSlots)
                pool = new ExecutionSlotPool(this, driver, replacement.meta.maxExecutionSlots);
            if (!keep) modes = new ModeState(replacement.meta.modes, () -> changed(MODE));
            color = replacement.visual.displayColor;
        }
        topologyChanged(false);
        dirty(ALL);
    }
    public void attach(MachineRuntimeScheduler scheduler, WorldStructureIndex index, StructureAccess access) {
        attach(scheduler, index, access, RegistryHolder.GLOBAL);
    }
    public void attach(MachineRuntimeScheduler scheduler, WorldStructureIndex index, StructureAccess access, RegistryHolder holder) {
        if (this.scheduler != null) throw new IllegalStateException("Controller already attached");
        this.scheduler = scheduler;
        this.index = index;
        structure.attach(pos, access);
        updateState();
        scheduler.register(this);
        if (structure.definition != null) index.register(structure);
        registry = holder;
        registry.register(this);
        RegistrySnapshot current = registry.current();
        if (current != null && current.machines.get(machineId()) == structure.definition
                && structure.definition != null && driver.usesBook(current.books.get(machineId()))) {
            driver.onRegistryReloaded(current, ReloadPolicy.MIGRATE_IF_COMPATIBLE);
            generation = current.snapshotVersion;
        } else if (current != null) onRegistryReloaded(current);
    }
    @Override public void onLoad() {
        super.onLoad();
        visualChanged(true);
        if (structure == null || world == null || world.isRemote || scheduler != null) return;
        disabled = world.isBlockPowered(pos);
        attach(ControllerWorld.scheduler(world), StructureEventHook.forWorld(world).index(), new WorldStructureAccess(world));
    }
    public void detach() {
        visualChanged(false);
        if (scheduler == null) return;
        registry.unregister(this);
        pool.unbind();
        index.unregister(structure);
        scheduler.unregister(this);
        structure.detach();
        driver.invalidateInventory();
        scheduler = null;
        index = null;
    }
    @Override public void onChunkUnload() { detach(); super.onChunkUnload(); }
    @Override public void invalidate() { detach(); super.invalidate(); }

    public boolean selectMode(int mode) { return modes.select(mode); }
    public void setColor(int value) {
        if ((value & 0xff000000) != 0) throw new IllegalArgumentException("Invalid RGB");
        if (value != color) {
            color = value;
            dirty(COLOR);
        }
    }

    public void setDisabled(boolean next) {
        if (disabled == next) return;
        disabled = next;
        pool.pause(!canRun());
        updateState();
        changed(STATE | SLOTS);
    }

    private void dirty(int mask) {
        if (mask == 0 || loading) return;
        sync.mark(mask);
        markDirty();
    }

    private void changed(int mask) {
        dirty(mask);
        requestSearch();
    }

    private void hatchChanged() { if (!processing) requestSearch(); }

    public void requestSearch() { if (scheduler != null) scheduler.notifyWakeup(this); }
    @Override public void topologyChanged(boolean broken) {
        if (scheduler == null) return;
        driver.invalidateInventory();
        pool.pause(!canRun());
        if (broken) pool.cancelAll(scheduler);
        else if (structure.structureState() == StructureState.FORMED) pool.rebind(scheduler);
        else pool.unbind();
        scheduler.notifyTopologyChanged(this);
        updateState();
        dirty(STRUCTURE | SLOTS);
        if (!loading) syncVisual();
        driver.structureChanged(structure.structureState() == StructureState.FORMED);
    }

    @Override public void diagnosticChanged() { dirty(DIAGNOSTIC); }
    @Override public ModifierLedger.Factor modifier(FunctionalSlot slot, Object tile) { return driver.modifier(slot, tile); }

    public void slotsChanged() { updateState(); dirty(SLOTS); }

    private void updateState() {
        int delta = metrics.evaluate(structure.structureState(), disabled, pool, hasMachineTickEvent());
        dirty(delta);
        if (!loading && (delta & STATE) != 0 && scheduler != null) syncVisual();
    }

    @Override public boolean needsRecipeSearch() {
        return canRun() && (pool.freeSlot() >= 0 || pool.has(SlotState.OUTPUT_BLOCKED));
    }

    @Override public SearchProposal prepareSearch(long tick) {
        processing = true;
        try { pool.retryOutputs(); }
        finally { processing = false; }
        if (pool.freeSlot() < 0) return null;
        hatches.syncLiveRevisions();
        return pool.prepare(captureVersions(), tick);
    }

    @Override public Callable<CommitProposal> buildAsyncSearch(SearchProposal input) { return driver.search(input); }
    @Override public CommitProposal resolveProposal(CommitProposal proposal) {
        return proposal.versions.registrySnapshotVersion == registrySnapshotVersion() ? driver.resolve(this, proposal) : null;
    }

    @Override public boolean commitProposal(CommitProposal result, long tick) {
        processing = true;
        try { return result.versions.registrySnapshotVersion == registrySnapshotVersion() && canRun()
                && result instanceof RecipeDriver.Start && pool.start((RecipeDriver.Start) result, tick); }
        finally { processing = false; }
    }

    @Override public boolean tickActive(long tick) {
        long start = System.nanoTime();
        if (hasMachineTickEvent()) driver.machineTick(this, tick);
        if (canRun()) {
            processing = true;
            try { pool.tickActiveSlots(tick); }
            finally { processing = false; }
        }
        updateState();
        metrics.recordActive(System.nanoTime() - start);
        return pool.has(SlotState.ACTIVE_TICK);
    }

    @Override public void onTimedSlotComplete(int slot, long tick) {
        if (canRun() && slots().get(slot).timedWait()) pool.completeSlot(slot);
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        if (getKey(getClass()) != null) super.writeToNBT(tag);
        else {
            tag.setInteger("x", pos.getX());
            tag.setInteger("y", pos.getY());
            tag.setInteger("z", pos.getZ());
        }
        if (structure == null) return tag;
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

    @Override public void readFromNBT(NBTTagCompound tag) {
        if (scheduler != null) throw new IllegalStateException("Detach before loading a controller");
        super.readFromNBT(tag);
        if (!tag.hasKey("Machine")) return;
        ResourceLocation id = NamespaceAliases.parse(tag.getString("Machine"));
        EnumFacing direction = EnumFacing.byHorizontalIndex(tag.getInteger("Facing"));
        if (structure == null) {
            BlockController.bind(this, id, direction);
        } else if (!machineId().equals(id) || direction != facing()) throw new IllegalArgumentException("Wrong controller");
        loading = true;
        try {
            color = tag.getInteger("Color") & 0xffffff;
            disabled = tag.getBoolean("Disabled");
            readVisual(tag);
            modes.read(tag);
            structure.read(tag);
            modifiers.read(tag);
            driver.restoreController(tag);
            pool.read(tag);
            driver.restored();
            updateState();
        } finally { loading = false; }
    }
}
