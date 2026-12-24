package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import java.util.Locale;

public final class RuntimeProgressSection implements ITopSectionProvider {
    public int priority() { return 20; }
    @Override public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        int active = 0;
        for (ExecutionSlotPool.Slot slot : tile.slots()) if (slot.active()) active++;
        out.line(tile.state() + "  活跃配方 " + active + "/" + tile.slots().size());
        for (ExecutionSlotPool.Slot slot : tile.slots()) {
            if (!slot.active()) continue;
            long duration = Math.max(1, slot.durationTicks());
            long elapsed = Math.min(duration, Math.max(0, slot.elapsedTicks()));
            out.line(String.format(Locale.ROOT, "%s #%d %s %.1f%%  剩余 %d tick", ctx.client ? "客户端" : "服务端",
                    slot.slotIndex() + 1, slot.recipeId(), 100.0 * elapsed / duration, duration - elapsed));
            out.progress(elapsed, duration);
        }
    }
}
