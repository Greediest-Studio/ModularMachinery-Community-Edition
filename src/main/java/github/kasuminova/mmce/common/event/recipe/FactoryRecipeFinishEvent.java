package github.kasuminova.mmce.common.event.recipe;

import hellfirepvp.modularmachinery.common.machine.factory.FactoryRecipeThread;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import stanhebben.zenscript.annotations.ZenClass;

@ZenClass("mods.modularmachinery.FactoryRecipeFinishEvent")
public class FactoryRecipeFinishEvent extends FactoryRecipeEvent {
    public FactoryRecipeFinishEvent(FactoryRecipeThread recipeThread, TileMultiblockMachineController controller) {
        super(recipeThread, controller);
    }
}
