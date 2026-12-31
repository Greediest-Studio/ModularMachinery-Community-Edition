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
import crafttweaker.CraftTweakerAPI;
import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.DynamicMachineUpgradeBuilder")
public class DynamicMachineUpgradeBuilder
        extends UpgradeBuilder<SimpleDynamicMachineUpgrade, DynamicMachineUpgradeBuilder> {
    public DynamicMachineUpgradeBuilder(final SimpleDynamicMachineUpgrade machineUpgrade) {
        super(machineUpgrade);
    }

    @Override
    DynamicMachineUpgradeBuilder self() {
        return this;
    }

    @ZenMethod
    public static DynamicMachineUpgradeBuilder newBuilder(
            String name, String localizedName, float level, int maxStack) {
        if (RegistryUpgrade.getUpgrade(name) != null) {
            CraftTweakerAPI.logError("[ModularMachinery] Already registered SimpleDynamicMachineUpgrade " + name + '!');
            return null;
        }
        return new DynamicMachineUpgradeBuilder(
                new SimpleDynamicMachineUpgrade(new UpgradeType(name, localizedName, level, maxStack)));
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder setDescriptionHandler(
            IFunction<SimpleDynamicMachineUpgrade, String[]> handler) {
        machineUpgrade.setDescriptionHandler(handler);
        return this;
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder setBusGUIDescriptionHandler(
            IFunction<SimpleDynamicMachineUpgrade, String[]> handler) {
        machineUpgrade.setBusGUIDescriptionHandler(handler);
        return this;
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addCompatibleMachines(String... machineNames) {
        return compatible(machineNames);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addIncompatibleMachines(String... machineNames) {
        return incompatible(machineNames);
    }

    @Deprecated
    @ZenMethod
    public DynamicMachineUpgradeBuilder addRecipeCheckHandler(UpgradeEventHandlerCT handler) {
        return legacyCheck(handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addPreRecipeCheckHandler(UpgradeEventHandlerCT handler) {
        return recipeCheck(Phase.START, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addPostRecipeCheckHandler(UpgradeEventHandlerCT handler) {
        return recipeCheck(Phase.END, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addRecipeStartHandler(UpgradeEventHandlerCT handler) {
        return on(RecipeStartEvent.class, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addRecipePreTickHandler(UpgradeEventHandlerCT handler) {
        return recipeTick(Phase.START, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addRecipePostTickHandler(UpgradeEventHandlerCT handler) {
        return recipeTick(Phase.END, handler);
    }

    @ZenMethod
    @Deprecated
    public DynamicMachineUpgradeBuilder addRecipeTickHandler(UpgradeEventHandlerCT handler) {
        return legacyTick(handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addRecipeFailureHandler(UpgradeEventHandlerCT handler) {
        return on(RecipeFailureEvent.class, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addRecipeFinishHandler(UpgradeEventHandlerCT handler) {
        return on(RecipeFinishEvent.class, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addFactoryRecipeStartHandler(UpgradeEventHandlerCT handler) {
        return on(FactoryRecipeStartEvent.class, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addFactoryRecipePreTickHandler(UpgradeEventHandlerCT handler) {
        return factoryTick(Phase.START, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addFactoryRecipePostTickHandler(UpgradeEventHandlerCT handler) {
        return factoryTick(Phase.END, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addFactoryRecipeFailureHandler(UpgradeEventHandlerCT handler) {
        return on(FactoryRecipeFailureEvent.class, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addFactoryRecipeFinishHandler(UpgradeEventHandlerCT handler) {
        return on(FactoryRecipeFinishEvent.class, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addMachinePreTickHandler(UpgradeEventHandlerCT handler) {
        return machineTick(Phase.START, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addMachinePostTickHandler(UpgradeEventHandlerCT handler) {
        return machineTick(Phase.END, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addStructureFormedHandler(UpgradeEventHandlerCT handler) {
        return on(MachineStructureFormedEvent.class, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addStructureUpdateHandler(UpgradeEventHandlerCT handler) {
        return on(MachineStructureUpdateEvent.class, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addControllerGUIRenderHandler(UpgradeEventHandlerCT handler) {
        return on(ControllerGUIRenderEvent.class, handler);
    }

    @ZenMethod
    public DynamicMachineUpgradeBuilder addSmartInterfaceUpdateHandler(UpgradeEventHandlerCT handler) {
        return on(SmartInterfaceUpdateEvent.class, handler);
    }

    @ZenMethod
    public void buildAndRegister() {
        register();
    }
}
