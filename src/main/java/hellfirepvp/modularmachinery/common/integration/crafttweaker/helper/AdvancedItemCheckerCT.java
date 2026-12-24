package hellfirepvp.modularmachinery.common.integration.crafttweaker.helper;

import crafttweaker.api.item.IItemStack;
import github.kasuminova.mmce.common.helper.IMachineController;
import stanhebben.zenscript.annotations.ZenClass;

@ZenClass("mods.modularmachinery.AdvancedItemCheckerCT")
@FunctionalInterface
public interface AdvancedItemCheckerCT {
    boolean isMatch(IMachineController controller, IItemStack stack);
}
