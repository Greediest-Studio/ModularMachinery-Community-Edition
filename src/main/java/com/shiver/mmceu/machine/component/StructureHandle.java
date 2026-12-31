package com.shiver.mmceu.machine.component;

import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureControllerHost;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.core.block.TileCasing;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.core.registry.ReloadPolicy;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.structure.compiled.CompiledDynamicPattern;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.FunctionalSlotTable;
import com.shiver.mmceu.structure.compiled.StructureVisualUpdates;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.StructureModifierSpec;
import com.shiver.mmceu.structure.validation.WorldStructureIndex;
import java.util.BitSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

public final class StructureHandle implements StructureControllerHost<CompiledStructure> {
    public interface Listener {
        void topologyChanged(boolean broken);

        void diagnosticChanged();

        default void modifiersChanged() {
            topologyChanged(false);
        }

        ModifierLedger.Factor modifier(FunctionalSlot slot, Object tile);
    }

    public final ResourceLocation machineId;
    public MachineDefinition definition;
    public final EnumFacing facing;
    private CompiledStructure compiled;
    private HatchBusIndex hatches;
    private ModifierLedger modifiers;
    private final Listener listener;
    private StructureState state = StructureState.UNFORMED, beforeUnload = StructureState.UNFORMED;
    private StructureDiagnostic diagnostic = new StructureDiagnostic.Builder().build();
    private long version;
    private int[] repeats, directions;
    private BlockPos origin = BlockPos.ORIGIN;
    private StructureAccess world;
    private StructureVisualUpdates visuals;
    private boolean componentsSynced, componentsWorking;
    private final Runnable stopComponents = () -> updateComponents(false);
    private static final int REDSTONE_QUIET_TICKS = 20;
    private static final int REDSTONE_STOP_TICKS = 10;
    private boolean wasDisabled;
    private long debounceUntil;
    private final BitSet activeModifiers = new BitSet();
    private final Set<String> found = new LinkedHashSet<>();
    private final Map<Long, ModifierLedger.Factor> slotFactors = new LinkedHashMap<>();

    public Set<String> foundModifiers() {
        return state == StructureState.FORMED
                ? java.util.Collections.unmodifiableSet(found)
                : java.util.Collections.emptySet();
    }

    private void clearModifiers() {
        activeModifiers.clear();
        found.clear();
        slotFactors.clear();
        modifiers.replaceStructure(java.util.Collections.emptyMap());
    }

    private void publishModifiers() {
        found.clear();
        if (activeModifiers.isEmpty()) {
            modifiers.replaceStructure(slotFactors);
            return;
        }
        Map<Long, ModifierLedger.Factor> factors = new LinkedHashMap<>(slotFactors);
        for (int i = activeModifiers.nextSetBit(0); i >= 0; i = activeModifiers.nextSetBit(i + 1)) {
            StructureModifierSpec spec = compiled.modifier(i);
            if (!spec.name.isEmpty()) {
                found.add(spec.name);
            }
            long key = Long.MIN_VALUE | ((long) i << 32);
            for (ModifierLedger.Factor factor : spec.factors) {
                factors.put(key++, factor);
            }
        }
        modifiers.replaceStructure(factors);
    }

    private boolean checkModifier(int i, boolean available) {
        StructureModifierSpec spec = compiled.modifier(i);
        boolean match = available && spec.activeAt(repeats, directions) && spec.matches(world, origin);
        if (activeModifiers.get(i) == match) {
            return false;
        }
        activeModifiers.set(i, match);
        return true;
    }

    @Override
    public void onModifiersChanged(int[] ids) {
        boolean changed = false;
        for (int i : ids) {
            changed |= checkModifier(i, true);
        }
        if (changed) {
            modifiersChanged();
        }
    }

    @Override
    public void onModifierChunkChanged(int cx, int cz, boolean loaded) {
        if (state != StructureState.FORMED) {
            return;
        }
        boolean changed = false;
        for (int i = 0; i < compiled.modifierCount(); i++) {
            for (BlockPos p : compiled.modifier(i).cells.keySet()) {
                if (((originX() + p.getX()) >> 4) == cx && ((originZ() + p.getZ()) >> 4) == cz) {
                    changed |= checkModifier(i, loaded);
                    break;
                }
            }
        }
        if (changed) {
            modifiersChanged();
        }
    }

    private void modifiersChanged() {
        publishModifiers();
        listener.modifiersChanged();
    }

    @Override
    public void onColorableChanged(int x, int y, int z) {
        updateCasingAt(world, x, y, z, true, definition.visual.displayColor);
    }

    public void syncComponents(ExecutionSlotPool pool, boolean disabled) {
        if (state != StructureState.FORMED || visuals == null || !compiled.hasStatedComponents()) return;
        boolean working = !disabled
                && (pool.has(ExecutionSlotPool.SlotState.ACTIVE_TICK)
                        || pool.has(ExecutionSlotPool.SlotState.TIMED_WAIT));
        long tick = visuals.currentTick();
        if (wasDisabled && !disabled) debounceUntil = tick + REDSTONE_QUIET_TICKS;
        wasDisabled = disabled;
        // The first disable is immediate. A clock keeps renewing the quiet period on
        // each rising edge, so a short pause cannot repeatedly restart the component pass.
        if (!working && componentsSynced && componentsWorking && (!disabled || tick < debounceUntil)) {
            visuals.deferComponentStop(origin, stopComponents, disabled ? REDSTONE_STOP_TICKS : 2);
            return;
        }
        visuals.cancelComponentStop(origin);
        updateComponents(working);
    }

    private void updateComponents(boolean working) {
        if (world == null
                || compiled == null
                || !compiled.hasStatedComponents()
                || (componentsSynced && componentsWorking == working)) {
            return;
        }
        boolean transition = componentsSynced;
        componentsWorking = working;
        componentsSynced = true;
        compiled.updateStatedComponents(visuals, world, origin, repeats, directions, working, transition);
    }

    public StructureHandle(
            MachineDefinition definition,
            EnumFacing facing,
            HatchBusIndex hatches,
            ModifierLedger modifiers,
            Listener listener) {
        this.definition = definition;
        machineId = definition.meta.id;
        this.facing = facing;
        this.hatches = hatches;
        this.modifiers = modifiers;
        this.listener = listener;
        compiled = definition.compiled.get(facing);
        repeats = new int[compiled.dynamicPatternCount()];
        directions = new int[repeats.length];
    }

    public boolean compatible(MachineDefinition next) {
        return definition != null
                && next != null
                && state == StructureState.FORMED
                && definition.meta.maxExecutionSlots == next.meta.maxExecutionSlots
                && definition.meta.coreThreads.equals(next.meta.coreThreads)
                && definition.meta.modes.equals(next.meta.modes)
                && definition.blueprint.sameLayout(next.blueprint);
    }

    public void replaceResources(HatchBusIndex bus, ModifierLedger ledger) {
        hatches = bus;
        modifiers = ledger;
    }

    public void onRegistryReloaded(RegistrySnapshot next, ReloadPolicy policy, WorldStructureIndex index) {
        MachineDefinition replacement = next.machines.get(machineId);
        boolean keep = policy == ReloadPolicy.MIGRATE_IF_COMPATIBLE && compatible(replacement);
        if (index != null) {
            index.unregister(this);
        }
        if (!keep && state != StructureState.UNFORMED) {
            resetVisuals(true);
        } else if (visuals != null) {
            visuals.cancelApplications(origin);
        }
        componentsSynced = false;
        definition = replacement;
        compiled = replacement == null ? null : replacement.compiled.get(facing);
        version++;
        if (!keep) {
            state = beforeUnload = StructureState.UNFORMED;
            repeats = new int[compiled == null ? 0 : compiled.dynamicPatternCount()];
            directions = new int[repeats.length];
            hatches.clear();
            clearModifiers();
            onDiagnosticUpdated(new StructureDiagnostic.Builder().build());
        } else if (replacement != null) {
            initializeSmartInterfaces();
            syncCasingColors(true, replacement.visual.displayColor);
        }
        if (index != null && compiled != null) {
            index.register(this);
        }
    }

    public void attach(BlockPos origin, StructureAccess world) {
        attach(origin, world, StructureVisualUpdates.forAccess(world));
    }

    public void attach(BlockPos origin, StructureAccess world, StructureVisualUpdates visuals) {
        this.visuals = visuals;
        wasDisabled = false;
        debounceUntil = 0;
        this.origin = origin.toImmutable();
        this.world = world;
        state = StructureState.UNFORMED;
    }

    public void detach() {
        if (visuals != null) {
            if (visuals.cancelComponentStop(origin)) updateComponents(false);
            visuals.cancelApplications(origin);
        }
        visuals = null;
        hatches.clear();
        componentsSynced = false;
        world = null;
    }

    public void resetCasingColorsIfFormed() {
        if (state != StructureState.UNFORMED) {
            resetVisuals(state == StructureState.FORMED);
        }
    }

    private void resetVisuals(boolean clearColor) {
        if (visuals == null) return;
        updateComponents(false);
        if (clearColor && MMCEUConfig.current.server.resetCasingColorOnUnform) {
            syncCasingColors(false, TileCasing.UNDYED, true);
        }
        visuals.cancelApplications(origin);
    }

    @Override
    public int originX() {
        return origin.getX();
    }

    @Override
    public int originY() {
        return origin.getY();
    }

    @Override
    public int originZ() {
        return origin.getZ();
    }

    @Override
    public CompiledStructure compiledStructure() {
        return compiled;
    }

    @Override
    public StructureState structureState() {
        return state;
    }

    @Override
    public int[] activeDynamicRepeats() {
        return repeats;
    }

    @Override
    public int activeDynamicDirection(int pattern) {
        return directions[pattern];
    }

    public int[] activeDynamicDirections() {
        return directions;
    }

    public CompiledDynamicPattern activePattern(int i) {
        return compiled.dynamicPattern(i).direction(directions[i]);
    }

    public long version() {
        return version;
    }

    public StructureAccess access() {
        return world;
    }

    public net.minecraft.block.state.IBlockState loadedState(BlockPos pos) {
        if (world == null || !world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
            return null;
        }
        return world.getBlockState(pos.getX(), pos.getY(), pos.getZ());
    }

    public boolean isBoundHatch(TileHatch hatch) {
        return state == StructureState.FORMED
                && hatches.sameHatch(hatch.getPos().toLong(), hatch);
    }

    public StructureDiagnostic diagnostic() {
        return diagnostic;
    }

    private void collect(
            FunctionalSlotTable slots, int x, int y, int z, Map<Long, ModifierLedger.Factor> factors, String suffix) {
        for (int i = 0; i < slots.size(); i++) {
            FunctionalSlot slot = slots.get(i);
            bind(slot, x + slot.rx, y + slot.ry, z + slot.rz, factors, suffix);
        }
    }

    private boolean bind(
            FunctionalSlot slot, int x, int y, int z, Map<Long, ModifierLedger.Factor> factors, String suffix) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            throw new IllegalStateException("Unloaded functional slot");
        }
        long key = new BlockPos(x, y, z).toLong();
        Object tile = world.getTileEntity(x, y, z);
        if (slot.kind == FunctionalSlotKind.HATCH) {
            if (factors == null && hatches.sameHatch(key, tile)) {
                return false;
            }
            hatches.bind(key, slot, tile, suffix);
        }
        if (slot.kind == FunctionalSlotKind.MODIFIER) {
            ModifierLedger.Factor factor = listener.modifier(slot, tile);
            if (factors == null) {
                if (factor == null) {
                    slotFactors.remove(key);
                } else {
                    slotFactors.put(key, factor);
                }
                publishModifiers();
            } else if (factor != null) {
                factors.put(key, factor);
            }
        }
        return true;
    }

    private String suffix(int pattern, int repeat) {
        return "_" + compiled.dynamicPattern(pattern).name + "_"
                + (repeat == repeats[pattern] ? "end" : Integer.toString(repeat));
    }

    private void initializeSmartInterfaces() {
        List<SmartInterfaceBehavior> interfaces = hatches.smartInterfaces();
        MachineBehaviorSpec behavior = definition.behavior;
        List<String> presets = behavior.smartInterfacePresets;
        if (interfaces.isEmpty() || presets.isEmpty()) {
            return;
        }
        World level = hatches.smartInterfaceTiles().get(0).getWorld();
        if (level != null && level.isRemote) {
            return;
        }
        if (level instanceof WorldServer server && !server.isCallingFromMinecraftThread()) {
            throw new IllegalStateException("Server world thread required");
        }
        Set<String> occupied = new HashSet<>();
        for (SmartInterfaceBehavior smart : interfaces) {
            if (behavior.registeredPresets().contains(smart.typeKey())) {
                occupied.add(smart.typeKey());
            }
        }
        int next = 0;
        boolean changed = false;
        for (SmartInterfaceBehavior smart : interfaces) {
            if (occupied.contains(smart.typeKey())) {
                continue;
            }
            while (next < presets.size() && occupied.contains(presets.get(next))) {
                next++;
            }
            String type = next == presets.size() ? presets.get(0) : presets.get(next++);
            MachineBehaviorSpec.SmartInfo info = behavior.smartInfo.get(type);
            smart.set(type, info == null ? 0.0F : info.defaultValue);
            changed = true;
        }
        if (changed) {
            hatches.controlsChanged();
        }
    }

    private void rebuild() {
        hatches.clear();
        slotFactors.clear();
        Map<Long, ModifierLedger.Factor> factors = slotFactors;
        collect(compiled.functionalSlots, originX(), originY(), originZ(), factors, null);
        for (int i = 0; i < repeats.length; i++) {
            CompiledDynamicPattern p = activePattern(i);
            for (int r = 0; r < p.segmentCount(repeats[i]); r++) {
                FunctionalSlotTable slots = p.segment(r, repeats[i]).functionalSlots;
                if (slots.size() == 0) {
                    continue;
                }
                collect(
                        slots,
                        originX() + p.offsetX(r),
                        originY() + p.offsetY(r),
                        originZ() + p.offsetZ(r),
                        factors,
                        suffix(i, r));
            }
        }
        hatches.freeze();
        initializeSmartInterfaces();
        activeModifiers.clear();
        for (int i = 0; i < compiled.modifierCount(); i++) {
            checkModifier(i, true);
        }
        publishModifiers();
    }

    private void syncCasingColors(boolean apply, int rgb) {
        syncCasingColors(apply, rgb, false);
    }

    private void syncCasingColors(boolean apply, int rgb, boolean transition) {
        if (world == null || compiled == null || !compiled.hasColorableCells()) {
            return;
        }
        visuals.submit(
                compiled,
                world,
                origin,
                repeats,
                directions,
                false,
                !apply,
                transition,
                (access, x, y, z) -> updateCasingAt(access, x, y, z, apply, rgb));
    }

    private static void updateCasingAt(StructureAccess world, int x, int y, int z, boolean apply, int rgb) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return;
        }
        Object tile = world.getTileEntity(x, y, z);
        if (tile instanceof TileCasing casing) {
            if (apply) {
                casing.applyMachineColor(rgb);
            } else {
                casing.clearMachineColor();
            }
        } else if (tile instanceof TileHatch hatch && hatch.spec().colorable()) {
            if (apply) {
                hatch.applyMachineColor(rgb);
            } else {
                hatch.clearMachineColor();
            }
        }
    }

    @Override
    public void onStructureFormed(int[] counts) {
        onStructureFormed(counts, new int[counts.length]);
    }

    @Override
    public void onStructureFormed(int[] counts, int[] selected) {
        if (counts.length != compiled.dynamicPatternCount() || selected.length != counts.length) {
            throw new IllegalArgumentException("Repeat count");
        }
        for (int i = 0; i < counts.length; i++) {
            compiled.dynamicPattern(i).direction(selected[i]).checkRepeats(counts[i]);
        }
        boolean wasFormed = state == StructureState.FORMED;
        if (wasFormed
                && (!java.util.Arrays.equals(repeats, counts) || !java.util.Arrays.equals(directions, selected))) {
            resetVisuals(true);
        }
        directions = selected.clone();
        componentsSynced = false;
        repeats = counts.clone();
        version++;
        state = StructureState.FORMED;
        rebuild();
        if (definition != null) {
            syncCasingColors(true, definition.visual.displayColor, !wasFormed);
        }
        listener.topologyChanged(false);
    }

    @Override
    public void onStructureBroken(StructureDiagnostic faults) {
        boolean wasFormed = state == StructureState.FORMED;
        if (wasFormed) {
            resetVisuals(true);
        }
        version++;
        state = StructureState.UNFORMED;
        repeats = new int[compiled.dynamicPatternCount()];
        directions = new int[repeats.length];
        hatches.clear();
        clearModifiers();
        onDiagnosticUpdated(faults);
        listener.topologyChanged(true);
    }

    @Override
    public void onFunctionalSlotChanged(FunctionalSlot slot, int x, int y, int z) {
        rebind(slot, x, y, z, null);
    }

    @Override
    public void onDynamicSlotChanged(FunctionalSlot slot, int x, int y, int z, int pattern, int repeat) {
        rebind(slot, x, y, z, suffix(pattern, repeat));
    }

    private void rebind(FunctionalSlot slot, int x, int y, int z, String suffix) {
        int[] ids = compiled.modifiersAt(x - originX(), y - originY(), z - originZ());
        if (!bind(slot, x, y, z, null, suffix)) {
            if (ids != null) {
                onModifiersChanged(ids);
            }
            return;
        }
        version++;
        if (slot.kind == FunctionalSlotKind.HATCH) {
            hatches.freeze();
            initializeSmartInterfaces();
        }
        if (ids != null) {
            boolean changed = false;
            for (int id : ids) {
                changed |= checkModifier(id, true);
            }
            if (changed) {
                publishModifiers();
            }
        }
        listener.topologyChanged(false);
    }

    @Override
    public void onPartialUnloaded() {
        if (state == StructureState.PARTIAL_UNLOADED) {
            return;
        }
        if (state == StructureState.FORMED) {
            resetVisuals(false);
        }
        beforeUnload = state;
        state = StructureState.PARTIAL_UNLOADED;
        version++;
        hatches.clear();
        listener.topologyChanged(false);
    }

    @Override
    public void onChunksRestored() {
        if (state != StructureState.PARTIAL_UNLOADED) {
            return;
        }
        componentsSynced = false;
        state = beforeUnload;
        version++;
        if (state == StructureState.FORMED) {
            rebuild();
            syncCasingColors(true, definition.visual.displayColor);
        }
        listener.topologyChanged(false);
    }

    @Override
    public void onDiagnosticUpdated(StructureDiagnostic faults) {
        if (diagnostic.equals(faults)) {
            return;
        }
        diagnostic = faults;
        listener.diagnosticChanged();
    }

    public void write(NBTTagCompound tag) {
        tag.setLong("StructureVersion", version);
        tag.setString("Formation", state.name());
        tag.setString("BeforeUnload", beforeUnload.name());
        tag.setIntArray("Repeats", repeats.clone());
        tag.setIntArray("DynamicDirections", directions.clone());
        tag.setInteger("Faults", diagnostic.totalFaults);
        int i = 0;
        for (StructureDiagnostic.Fault fault : diagnostic.faults) {
            NBTTagCompound data = new NBTTagCompound();
            data.setLong("Pos", new BlockPos(fault.x, fault.y, fault.z).toLong());
            data.setString("Kind", fault.kind.name());
            data.setString("Expected", fault.expectedSummary);
            tag.setTag("Fault" + i++, data);
        }
    }

    public void read(NBTTagCompound tag) {
        version = Math.max(version, tag.getLong("StructureVersion"));
        state = StructureState.valueOf(tag.getString("Formation"));
        beforeUnload = StructureState.valueOf(tag.getString("BeforeUnload"));
        repeats = tag.getIntArray("Repeats").clone();
        directions = tag.getIntArray("DynamicDirections").clone();
        if (directions.length != repeats.length) {
            directions = new int[repeats.length];
        }
        for (int i = 0; i < directions.length; i++) {
            if (compiled == null
                    || i >= compiled.dynamicPatternCount()
                    || directions[i] < 0
                    || directions[i] >= compiled.dynamicPattern(i).directionCount()) {
                directions[i] = 0;
            }
        }
        int count = tag.getInteger("Faults");
        java.util.List<StructureDiagnostic.Fault> faults = new java.util.ArrayList<>();
        for (int i = 0; i < Math.min(count, StructureDiagnostic.LIMIT); i++) {
            NBTTagCompound data = tag.getCompoundTag("Fault" + i);
            BlockPos pos = BlockPos.fromLong(data.getLong("Pos"));
            faults.add(new StructureDiagnostic.Fault(
                    pos.getX(),
                    pos.getY(),
                    pos.getZ(),
                    StructureDiagnostic.FaultKind.valueOf(data.getString("Kind")),
                    data.getString("Expected")));
        }
        diagnostic = new StructureDiagnostic(count, faults);
    }
}
