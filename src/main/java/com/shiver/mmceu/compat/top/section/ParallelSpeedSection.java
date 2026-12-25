package com.shiver.mmceu.compat.top.section;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.compat.top.ITopSectionProvider;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopLineSink;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.SlotState;

public final class ParallelSpeedSection implements ITopSectionProvider {
    private static final int MAX_THREADS = 6;

    public int priority() {
        return 30;
    }

    @Override
    public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        long current = 0;
        int ordinary = 0, active = 0;
        for (Slot slot : tile.slots()) {
            if (slot.active()) {
                current += slot.parallelism();
            }
            if (slot.threadName().isEmpty()) {
                ordinary++;
                if (slot.active()) {
                    active++;
                }
            }
        }
        boolean factory = RuntimeProgressSection.factory(tile, ctx);
        boolean equalized = tile.hatches().hasParallelEqualizer();
        if (!factory && current <= 1 && !equalized) {
            return;
        }
        TopLineSink summary = out.box();
        if (factory) {
            summary.line("§a" + active + "§b " + loc("top.factory.thread.running") + "§r / §e" + ordinary + "§6 "
                    + loc("top.factory.thread.max"));
        }
        String hint = "[" + loc("top.mmceu.parallel_equalizer") + "]";
        if (current > 1) {
            int limit = tile.hatches().effectiveParallelLimit(tile.structure().definition.behavior);
            parallel(summary, current, limit, equalized ? " " + hint : "");
        } else if (equalized) {
            summary.line("§b" + hint);
        }
        if (factory) {
            threads(tile, ctx, out);
        }
    }

    static void parallel(TopLineSink out, long current, int max, String hint) {
        out.line("§b" + loc("top.parallelism") + "§a" + current + hint);
        out.line("§6" + loc("top.max_parallelism") + "§e" + max);
    }

    private static void threads(TileController tile, TopContext ctx, TopLineSink out) {
        TopLineSink threads = null;
        int shown = 0;
        for (Slot slot : tile.slots()) {
            boolean core = !slot.threadName().isEmpty();
            if (!core && !slot.active()) {
                continue;
            }
            if (threads == null) {
                threads = out.box();
            }
            TopLineSink box = threads.box();
            String name = core ? "§9" + loc(slot.threadName()) : "§b" + loc("top.factory.thread") + slot.slotIndex();
            boolean disabled = tile.state() == MachineState.REDSTONE_DISABLED;
            boolean blocked = slot.state() == SlotState.OUTPUT_BLOCKED;
            String status = disabled
                    ? "§c" + loc("gui.controller.status.redstone_stopped")
                    : blocked
                            ? "§c" + loc("top.mmceu.state.output_blocked")
                            : slot.active()
                                    ? "§a" + loc("top.machine.working")
                                    : "§c" + loc("gui.controller.status.no_recipe");
            box.line(name + ": " + status);
            if (slot.active()) {
                RuntimeProgressSection.progress(slot, ctx, box, disabled || blocked);
            }
            if (++shown == MAX_THREADS) {
                break;
            }
        }
    }
}
