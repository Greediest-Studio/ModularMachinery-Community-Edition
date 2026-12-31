package com.shiver.mmceu.compat.top.section;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.compat.top.ITopSectionProvider;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopLineSink;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.MaintenanceBehavior;
import java.util.Locale;

/** TOP 维护仓信息段：展示维护状态、所需工具及当前累积磨损阈值。 */
public final class MaintenanceTopSection implements ITopSectionProvider {
    @Override
    public int priority() {
        return 41;
    }

    @Override
    public void appendHatch(TileHatch tile, TopContext context, TopLineSink out) {
        var hatch = tile.behavior(MaintenanceBehavior.class);
        if (hatch == null) {
            return;
        }

        if (hatch.needsMaintenance()) {
            out.line("§c" + loc("message.mmceu.probe.needs_maintenance"));
            for (String tool : hatch.requiredTools()) {
                out.line("  " + loc("message.mmceu.probe.required_tool") + " " + tool);
            }
        } else {
            out.line("§a" + loc("message.mmceu.probe.no_maintenance"));
        }

        out.line(loc("message.mmceu.probe.damage_threshold") + ": " + formatDamagePercent(hatch.damage()));
    }

    private static String formatDamagePercent(float damage) {
        float percent = 100.0f * damage;
        String format;
        if (percent < 0.01f) {
            format = "%.4f%%";
        } else if (percent < 1.0f) {
            format = "%.2f%%";
        } else if (percent < 10.0f) {
            format = "%.1f%%";
        } else {
            format = "%.0f%%";
        }
        return String.format(Locale.ROOT, format, percent);
    }
}
