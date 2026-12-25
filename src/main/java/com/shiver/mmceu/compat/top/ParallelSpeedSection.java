package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;

import java.util.Locale;

import static com.shiver.mmceu.compat.top.TopLang.loc;

public final class ParallelSpeedSection implements ITopSectionProvider {
    public int priority() { return 30; }
    @Override public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        long current = 0;
        for (ExecutionSlotPool.Slot slot : tile.slots()) if (slot.active()) current += slot.parallelism();
        int limit = tile.structure().definition == null ? 0
                : tile.hatches().effectiveParallelLimit(tile.structure().definition.behavior.defaultParallelLimit);
        double duration = tile.modifiers().resolved().duration;
        String eq = tile.hatches().hasParallelEqualizer() ? " [" + loc("top.mmceu.parallel_equalizer") + "]" : "";
        out.line(String.format(Locale.ROOT, "%s %d/%d%s  %s ×%.2f  %s",
                loc("top.mmceu.parallel"), current, limit, eq,
                loc("top.mmceu.speed"), duration > 0 ? 1 / duration : 0,
                loc(TopLang.bottleneckKey(tile.metrics().reason()))));
    }
}
