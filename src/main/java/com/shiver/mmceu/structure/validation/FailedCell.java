package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureSection;
import javax.annotation.Nullable;

/**
 * A necessary condition (or disjunction of necessary witnesses) for formation,
 * never proof that the rest of the structure is valid.
 */
final class FailedCell {
    final int x, y, z;
    final BlockMatcher matcher;
    final boolean clearOnDynamicChange;

    @Nullable
    final FailedCell next;

    FailedCell(StructureDiagnostic.Fault fault, BlockMatcher matcher) {
        this(fault.x, fault.y, fault.z, matcher, null, false);
    }

    FailedCell(int x, int y, int z, BlockMatcher matcher, @Nullable FailedCell next) {
        this(x, y, z, matcher, next, next != null && next.clearOnDynamicChange);
    }

    FailedCell(int x, int y, int z, BlockMatcher matcher, @Nullable FailedCell next, boolean clearOnDynamicChange) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.matcher = matcher;
        this.next = next;
        this.clearOnDynamicChange = clearOnDynamicChange || (next != null && next.clearOnDynamicChange);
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
        if (structure.sectionCount() == 0) {
            return false;
        }
        var first = structure.section(0);
        return structure.sectionAt(rx, ry, rz) == first
                && StructureSection.localIndex(rx, ry, rz) == first.nextIndex(0);
    }
}
