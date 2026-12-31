package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureSection;
import javax.annotation.Nullable;

/** A necessary condition for formation, never proof that the rest of the structure is valid. */
final class FailedCell {
    final int x, y, z;
    final BlockMatcher matcher;
    int checked;

    private FailedCell(StructureDiagnostic.Fault fault, BlockMatcher matcher) {
        x = fault.x;
        y = fault.y;
        z = fault.z;
        this.matcher = matcher;
    }

    @Nullable
    static FailedCell from(CompiledStructure structure, int ox, int oy, int oz, StructureDiagnostic diagnostic) {
        if (diagnostic.faults.isEmpty()) {
            return null;
        }
        StructureDiagnostic.Fault fault = diagnostic.faults.get(0);
        // Only the fixed core is mandatory across all repeat counts and directions.
        BlockMatcher matcher = structure.matcherAt(fault.x - ox, fault.y - oy, fault.z - oz);
        return matcher == null ? null : new FailedCell(fault, matcher);
    }

    boolean firstIn(CompiledStructure structure, int rx, int ry, int rz) {
        var first = structure.section(0);
        return structure.sectionAt(rx, ry, rz) == first
                && StructureSection.localIndex(rx, ry, rz) == first.nextIndex(0);
    }
}
