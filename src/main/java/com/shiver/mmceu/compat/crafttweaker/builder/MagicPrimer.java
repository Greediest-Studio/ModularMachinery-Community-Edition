package com.shiver.mmceu.compat.crafttweaker.builder;

import crafttweaker.annotations.ZenRegister;
import static com.shiver.mmceu.api.hatch.HatchRole.*;
import stanhebben.zenscript.annotations.ZenExpansion;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenExpansion("mods.modularmachinery.RecipePrimer")
public class MagicPrimer {
    @ZenMethod
    public static RecipePrimer addAuraInput(RecipePrimer primer, String auraType, int amount) {
        return primer.magic("aura", auraType, amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addAuraOutput(RecipePrimer primer, String auraType, int amount) {
        return primer.magic("aura", auraType, amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                OUTPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addAuraInput(RecipePrimer primer, String auraType, int amount, int max, int min) {
        return primer.magic("aura", auraType, amount, min, max,
                INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addAuraOutput(RecipePrimer primer, String auraType, int amount, int max, int min) {
        return primer.magic("aura", auraType, amount, min, max,
                OUTPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addConstellationInput(RecipePrimer primer, String constellationString) {
        return primer.magic("constellation", constellationString, 1, Integer.MIN_VALUE, Integer.MAX_VALUE,
                INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addGridPowerInput(RecipePrimer primer, int amount) {
        return primer.magic("grid_power", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addGridPowerOutput(RecipePrimer primer, int amount) {
        return primer.magic("grid_power", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                OUTPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addRainbowInput(RecipePrimer primer) {
        return primer.magic("rainbow", "", 1, Integer.MIN_VALUE, Integer.MAX_VALUE,
                INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addLifeEssenceInput(RecipePrimer primer, int amount, boolean perTick) {
        return primer.magic("life_essence", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                INPUT, perTick);
    }

    @ZenMethod
    public static RecipePrimer addLifeEssenceOutput(RecipePrimer primer, int amount, boolean perTick) {
        return primer.magic("life_essence", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                OUTPUT, perTick);
    }

    @ZenMethod
    public static RecipePrimer addStarlightInput(RecipePrimer primer, float amount) {
        return primer.magic("starlight", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addStarlightOutput(RecipePrimer primer, float amount) {
        return primer.magic("starlight", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                OUTPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addWillInput(RecipePrimer primer, String willTypeString, int amount) {
        return primer.magic("will", willTypeString, amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addWillOutput(RecipePrimer primer, String willTypeString, int amount) {
        return primer.magic("will", willTypeString, amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                OUTPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addWillInput(RecipePrimer primer, String willTypeString, int amount, int min, int max) {
        return primer.magic("will", willTypeString, amount, min, max,
                INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addWillOutput(RecipePrimer primer, String willTypeString, int amount, int min, int max) {
        return primer.magic("will", willTypeString, amount, min, max,
                OUTPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addManaInput(RecipePrimer primer, int amount, boolean perTick) {
        return primer.magic("mana", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                INPUT, perTick);
    }

    @ZenMethod
    public static RecipePrimer addManaOutput(RecipePrimer primer, int amount, boolean perTick) {
        return primer.magic("mana", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                OUTPUT, perTick);
    }

    @ZenMethod
    public static RecipePrimer addImpetusInput(RecipePrimer primer, int amount) {
        return primer.magic("impetus", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                INPUT, false);
    }

    @ZenMethod
    public static RecipePrimer addImpetusOutput(RecipePrimer primer, int amount) {
        return primer.magic("impetus", "", amount, Integer.MIN_VALUE, Integer.MAX_VALUE,
                OUTPUT, false);
    }
}
