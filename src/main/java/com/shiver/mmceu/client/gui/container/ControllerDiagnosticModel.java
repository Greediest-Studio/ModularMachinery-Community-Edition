package com.shiver.mmceu.client.gui.container;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.DiagnosticText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

public final class ControllerDiagnosticModel {
    @FunctionalInterface
    public interface Translator {
        String format(String key, Object... args);
    }

    public interface Projection {
        void highlight(
                BlockPos controller, ResourceLocation machine, EnumFacing facing, StructureDiagnostic diagnostic);
    }

    public static final class ModifierEntry {
        public final ModifierLedger.Layer layer;
        public final long sourceKey;
        public final int ordinal;
        public final double input, output, duration, tickEnergy;

        public ModifierEntry(
                ModifierLedger.Layer layer,
                long sourceKey,
                int ordinal,
                double input,
                double output,
                double duration,
                double tickEnergy) {
            this.layer = Objects.requireNonNull(layer);
            this.sourceKey = sourceKey;
            this.ordinal = ordinal;
            this.input = input;
            this.output = output;
            this.duration = duration;
            this.tickEnergy = tickEnergy;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof ModifierEntry)) {
                return false;
            }
            ModifierEntry that = (ModifierEntry) other;
            return layer == that.layer
                    && sourceKey == that.sourceKey
                    && ordinal == that.ordinal
                    && Double.compare(input, that.input) == 0
                    && Double.compare(output, that.output) == 0
                    && Double.compare(duration, that.duration) == 0
                    && Double.compare(tickEnergy, that.tickEnergy) == 0;
        }

        @Override
        public int hashCode() {
            return Objects.hash(layer, sourceKey, ordinal, input, output, duration, tickEnergy);
        }
    }

    public static final class SlotEntry {
        public final int slotIndex;
        public final String threadName;
        public final ExecutionSlotPool.SlotState state;
        public final boolean active;
        public final int parallelism;
        public final long elapsedTicks;
        public final long durationTicks;

        @Nullable
        public final ResourceLocation recipeId;

        public SlotEntry(
                int slotIndex,
                ExecutionSlotPool.SlotState state,
                boolean active,
                int parallelism,
                long elapsedTicks,
                long durationTicks,
                @Nullable ResourceLocation recipeId,
                String threadName) {
            this.threadName = Objects.requireNonNull(threadName);
            this.slotIndex = slotIndex;
            this.state = Objects.requireNonNull(state);
            this.active = active;
            this.parallelism = parallelism;
            this.elapsedTicks = elapsedTicks;
            this.durationTicks = durationTicks;
            this.recipeId = recipeId;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof SlotEntry)) {
                return false;
            }
            SlotEntry that = (SlotEntry) other;
            return slotIndex == that.slotIndex
                    && threadName.equals(that.threadName)
                    && state == that.state
                    && active == that.active
                    && parallelism == that.parallelism
                    && elapsedTicks == that.elapsedTicks
                    && durationTicks == that.durationTicks
                    && Objects.equals(recipeId, that.recipeId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    slotIndex, threadName, state, active, parallelism, elapsedTicks, durationTicks, recipeId);
        }
    }

    public final BlockPos origin;
    public final ResourceLocation machine;
    public final EnumFacing facing;
    public final MachineState state;
    public final BlockingReason reason;
    public final double avgMicros, p95Micros, p99Micros;
    public final int mode, maxParallelism, ordinarySlots;
    public final String recipeFailure, failureDetail;
    public final List<String> selectedModes;
    public final List<ModifierEntry> modifierEntries;
    public final List<SlotEntry> slotEntries;
    public final StructureDiagnostic diagnostic;

    ControllerDiagnosticModel(
            BlockPos origin,
            ResourceLocation machine,
            EnumFacing facing,
            MachineState state,
            BlockingReason reason,
            double avg,
            double p95,
            double p99,
            int mode,
            int maxParallelism,
            int ordinarySlots,
            String recipeFailure,
            String failureDetail,
            List<String> selectedModes,
            List<ModifierEntry> modifierEntries,
            List<SlotEntry> slotEntries,
            StructureDiagnostic diagnostic) {
        this.origin = origin;
        this.machine = machine;
        this.facing = facing;
        this.state = state;
        this.reason = reason;
        this.avgMicros = avg;
        this.p95Micros = p95;
        this.p99Micros = p99;
        this.mode = mode;
        this.maxParallelism = maxParallelism;
        this.ordinarySlots = ordinarySlots;
        this.recipeFailure = recipeFailure;
        this.failureDetail = failureDetail;
        this.selectedModes = Collections.unmodifiableList(new ArrayList<>(selectedModes));
        this.modifierEntries = Collections.unmodifiableList(new ArrayList<>(modifierEntries));
        this.slotEntries = Collections.unmodifiableList(new ArrayList<>(slotEntries));
        this.diagnostic = diagnostic;
    }

    public static ControllerDiagnosticModel capture(TileController tile) {
        RollingMicrosWindow.Snapshot timing = tile.metrics().timings();
        List<ModifierEntry> modifiers = new ArrayList<>();
        for (ModifierLedger.Layer layer : ModifierLedger.Layer.values()) {
            tile.modifiers()
                    .sources(layer)
                    .forEach((key, f) -> modifiers.add(
                            new ModifierEntry(layer, key, f.ordinal, f.input, f.output, f.duration, f.tickEnergy)));
        }
        List<SlotEntry> slots = new ArrayList<>();
        for (int i = tile.nextVisibleSlot(0); i >= 0; i = tile.nextVisibleSlot(i + 1)) {
            ExecutionSlotPool.Slot slot = tile.slots().get(i);
            slots.add(new SlotEntry(
                    slot.slotIndex(),
                    slot.state(),
                    slot.active(),
                    slot.active() ? slot.parallelism() : 0,
                    slot.active() ? slot.elapsedTicks() : 0L,
                    slot.active() ? slot.durationTicks() : 0L,
                    slot.active() ? slot.recipeId() : null,
                    slot.threadName()));
        }
        List<String> selected = new ArrayList<>();
        for (int group = 0; group < tile.modes().groupCount(); group++) {
            selected.add(tile.modes().current(group).id);
        }
        var probe = com.shiver.mmceu.recipe.RecipeDiagnosticProbe.request(tile);
        String failure = tile.driver() instanceof com.shiver.mmceu.recipe.CompiledRecipeDriver
                ? probe.key
                : tile.metrics().recipeFailure();
        return new ControllerDiagnosticModel(
                tile.getPos(),
                tile.machineId(),
                tile.facing(),
                tile.state(),
                tile.metrics().reason(),
                timing.avgMicros,
                timing.p95Micros,
                timing.p99Micros,
                tile.mode(),
                tile.hatches().effectiveParallelLimit(tile.structure().definition.behavior),
                tile.ordinaryExecutionSlots(),
                failure == null ? "" : failure,
                probe.detail,
                selected,
                modifiers,
                slots,
                tile.structure().diagnostic());
    }

    public static String bottleneckKey(BlockingReason reason) {
        if (reason == null) {
            return "gui.diagnostic.bottleneck.none";
        }
        switch (reason) {
            case MISSING_INPUT:
                return "gui.diagnostic.bottleneck.missing_input";
            case OUTPUT_FULL:
                return "gui.diagnostic.bottleneck.output_full";
            case ENERGY_INSUFFICIENT:
                return "gui.diagnostic.bottleneck.energy_insufficient";
            case PARALLEL_CAPPED:
                return "gui.diagnostic.bottleneck.parallel_capped";
            case CHUNK_UNLOADED:
                return "gui.diagnostic.bottleneck.chunk_unloaded";
            case REDSTONE_DISABLED:
                return "gui.diagnostic.bottleneck.redstone_disabled";
            case UNFORMED:
                return "gui.diagnostic.bottleneck.unformed";
            default:
                return "gui.diagnostic.bottleneck.none";
        }
    }

    public static String stateKey(MachineState state) {
        if (state == null) {
            return "gui.controller.status.missing_structure";
        }
        switch (state) {
            case REDSTONE_DISABLED:
                return "gui.controller.status.redstone_stopped";
            case UNFORMED:
                return "gui.controller.status.missing_structure";
            case PARTIAL_UNLOADED:
                return "gui.controller.status.chunk_unloaded";
            case SLEEP:
                return "gui.controller.status.no_recipe";
            case TIMED_WAIT:
            case ACTIVE_TICK:
                return "gui.controller.status.crafting";
            case OUTPUT_BLOCKED:
                return "gui.diagnostic.state.output_blocked";
            default:
                return "gui.controller.status.idle";
        }
    }

    public static String slotStateKey(ExecutionSlotPool.SlotState state) {
        if (state == null) {
            return "gui.controller.status.idle";
        }
        switch (state) {
            case IDLE:
                return "gui.controller.status.idle";
            case TIMED_WAIT:
            case ACTIVE_TICK:
                return "gui.controller.status.crafting";
            case OUTPUT_BLOCKED:
                return "gui.diagnostic.state.output_blocked";
            default:
                return "gui.controller.status.idle";
        }
    }

    public static String modifierLayerKey(ModifierLedger.Layer layer) {
        switch (layer) {
            case STRUCTURE:
                return "gui.diagnostic.layer.structure";
            case UPGRADE:
                return "gui.diagnostic.layer.upgrade";
            case SCRIPT:
                return "gui.diagnostic.layer.script";
            case OVERCLOCK:
                return "gui.diagnostic.layer.overclock";
            default:
                return "gui.diagnostic.layer.structure";
        }
    }

    public static String faultKindKey(StructureDiagnostic.FaultKind kind) {
        return "mmce.world_preview.fault." + kind.name();
    }

    public String bottleneckKey() {
        return !recipeFailure.isEmpty() ? recipeFailure : bottleneckKey(reason);
    }

    public String bottleneck(Translator tr) {
        String reason = DiagnosticText.resolve(bottleneckKey(), tr::format);
        return failureDetail.isEmpty() ? reason : reason + " · " + DiagnosticText.resolve(failureDetail, tr::format);
    }

    public boolean canHighlight() {
        return state == MachineState.UNFORMED || diagnostic.totalFaults > 0;
    }

    public boolean highlight(Projection target) {
        if (!canHighlight()) {
            return false;
        }
        target.highlight(origin, machine, facing, diagnostic);
        return true;
    }

    public List<String> rows(int tab, Translator tr) {
        List<String> lines = new ArrayList<>();
        if (tab == 0) {
            lines.add(machine.toString());
            lines.add(tr.format("gui.diagnostic.row.state", tr.format(stateKey(state))));
            if (selectedModes.isEmpty()) {
                lines.add(tr.format("gui.diagnostic.row.mode", mode));
            } else {
                lines.addAll(selectedModes);
            }
            lines.add(tr.format(
                    "gui.diagnostic.row.timing",
                    String.format(Locale.ROOT, "%.2f", avgMicros),
                    String.format(Locale.ROOT, "%.2f", p95Micros),
                    String.format(Locale.ROOT, "%.2f", p99Micros)));
            lines.add(tr.format("gui.diagnostic.row.bottleneck", bottleneck(tr)));
            lines.add(tr.format("gui.diagnostic.row.faults", diagnostic.totalFaults));
        } else if (tab == 1) {
            lines.add(tr.format("gui.diagnostic.row.faults", diagnostic.totalFaults));
            for (StructureDiagnostic.Fault fault : diagnostic.faults) {
                lines.add(tr.format(
                        "gui.diagnostic.row.fault_entry",
                        fault.x,
                        fault.y,
                        fault.z,
                        tr.format(faultKindKey(fault.kind)),
                        fault.expectedSummary));
            }
            lines.add(tr.format("gui.diagnostic.row.modifiers", modifierEntries.size()));
            for (ModifierEntry entry : modifierEntries) {
                if (entry.layer == ModifierLedger.Layer.OVERCLOCK) {
                    BlockPos source = BlockPos.fromLong(entry.sourceKey);
                    lines.add(tr.format(
                            "gui.diagnostic.modifier.overclock",
                            tr.format(modifierLayerKey(entry.layer)),
                            source.getX(),
                            source.getY(),
                            source.getZ(),
                            entry.duration,
                            entry.tickEnergy));
                    continue;
                }
                lines.add(tr.format(
                        "gui.diagnostic.modifier.entry",
                        tr.format(modifierLayerKey(entry.layer)),
                        entry.sourceKey,
                        entry.ordinal,
                        entry.input,
                        entry.output,
                        entry.duration));
            }
        } else {
            lines.add(tr.format("gui.diagnostic.row.bottleneck", bottleneck(tr)));
            for (SlotEntry slot : slotEntries) {
                String stateText = tr.format(slotStateKey(slot.state));
                lines.add(
                        slot.active
                                ? tr.format(
                                        "gui.diagnostic.slot.active",
                                        slot.slotIndex + 1,
                                        stateText,
                                        slot.parallelism,
                                        slot.elapsedTicks,
                                        slot.durationTicks,
                                        slot.recipeId == null ? "" : slot.recipeId.toString())
                                : tr.format("gui.diagnostic.slot.idle", slot.slotIndex + 1, stateText));
            }
        }
        return lines;
    }
}
