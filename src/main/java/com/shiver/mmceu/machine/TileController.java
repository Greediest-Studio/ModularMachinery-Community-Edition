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
    private boolean disabled, processing, loading;

    public TileController() {}

    public TileController(
            MachineDefinition definition, EnumFacing facing, ResourceTypeRegistry types, RecipeDriver driver) {
        controllerKind(definition.meta.factoryOnly || definition.meta.maxExecutionSlots > 1);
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
        return isFactoryMachine()
                ? Math.addExact(definition.meta.maxExecutionSlots, definition.meta.coreThreads.size())
                : 1;
    }

    void bind(MachineDefinition definition, EnumFacing facing, ResourceTypeRegistry types, RecipeDriver driver) {
        this.driver = driver;
        color = definition.visual.displayColor;
        modes = modesFor(definition);
        hatches = new HatchBusIndex(types, this::hatchChanged, () -> driver.controlsChanged(this));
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

    void unbindBlueprint() {
        if (structure != null) {
            structure.resetCasingColorsIfFormed();
        }
        clearPendingNbt();
        clearPendingListener(this, registry);
        detachMachine();
        automatic = false;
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

    void rebindBlueprint(ResourceLocation target, EnumFacing dir) {
        changeBinding(target, dir);
    }

    void readPower() {
        disabled = world.getStrongPower(pos) > 0;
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

    public void setExtraThreadCount(int extra) {
        if (pool != null && isFactoryMachine()) {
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
        if (automatic && (!keep || !replacement.meta.acceptsGeneric(factoryController()))) {
            changeBinding(null, facing());
            return;
        }
        if (resize) {
            hatches.clear();
            hatches = new HatchBusIndex(types, this::hatchChanged, () -> driver.controlsChanged(this));
            modifiers = new ModifierLedger(types.size(), () -> changed(MODIFIERS));
            structure.replaceResources(hatches, modifiers);
        }
        rememberModes();
        structure.onRegistryReloaded(next, keep ? requested : ReloadPolicy.SAFE_CANCEL, index);
        if (replacement != null) {
            if (!keep || pool.baseCapacity() != capacity(replacement)) {
                pool = new ExecutionSlotPool(this, driver, capacity(replacement));
            }
            if (!keep) {
                modes = modesFor(replacement);
            }
            color = replacement.visual.displayColor;
        }
        topologyChanged(false);
        dirty(ALL);
    }

    void attachMachine(StructureAccess access, int[] repeats, int[] directions) {
        structure.attach(pos, access);
        updateState();
        scheduler.register(this);
        if (repeats == null && structure.definition != null) {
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
        if (repeats != null) {
            index.registerValidated(structure, repeats, directions);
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
        pool.pause(!canRun());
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

    void blueprintChanged() {
        if (structure == null || structure.definition == null || !structure.definition.meta.requiresBlueprint) return;
        if (!structure.canFormStructure() && structure.structureState() == StructureState.FORMED) {
            structure.onStructureBroken(structure.diagnostic());
        }
        if (world != null && !world.isRemote && index != null) {
            com.shiver.mmceu.structure.validation.StructureEventHook.forWorld(world)
                    .validator()
                    .requestRefresh(structure, true);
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
        if (scheduler == null) {
            return;
        }
        driver.invalidateInventory();
        pool.pause(!canRun());
        if (broken) {
            pool.cancelAll(scheduler);
        } else if (structure.structureState() == StructureState.FORMED) {
            pool.rebind(scheduler);
        } else {
            pool.unbind();
        }
        scheduler.notifyTopologyChanged(this);
        updateState();
        structure.syncComponents(pool, disabled);
        dirty(STRUCTURE | SLOTS);
        if (!loading) {
            syncVisual();
        }
        driver.structureChanged(structure.structureState() == StructureState.FORMED);
        if (broken && automatic) {
            StructureHandle previous = structure;
            changeBinding(null, facing());
            // Unbinding replaces the registration with a generic probe at this position.
            index.autoForm.rememberFailure(this, previous.compiledStructure(), previous.diagnostic());
        }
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

    public void slotsChanged() {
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
        if (canRun() && slots().get(slot).timedWait()) {
            pool.completeSlot(slot);
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        writeBaseNbt(tag);
        rememberModes();
        tag.setTag("MachineModes", modeMemory.copy());
        tag.setBoolean("FactoryController", isFactoryMachine());
        if (structure == null) {
            writePendingNbt(tag);
            return tag;
        }
        if (automatic) {
            tag.setBoolean("AutoForm", true);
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
        if (structure == null && tag.hasKey("FactoryController")) controllerKind(tag.getBoolean("FactoryController"));
        clearPendingNbt();
        automatic = tag.getBoolean("AutoForm") && getBlueprintStack().isEmpty();
        if (!tag.hasKey("Machine")) {
            return;
        }
        if (automatic) {
            storePendingNbt(tag);
            return;
        }
        ResourceLocation id = NamespaceAliases.parse(tag.getString("Machine"));
        EnumFacing direction = EnumFacing.byHorizontalIndex(tag.getInteger("Facing"));
        if (structure == null) {
            // Saves predating the controller kind must wait for the actual block in onLoad.
            if (!tag.hasKey("FactoryController") || !BlockController.bind(this, id, direction)) {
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
        restoreBoundState(tag);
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
            driver.restoreController(tag);
            pool.read(tag);
            driver.restored();
            updateState();
        } finally {
            loading = false;
        }
    }
}
