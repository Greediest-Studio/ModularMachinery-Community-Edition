package github.kasuminova.mmce.common.event.machine;

import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import stanhebben.zenscript.annotations.ZenClass;

@ZenClass("mods.modularmachinery.MachineStructureUpdateEvent")
public class MachineStructureUpdateEvent extends MachineEvent {
    public MachineStructureUpdateEvent(TileMultiblockMachineController controller) {
        super(controller);
    }
}
