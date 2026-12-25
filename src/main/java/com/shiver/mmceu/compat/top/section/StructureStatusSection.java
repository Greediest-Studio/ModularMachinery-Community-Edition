package com.shiver.mmceu.compat.top.section;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.compat.top.ITopSectionProvider;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopLang;
import com.shiver.mmceu.compat.top.TopLineSink;
import com.shiver.mmceu.machine.TileController;

public final class StructureStatusSection implements ITopSectionProvider {
    public int priority() {
        return 10;
    }

    @Override
    public void appendController(TileController tile, TopContext ctx, TopLineSink out) {
        TopLineSink box = out.box();
        if (tile.ownerUuid() != null) {
            String owner = tile.ownerUuid().equals(ctx.viewer)
                    ? "§a" + loc("top.machine.owner.self")
                    : tile.ownerName() != null && !tile.ownerName().isEmpty()
                            ? "§c" + tile.ownerName()
                            : "§e" + loc("top.machine.owner.unknown") + "(UUID: " + tile.ownerUuid() + ")";
            box.line("§b" + loc("top.machine.owner") + owner);
        }
        var structure = tile.structure();
        StructureState state = structure == null ? StructureState.UNFORMED : structure.structureState();
        if (state == StructureState.FORMED) {
            box.line("§a" + loc("top.machine.structure.found"));
            return;
        }
        boolean needsBlueprint = structure == null
                ? ctx.requiresBlueprint && tile.getBlueprintStack().isEmpty()
                : structure.definition != null
                        && structure.definition.meta.requiresBlueprint
                        && (tile.getBlueprintStack().isEmpty() || !tile.hasRequiredBlueprint(structure.machineId));
        if (state == StructureState.PARTIAL_UNLOADED) {
            box.line("§e" + loc("top.mmceu.structure.partial_unloaded"));
        } else if (needsBlueprint) {
            box.line("§e" + loc("top.machine.structure.requires_blueprint"));
        } else {
            box.line("§c" + loc("top.machine.structure.none"));
        }
        if (structure != null && !structure.diagnostic().faults.isEmpty()) {
            var fault = structure.diagnostic().faults.get(0);
            box.line("§c" + loc(TopLang.faultKindKey(fault.kind)) + " (" + fault.x + ", " + fault.y + ", " + fault.z
                    + ")");
        }
    }
}
