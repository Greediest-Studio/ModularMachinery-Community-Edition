package com.shiver.mmceu.compat.top.section;

import com.shiver.mmceu.compat.top.ITopSectionProvider;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopLineSink;
import com.shiver.mmceu.machine.TileController;
import java.util.Locale;

public final class PerfMicrosSection implements ITopSectionProvider {
    public int priority() {
        return 50;
    }

    @Override
    public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        var times = tile.metrics().timings();
        double avg = times.avgMicros;
        String color = avg <= 100 ? "§a" : avg <= 150 ? "§e" : avg <= 250 ? "§6" : "§c";
        String extra = ctx.detailed() ? String.format(Locale.ROOT, "  §bP95: %.2fμs", times.p95Micros) : "";
        out.box().line(String.format(Locale.ROOT, "§bCPU Usage: %s~%.2fμs%s", color, avg, extra));
    }
}
