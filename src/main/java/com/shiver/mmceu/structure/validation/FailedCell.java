package com.shiver.mmceu.structure.validation;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import javax.annotation.Nullable;

/** A necessary condition for formation, never proof that the rest of the structure is valid. */
final class FailedCell {
    final int x, y, z;
    final BlockMatcher matcher;

    private FailedCell(StructureDiagnostic.Fault fault, BlockMatcher matcher) {
        x = fault.x;
        y = fault.y;
        z = fault.z;
        this.matcher = matcher;
    }

    @Nullable
    static FailedCell from(CompiledStructure structure, int ox, int oy, int oz, StructureDiagnostic diagnostic) {
        if (!structure.staticStateOnly || diagnostic.faults.isEmpty()) {
            return null;
        }
        StructureDiagnostic.Fault fault = diagnostic.faults.get(0);
        BlockMatcher matcher = structure.matcherAt(fault.x - ox, fault.y - oy, fault.z - oz);
        return matcher == null ? null : new FailedCell(fault, matcher);
    }

    @Nullable
    MatchFailure checkLoaded(StructureAccess world) {
        return matcher.match(world, x, y, z, world.getBlockState(x, y, z), null);
    }
}
