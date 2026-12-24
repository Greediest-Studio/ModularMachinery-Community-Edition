package com.shiver.mmceu.compat.crafttweaker.value;

import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipeModifierBuilder")
public class RecipeModifierBuilder {
    private String  type         = "";
    private String  ioTypeStr    = "";
    private float   value        = 0.0f;
    private int     operation    = 0;
    private boolean affectChance = false;

    @ZenMethod
    public static RecipeModifierBuilder newBuilder() {
        return new RecipeModifierBuilder();
    }

    @ZenMethod
    public static RecipeModifierBuilder create(String type, String ioTypeStr, float value, int operation, boolean affectChance) {
        RecipeModifierBuilder builder = new RecipeModifierBuilder();
        builder.type = type;
        builder.ioTypeStr = ioTypeStr;
        builder.value = value;
        builder.operation = operation;
        builder.affectChance = affectChance;
        return builder;
    }

    @ZenMethod
    public RecipeModifierBuilder setRequirementType(String type) {
        this.type = type;
        return this;
    }

    @ZenMethod
    public RecipeModifierBuilder setIOType(String ioTypeStr) {
        this.ioTypeStr = ioTypeStr;
        return this;
    }

    @ZenMethod
    public RecipeModifierBuilder setValue(float value) {
        this.value = value;
        return this;
    }

    @ZenMethod
    public RecipeModifierBuilder setOperation(int operation) {
        this.operation = operation;
        return this;
    }

    @ZenMethod
    public RecipeModifierBuilder isAffectChance(boolean affectChance) {
        this.affectChance = affectChance;
        return this;
    }

    @ZenMethod
    public RecipeModifier build() {
        return new RecipeModifier(type, ioTypeStr, value, operation, affectChance);
    }
}
