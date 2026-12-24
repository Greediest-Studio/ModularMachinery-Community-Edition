package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import java.util.Locale;

public final class ParallelSpeedSection implements ITopSectionProvider {
    public int priority() { return 30; }
    @Override public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        long current = 0;
        for (ExecutionSlotPool.Slot slot : tile.slots()) if (slot.active()) current += slot.parallelism();
        int limit = tile.structure().definition == null ? 0 : tile.structure().definition.behavior.defaultParallelLimit;
        double duration = tile.modifiers().resolved().duration;
        out.line(String.format(Locale.ROOT, "并行 %d/%d  速度 ×%.2f  %s", current, limit,
                duration > 0 ? 1 / duration : 0, tile.metrics().reason()));
    }
}
