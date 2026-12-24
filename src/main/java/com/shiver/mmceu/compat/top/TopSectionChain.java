package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.machine.TileController;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class TopSectionChain {
    private final List<ITopSectionProvider> sections = new ArrayList<>();
    public static TopSectionChain defaults() {
        return new TopSectionChain().add(new StructureStatusSection()).add(new RuntimeProgressSection())
                .add(new ParallelSpeedSection()).add(new HatchResourceSection()).add(new PerfMicrosSection());
    }
    public TopSectionChain add(ITopSectionProvider provider) {
        sections.add(provider);
        sections.sort(Comparator.comparingInt(ITopSectionProvider::priority));
        return this;
    }
    public void appendController(TileController tile, TopContext context, TopLineSink out) {
        for (ITopSectionProvider section : sections) section.appendController(tile, context, out);
    }
    public void appendHatch(TileHatch tile, TopContext context, TopLineSink out) {
        for (ITopSectionProvider section : sections) section.appendHatch(tile, context, out);
    }
}
