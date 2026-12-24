package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.machine.TileController;

public final class StructureStatusSection implements ITopSectionProvider {
    public int priority() { return 10; }
    @Override public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        com.shiver.mmceu.api.structure.StructureDiagnostic d = tile.structure().diagnostic();
        out.line("结构 " + tile.structure().structureState() + "  故障 " + d.totalFaults);
        if (!d.faults.isEmpty()) {
            com.shiver.mmceu.api.structure.StructureDiagnostic.Fault f = d.faults.get(0);
            out.line(f.kind + " (" + f.x + ", " + f.y + ", " + f.z + ") " + f.expectedSummary);
        }
    }
}
