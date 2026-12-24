package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.machine.component.ModifierLedger;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** A point-in-time copy. Never keep a live tile, its scheduler or its modifier ledger on the screen. */
public final class ControllerDiagnosticModel {
    public interface Projection {
        void highlight(BlockPos controller, ResourceLocation machine, EnumFacing facing, StructureDiagnostic diagnostic);
    }

    public final BlockPos origin;
    public final ResourceLocation machine;
    public final EnumFacing facing;
    public final MachineState state;
    public final BlockingReason reason;
    public final double avgMicros, p95Micros, p99Micros;
    public final int mode;
    public final List<String> modifiers, slots;
    public final StructureDiagnostic diagnostic;

    ControllerDiagnosticModel(BlockPos origin, ResourceLocation machine, EnumFacing facing, MachineState state,
                              BlockingReason reason, double avg, double p95, double p99, int mode,
                              List<String> modifiers, List<String> slots, StructureDiagnostic diagnostic) {
        this.origin = origin;
        this.machine = machine;
        this.facing = facing;
        this.state = state;
        this.reason = reason;
        this.avgMicros = avg;
        this.p95Micros = p95;
        this.p99Micros = p99;
        this.mode = mode;
        this.modifiers = Collections.unmodifiableList(modifiers);
        this.slots = Collections.unmodifiableList(slots);
        this.diagnostic = diagnostic;
    }

    public static ControllerDiagnosticModel capture(TileController tile) {
        RollingMicrosWindow.Snapshot timing = tile.metrics().timings();
        List<String> modifiers = new ArrayList<>(), slots = new ArrayList<>();
        for (ModifierLedger.Layer layer : ModifierLedger.Layer.values()) {
            tile.modifiers().sources(layer).forEach((key, f) -> modifiers.add(layer + " #" + key
                    + " [" + f.ordinal + "] 输入×" + f.input + " 输出×" + f.output + " 时间×" + f.duration));
        }
        for (ExecutionSlotPool.Slot slot : tile.slots()) {
            slots.add("#" + (slot.slotIndex() + 1) + " " + slot.state() + (slot.active()
                    ? " ×" + slot.parallelism() + "  " + slot.elapsedTicks() + "/" + slot.durationTicks()
                    + "t  " + slot.recipeId() : ""));
        }
        return new ControllerDiagnosticModel(tile.getPos(), tile.machineId(), tile.facing(), tile.state(),
                tile.metrics().reason(), timing.avgMicros, timing.p95Micros, timing.p99Micros, tile.mode(),
                modifiers, slots, tile.structure().diagnostic());
    }

    public String bottleneck() {
        switch (reason) {
            case MISSING_INPUT: return "输入不足";
            case OUTPUT_FULL: return "输出空间不足";
            case ENERGY_INSUFFICIENT: return "能量不足";
            case PARALLEL_CAPPED: return "达到并行上限";
            case CHUNK_UNLOADED: return "区块未加载";
            case REDSTONE_DISABLED: return "红石控制已禁用";
            case UNFORMED: return "结构未成型";
            default: return "无";
        }
    }

    public boolean canHighlight() { return state == MachineState.UNFORMED || diagnostic.totalFaults > 0; }

    public boolean highlight(Projection target) {
        if (!canHighlight()) return false;
        target.highlight(origin, machine, facing, diagnostic);
        return true;
    }

    public List<String> rows(int tab) {
        List<String> lines = new ArrayList<>();
        if (tab == 0) {
            lines.add(machine.toString());
            lines.add("状态   " + state);
            lines.add("模式   " + mode);
            lines.add(String.format(Locale.ROOT, "Avg %.2f   P95 %.2f   P99 %.2f µs", avgMicros, p95Micros, p99Micros));
            lines.add("并行限制   " + bottleneck());
            lines.add("故障格   " + diagnostic.totalFaults);
        } else if (tab == 1) {
            lines.add("故障格   " + diagnostic.totalFaults);
            for (StructureDiagnostic.Fault fault : diagnostic.faults) {
                lines.add(fault.x + ", " + fault.y + ", " + fault.z + "  " + fault.kind + "  " + fault.expectedSummary);
            }
            lines.add("生效修饰器   " + modifiers.size());
            lines.addAll(modifiers);
        } else {
            lines.add("并行限制   " + bottleneck());
            lines.addAll(slots);
        }
        return lines;
    }
}
