package com.shiver.mmceu.compat.top.section;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.compat.top.ITopSectionProvider;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopLang;
import com.shiver.mmceu.compat.top.TopLineSink;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.SlotState;
import com.shiver.mmceu.recipe.DiagnosticText;
import com.shiver.mmceu.recipe.RecipeDiagnosticProbe;
import java.util.Locale;

public final class RuntimeProgressSection implements ITopSectionProvider {
    public int priority() {
        return 20;
    }

    static boolean factory(TileController tile, TopContext ctx) {
        return ctx.factory || tile.slots().size() > 1 || tile.structure().definition.meta.factoryOnly;
    }

    @Override
    public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        TopLineSink box = out.box();
        boolean running = false;
        boolean blocked = tile.state() == MachineState.OUTPUT_BLOCKED;
        for (Slot slot : tile.slots()) {
            running |= slot.active();
            blocked |= slot.state() == SlotState.OUTPUT_BLOCKED;
        }
        String state;
        String hatchFailure = tile.hatchFailure();
        if (tile.state() == MachineState.REDSTONE_DISABLED) {
            state = "§c" + loc("gui.controller.status.redstone_stopped");
        } else if (hatchFailure != null) {
            state = "§c" + loc(hatchFailure);
            blocked = true;
        } else if (blocked) {
            state = "§c" + loc("top.mmceu.state.output_blocked");
        } else if (running) {
            state = "§a" + loc("top.machine.working");
        } else {
            state = idle(tile);
        }
        box.line(state);
        if (running && !factory(tile, ctx)) {
            progress(tile.slots().get(0), ctx, box, blocked || tile.state() == MachineState.REDSTONE_DISABLED);
        }
    }

    private static String idle(TileController tile) {
        var reason = RecipeDiagnosticProbe.request(tile);
        if (reason.key.isEmpty()) {
            return "§c" + loc("gui.controller.status.no_recipe");
        }
        String detail = DiagnosticText.resolve(reason.detail, TopLang::loc);
        return "§c" + loc(reason.key) + (detail.isEmpty() ? "" : " · " + detail);
    }

    static void progress(Slot slot, TopContext ctx, TopLineSink out, boolean failed) {
        long duration = Math.max(1, slot.durationTicks());
        long elapsed = Math.min(duration, Math.max(0, slot.elapsedTicks()));
        String text;
        if (ctx.sneaking) {
            text = String.format(Locale.ROOT, "%.1f s / %.1f s", elapsed / 20.0, duration / 20.0);
        } else {
            boolean precise = MMCEUConfig.current.top.showRecipeProgressBarDecimalPoints && duration >= 1200;
            text = String.format(Locale.ROOT, precise ? "%.2f%%" : "%.0f%%", 100.0 * elapsed / duration);
        }
        out.progress(elapsed, duration, text, failed);
    }
}
