package hellfirepvp.modularmachinery.common.integration.crafttweaker;

import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenClass("mods.modularmachinery.IngredientArrayBuilder")
public class IngredientArrayBuilder {
    @ZenMethod
    public static IngredientArrayPrimer newBuilder() {
        return new IngredientArrayPrimer();
    }
}
