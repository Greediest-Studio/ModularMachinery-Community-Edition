package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.machine.TileController;
import java.util.Locale;

public final class PerfMicrosSection implements ITopSectionProvider {
    public int priority() { return 50; }
    @Override public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        if (!ctx.detailed()) return;
        com.shiver.mmceu.core.diagnostics.RollingMicrosWindow.Snapshot times = tile.metrics().timings();
        out.line(String.format(Locale.ROOT, "Avg %.2f µs  P95 %.2f µs", times.avgMicros, times.p95Micros));
    }
}
