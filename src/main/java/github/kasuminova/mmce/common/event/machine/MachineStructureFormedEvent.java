package github.kasuminova.mmce.common.event.machine;

import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import stanhebben.zenscript.annotations.ZenClass;

@ZenClass("mods.modularmachinery.MachineStructureFormedEvent")
public class MachineStructureFormedEvent extends MachineEvent {
    public MachineStructureFormedEvent(TileMultiblockMachineController controller) {
        super(controller);
    }
}
