package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.compat.crafttweaker.callback.IFunction;
import com.shiver.mmceu.compat.crafttweaker.event.ControllerGUIRenderEvent;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeFailureEvent;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeFinishEvent;
import com.shiver.mmceu.compat.crafttweaker.event.FactoryRecipeStartEvent;
import com.shiver.mmceu.compat.crafttweaker.event.MachineStructureFormedEvent;
import com.shiver.mmceu.compat.crafttweaker.event.MachineStructureUpdateEvent;
import com.shiver.mmceu.compat.crafttweaker.event.Phase;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeFailureEvent;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeFinishEvent;
import com.shiver.mmceu.compat.crafttweaker.event.RecipeStartEvent;
import com.shiver.mmceu.compat.crafttweaker.event.SmartInterfaceUpdateEvent;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import crafttweaker.CraftTweakerAPI;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineUpgradeBuilder")
public class MachineUpgradeBuilder extends UpgradeBuilder<SimpleMachineUpgrade, MachineUpgradeBuilder> {
    public MachineUpgradeBuilder(final SimpleMachineUpgrade machineUpgrade) {
        super(machineUpgrade);
    }

    @Override
    MachineUpgradeBuilder self() {
        return this;
    }

    @ZenMethod
    public static MachineUpgradeBuilder newBuilder(String name, String localizedName, float level, int maxStack) {
        if (RegistryUpgrade.getUpgrade(name) != null) {
            CraftTweakerAPI.logError("[ModularMachinery] Already registered SimpleMachineUpgrade " + name + '!');
            return null;
        }
        return new MachineUpgradeBuilder(
                new SimpleMachineUpgrade(new UpgradeType(name, localizedName, level, maxStack)));
    }

    @ZenMethod
    public MachineUpgradeBuilder addDescriptions(String... descriptions) {
        for (final String desc : descriptions) {
            machineUpgrade.addDescription(desc);
        }
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder setBusGUIDescriptionHandler(IFunction<SimpleMachineUpgrade, String[]> handler) {
        machineUpgrade.setBusGUIDescriptionHandler(handler);
        return this;
    }

    @ZenMethod
    public MachineUpgradeBuilder addCompatibleMachines(String... machineNames) {
        return compatible(machineNames);
    }

    @ZenMethod
    public MachineUpgradeBuilder addIncompatibleMachines(String... machineNames) {
        return incompatible(machineNames);
    }

    @ZenMethod
    public MachineUpgradeBuilder addModifier(boolean stackAble, String modifierKey, RecipeModifier modifier) {
        machineUpgrade.addStaticModifier(stackAble, modifierKey, modifier);
        return this;
    }

    @Deprecated
    @ZenMethod
    public MachineUpgradeBuilder addRecipeCheckHandler(UpgradeEventHandlerCT handler) {
        return legacyCheck(handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addPreRecipeCheckHandler(UpgradeEventHandlerCT handler) {
        return recipeCheck(Phase.START, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addPostRecipeCheckHandler(UpgradeEventHandlerCT handler) {
        return recipeCheck(Phase.END, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addRecipeStartHandler(UpgradeEventHandlerCT handler) {
        return on(RecipeStartEvent.class, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addRecipePreTickHandler(UpgradeEventHandlerCT handler) {
        return recipeTick(Phase.START, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addRecipePostTickHandler(UpgradeEventHandlerCT handler) {
        return recipeTick(Phase.END, handler);
    }

    @ZenMethod
    @Deprecated
    public MachineUpgradeBuilder addRecipeTickHandler(UpgradeEventHandlerCT handler) {
        return legacyTick(handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addRecipeFailureHandler(UpgradeEventHandlerCT handler) {
        return on(RecipeFailureEvent.class, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addRecipeFinishHandler(UpgradeEventHandlerCT handler) {
        return on(RecipeFinishEvent.class, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addFactoryRecipeStartHandler(UpgradeEventHandlerCT handler) {
        return on(FactoryRecipeStartEvent.class, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addFactoryRecipePreTickHandler(UpgradeEventHandlerCT handler) {
        return factoryTick(Phase.START, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addFactoryRecipePostTickHandler(UpgradeEventHandlerCT handler) {
        return factoryTick(Phase.END, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addFactoryRecipeFailureHandler(UpgradeEventHandlerCT handler) {
        return on(FactoryRecipeFailureEvent.class, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addFactoryRecipeFinishHandler(UpgradeEventHandlerCT handler) {
        return on(FactoryRecipeFinishEvent.class, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addMachinePreTickHandler(UpgradeEventHandlerCT handler) {
        return machineTick(Phase.START, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addMachinePostTickHandler(UpgradeEventHandlerCT handler) {
        return machineTick(Phase.END, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addStructureFormedHandler(UpgradeEventHandlerCT handler) {
        return on(MachineStructureFormedEvent.class, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addStructureUpdateHandler(UpgradeEventHandlerCT handler) {
        return on(MachineStructureUpdateEvent.class, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addControllerGUIRenderHandler(UpgradeEventHandlerCT handler) {
        return on(ControllerGUIRenderEvent.class, handler);
    }

    @ZenMethod
    public MachineUpgradeBuilder addSmartInterfaceUpdateHandler(UpgradeEventHandlerCT handler) {
        return on(SmartInterfaceUpdateEvent.class, handler);
    }

    @ZenMethod
    public void buildAndRegister() {
        register();
    }
}
