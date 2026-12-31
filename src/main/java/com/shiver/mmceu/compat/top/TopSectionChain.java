package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.compat.top.section.EnergySection;
import com.shiver.mmceu.compat.top.section.HatchResourceSection;
import com.shiver.mmceu.compat.top.section.MaintenanceTopSection;
import com.shiver.mmceu.compat.top.section.MufflerTopSection;
import com.shiver.mmceu.compat.top.section.OutputSection;
import com.shiver.mmceu.compat.top.section.ParallelSpeedSection;
import com.shiver.mmceu.compat.top.section.PerfMicrosSection;
import com.shiver.mmceu.compat.top.section.RuntimeProgressSection;
import com.shiver.mmceu.compat.top.section.StructureStatusSection;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.machine.TileController;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class TopSectionChain {
    private final List<ITopSectionProvider> sections = new ArrayList<>();

    public static TopSectionChain defaults() {
        return new TopSectionChain()
                .add(new StructureStatusSection())
                .add(new RuntimeProgressSection())
                .add(new EnergySection())
                .add(new ParallelSpeedSection())
                .add(new HatchResourceSection())
                .add(new MufflerTopSection())
                .add(new MaintenanceTopSection())
                .add(new PerfMicrosSection())
                .add(new OutputSection());
    }

    public TopSectionChain add(ITopSectionProvider provider) {
        sections.add(provider);
        sections.sort(Comparator.comparingInt(ITopSectionProvider::priority));
        return this;
    }

    public void appendController(TileController tile, TopContext context, TopLineSink out) {
        if (context.client) {
            return;
        }
        boolean formed = tile.structure() != null
                && tile.structure().structureState() == com.shiver.mmceu.api.structure.StructureState.FORMED;
        for (ITopSectionProvider section : sections) {
            if (formed || section instanceof StructureStatusSection) {
                section.appendController(tile, context, out);
            }
        }
    }

    public void appendHatch(TileHatch tile, TopContext context, TopLineSink out) {
        if (context.client) {
            return;
        }
        for (ITopSectionProvider section : sections) {
            section.appendHatch(tile, context, out);
        }
    }
}
