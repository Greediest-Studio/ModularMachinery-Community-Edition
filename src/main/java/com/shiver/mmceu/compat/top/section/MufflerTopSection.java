package com.shiver.mmceu.compat.top.section;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.compat.top.ITopSectionProvider;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopLineSink;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.MufflerBehavior;

/** TOP 消声仓信息段：展示排气口状态、副产物概率及 ME 网络连接状态。 */
public final class MufflerTopSection implements ITopSectionProvider {
    @Override
    public int priority() {
        return 42;
    }

    @Override
    public void appendHatch(TileHatch tile, TopContext context, TopLineSink out) {
        var hatch = tile.behavior(MufflerBehavior.class);
        if (hatch == null) {
            return;
        }

        if (hatch.obstructed()) {
            out.line("§c" + loc("message.mmceu.probe.muffler.obstructed"));
        } else if (hatch.full()) {
            out.line("§6" + loc("message.mmceu.probe.muffler.full"));
        } else {
            out.line("§a" + loc("message.mmceu.probe.muffler.clear"));
        }

        out.line("§b" + loc("message.mmceu.probe.muffler.byproduct_chance") + ": §e" + hatch.size.percentage());
        if (hatch.size == MufflerBehavior.Size.ME) {
            String networkLine = hatch.online()
                    ? "§a" + loc("message.mmceu.probe.me_muffler.online")
                    : "§c" + loc("message.mmceu.probe.me_muffler.offline");
            out.line(networkLine);
        }
    }
}
