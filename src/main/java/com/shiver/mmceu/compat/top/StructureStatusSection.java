package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.machine.TileController;

import static com.shiver.mmceu.compat.top.TopLang.loc;

public final class StructureStatusSection implements ITopSectionProvider {
    public int priority() { return 10; }
    @Override public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        StructureDiagnostic d = tile.structure().diagnostic();
        out.line(loc("top.mmceu.structure") + " " + loc(TopLang.structureStateKey(tile.structure().structureState()))
                + "  " + loc("top.mmceu.faults") + " " + d.totalFaults);
        if (!d.faults.isEmpty()) {
            StructureDiagnostic.Fault f = d.faults.get(0);
            out.line(loc(TopLang.faultKindKey(f.kind)) + " (" + f.x + ", " + f.y + ", " + f.z + ") " + f.expectedSummary);
        }
    }
}
