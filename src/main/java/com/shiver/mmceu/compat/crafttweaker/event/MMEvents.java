package com.shiver.mmceu.compat.crafttweaker.event;

import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.util.IEventHandler;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.MMEvents")
public final class MMEvents {
    private MMEvents() {}

    @ZenMethod
    public static RecipeCheckEvent castToRecipeCheckEvent(MachineEvent event) {
        return event instanceof RecipeCheckEvent ? (RecipeCheckEvent) event : null;
    }

    @ZenMethod
    public static RecipeStartEvent castToRecipeStartEvent(MachineEvent event) {
        return event instanceof RecipeStartEvent ? (RecipeStartEvent) event : null;
    }

    @ZenMethod
    public static RecipeTickEvent castToRecipeTickEvent(MachineEvent event) {
        return event instanceof RecipeTickEvent ? (RecipeTickEvent) event : null;
    }

    @ZenMethod
    public static RecipeFailureEvent castToRecipeFailureEvent(MachineEvent event) {
        return event instanceof RecipeFailureEvent ? (RecipeFailureEvent) event : null;
    }

    @ZenMethod
    public static RecipeFinishEvent castToRecipeFinishEvent(MachineEvent event) {
        return event instanceof RecipeFinishEvent ? (RecipeFinishEvent) event : null;
    }

    @ZenMethod
    public static MachineStructureFormedEvent castToMachineStructureFormedEvent(MachineEvent event) {
        return event instanceof MachineStructureFormedEvent ? (MachineStructureFormedEvent) event : null;
    }

    @ZenMethod
    public static MachineStructureUpdateEvent castToMachineStructureUpdateEvent(MachineEvent event) {
        return event instanceof MachineStructureUpdateEvent ? (MachineStructureUpdateEvent) event : null;
    }

    @ZenMethod
    public static MachineTickEvent castToMachineTickEvent(MachineEvent event) {
        return event instanceof MachineTickEvent ? (MachineTickEvent) event : null;
    }

    @ZenMethod
    public static SmartInterfaceUpdateEvent castToSmartInterfaceUpdateEvent(MachineEvent event) {
        return event instanceof SmartInterfaceUpdateEvent ? (SmartInterfaceUpdateEvent) event : null;
    }

    @ZenMethod
    public static FactoryRecipeStartEvent castToFactoryRecipeStartEvent(MachineEvent event) {
        return event instanceof FactoryRecipeStartEvent ? (FactoryRecipeStartEvent) event : null;
    }

    @ZenMethod
    public static FactoryRecipeTickEvent castToFactoryRecipeTickEvent(MachineEvent event) {
        return event instanceof FactoryRecipeTickEvent ? (FactoryRecipeTickEvent) event : null;
    }

    @ZenMethod
    public static FactoryRecipeFailureEvent castToFactoryRecipeFailureEvent(MachineEvent event) {
        return event instanceof FactoryRecipeFailureEvent ? (FactoryRecipeFailureEvent) event : null;
    }

    @ZenMethod
    public static FactoryRecipeFinishEvent castToFactoryRecipeFinishEvent(MachineEvent event) {
        return event instanceof FactoryRecipeFinishEvent ? (FactoryRecipeFinishEvent) event : null;
    }

    @ZenMethod
    public static void onStructureFormed(String name, IEventHandler<MachineStructureFormedEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(name, MachineStructureFormedEvent.class, function);
    }

    @ZenMethod
    public static void onStructureUpdate(String name, IEventHandler<MachineStructureUpdateEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(name, MachineStructureUpdateEvent.class, function);
    }

    @ZenMethod
    public static void onMachinePreTick(String name, IEventHandler<MachineTickEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(name, MachineTickEvent.class, event -> {
            if (event.phase == Phase.START) {
                function.handle(event);
            }
        });
    }

    @ZenMethod
    public static void onMachinePostTick(String name, IEventHandler<MachineTickEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(name, MachineTickEvent.class, event -> {
            if (event.phase == Phase.END) {
                function.handle(event);
            }
        });
    }

    @ZenMethod
    public static void onMachineTick(String name, IEventHandler<MachineTickEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(name, MachineTickEvent.class, event -> {
            if (event.phase == Phase.END) {
                function.handle(event);
            }
        });
    }

    @ZenMethod
    public static void onControllerGUIRender(String name, IEventHandler<ControllerGUIRenderEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(name, ControllerGUIRenderEvent.class, function);
    }

    @ZenMethod
    public static void onControllerModelAnimation(String name, IEventHandler<ControllerModelAnimationEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(name, ControllerModelAnimationEvent.class, function);
    }

    @ZenMethod
    public static void onControllerModelGet(String name, IEventHandler<ControllerModelGetEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(name, ControllerModelGetEvent.class, function);
    }

    @ZenMethod
    public static void onSmartInterfaceUpdate(String name, IEventHandler<SmartInterfaceUpdateEvent> function) {
        CraftTweakerIRBridge.GLOBAL.onMachine(name, SmartInterfaceUpdateEvent.class, function);
    }

    public static void onRecipeCheck(String machine, IEventHandler<RecipeCheckEvent> handler) {
        CraftTweakerIRBridge.GLOBAL.onMachine(machine, RecipeCheckEvent.class, event -> {
            if (event.phase == Phase.START) {
                handler.handle(event);
            }
        });
    }
}
