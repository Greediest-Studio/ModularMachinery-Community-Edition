package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;

import java.util.Locale;

import static com.shiver.mmceu.compat.top.TopLang.loc;

public final class RuntimeProgressSection implements ITopSectionProvider {
    public int priority() { return 20; }
    @Override public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        int active = 0;
        for (ExecutionSlotPool.Slot slot : tile.slots()) if (slot.active()) active++;
        out.line(loc(TopLang.machineStateKey(tile.state())) + "  " + loc("top.mmceu.active_recipes") + " " + active + "/" + tile.slots().size());
        if (active == 0 && !ctx.client) {
            var reason = com.shiver.mmceu.recipe.RecipeDiagnosticProbe.request(tile);
            if (!reason.key.isEmpty()) {
                String detail = reason.detail;
                if (detail.startsWith("mmceu.") || detail.startsWith("craftcheck.") || detail.equals("script.cancelled"))
                    detail = loc(detail);
                out.line(loc(reason.key) + (detail.isEmpty() ? "" : " · " + detail));
            }
        }
        for (ExecutionSlotPool.Slot slot : tile.slots()) {
            if (!slot.active()) continue;
            long duration = Math.max(1, slot.durationTicks());
            long elapsed = Math.min(duration, Math.max(0, slot.elapsedTicks()));
            out.line(String.format(Locale.ROOT, "%s #%d %s %.1f%%  %s %d %s",
                    loc(ctx.client ? "top.mmceu.side.client" : "top.mmceu.side.server"),
                    slot.slotIndex() + 1, slot.recipeId(), 100.0 * elapsed / duration,
                    loc("top.mmceu.remaining"), duration - elapsed, loc("top.mmceu.ticks")));
            out.progress(elapsed, duration);
            for (var stack : slot.dynamicOutputs()) out.item(stack);
        }
    }
}
