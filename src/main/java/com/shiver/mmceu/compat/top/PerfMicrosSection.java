package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.machine.TileController;

import java.util.Locale;

import static com.shiver.mmceu.compat.top.TopLang.loc;

public final class PerfMicrosSection implements ITopSectionProvider {
    public int priority() { return 50; }
    @Override public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        if (!ctx.detailed()) return;
        com.shiver.mmceu.core.diagnostics.RollingMicrosWindow.Snapshot times = tile.metrics().timings();
        out.line(String.format(Locale.ROOT, "%s %.2f µs  %s %.2f µs",
                loc("top.mmceu.perf.avg"), times.avgMicros,
                loc("top.mmceu.perf.p95"), times.p95Micros));
    }
}
